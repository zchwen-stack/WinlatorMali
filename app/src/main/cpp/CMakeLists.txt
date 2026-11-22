cmake_minimum_required(VERSION 3.22.1)

project(Winlator)

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O2 -Wno-unused-function -Wimplicit-function-declaration")

add_subdirectory(OpenXR-SDK)
add_subdirectory(patchelf)
add_subdirectory(adrenotools)
add_subdirectory(thirdparty/dxbc)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Add Winlator shared library
include_directories(winlator/include)

add_library(winlator SHARED
        xr/engine.c
        xr/framebuffer.c
        xr/input.c
        xr/main.c
        xr/math.c
        xr/renderer.c
        winlator/drawable.c
        winlator/gpu_image.c
        winlator/gpu_helper.c
        winlator/sysvshared_memory.c
        winlator/xconnector_epoll.c
        winlator/alsa_client.c
        winlator/vulkan.c
        winlator/arrays.c
        winlator/ring_buffer.c
        winlator/xinput_stream.c
        winlator/xoutput_stream.c
        winlator/renderer/egl.cpp
        winlator/renderer/renderer_jni.cpp
        winlator/mali_counters.cpp
        winlator/renderer/shader.cpp
        winlator/renderer/window.cpp
        winlator/renderer/cursor.cpp
        winlator/renderer/xform.cpp
        winlator/renderer/view_transformation.cpp
        winlator/renderer/blit_converter.cpp
        winlator/renderer/displayx.cpp
        winlator/renderer/postfx.cpp
        winlator/renderer/readback.cpp
        winlator/renderer/frame_gen.cpp
        winlator/rambooster.cpp
)

target_compile_options(winlator PRIVATE -Wall -Wextra)

target_link_libraries(winlator
        log
        android
        jnigraphics
        openxr_loader
        aaudio
        EGL
        GLESv2
        GLESv3
        vulkan
        adrenotools
        zerofg
)

# ZeroFG (Apache-2.0): the frame generation engine, with its shaders prebuilt.
# The shipped base chain in shaders/prebuilt/rc3 is compiled for the Vulkan 1.1 floor
# (SPIR-V 1.3), so 1.1/1.2 Mali devices run it too; the four Mali-only headers stay
# 1.3/SPIR-V 1.6 and are never selected on the Compat backend.
set(ZEROFG_PREBUILT_SHADERS ON CACHE STRING "" FORCE)
set(ZEROFG_VULKAN_HEADERS_DIR "${CMAKE_SYSROOT}/usr/include" CACHE PATH "" FORCE)
add_subdirectory(zerofg)

# Vulkan host renderer (Winlator Mali+ integration): VulkanRendererContext composites the X
# windows through Vulkan instead of EGL, with LSFG / Win-FG frame generation and SurfaceControl
# scanout. Built as its own library and loaded by renderer/vulkan/VulkanRenderer.java.
add_library(vulkan_renderer SHARED
        winlator/vulkan_jni.cpp
        winlator/VulkanRendererContext.cpp
        winlator/VulkanRendererScanout.cpp
        winlator/lsfg/lsfg_probe.cpp
        winlator/lsfg/lsfg_dll.cpp
        winlator/lsfg/lsfg_dxbc.cpp
        winlator/lsfg/lsfg_vkd.cpp
        winlator/lsfg/lsfg_common.cpp
        winlator/lsfg/lsfg_shaders.cpp
        winlator/lsfg/lsfg_mipmaps.cpp
        winlator/lsfg/lsfg_alpha.cpp
        winlator/lsfg/lsfg_beta.cpp
        winlator/lsfg/lsfg_gamma.cpp
        winlator/lsfg/lsfg_delta.cpp
        winlator/lsfg/lsfg_generate.cpp
        winlator/lsfg/lsfg_chain.cpp
        winlator/lsfg/lsfg_pacer.cpp
        winlator/lsfg/lsfg_engine.cpp
        winlator/lsfg/lsfg_governor.cpp
        winlator/lsfg/lsfg_jni.cpp
        winlator/winfg/framegen.cpp
        winlator/winfg/winfg_vkd.cpp
        winlator/winfg/winfg_engine.cpp
        scanout/ScanoutContext.cpp
)

target_compile_definitions(vulkan_renderer PRIVATE
        WINFG_UPSTREAM="v0.3.0"
)

target_compile_options(vulkan_renderer PRIVATE
        -Wall -Wextra -fvisibility=hidden -std=c++17
)

target_link_libraries(vulkan_renderer
        log
        android
        vulkan
        adrenotools
        dxbc
        dl
        atomic
)

# Add Fake Input library for controller emulation (loaded via LD_PRELOAD)
add_library(fakeinput SHARED
        winlator/fakeinput.cpp
)

target_compile_options(fakeinput PRIVATE -Wall -Wextra -fvisibility=hidden)

target_link_libraries(fakeinput
        log
        dl
)

add_subdirectory(gladiorenderer)

# Embedded Wayland compositor (bannerwayland): libwayland-server runs in-process so a guest
# launched through winewayland.drv presents its dmabufs into it, and the compositor presents them
# onto the SurfaceView through Vulkan. Loaded by WaylandCompositor.java when a container's display
# backend is "wayland".
add_subdirectory(waylandcomp)

# X++ display server (ported from Winlator-Ludashi): wfg provides the Win-FG
# frame-generation descriptors and libludashix11 embeds the Vulkan/EGL/DisplayX
# renderers under winlator/renderer/vulkan.  The existing targets above are
# untouched; ludashix11 builds its own copy of those renderer sources.
set(XPP_RENDERER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/winlator/renderer/vulkan)

find_program(XPP_GLSLC glslc HINTS
        "${ANDROID_NDK}/shader-tools/linux-x86_64"
        "${CMAKE_SYSROOT}/../shader-tools/linux-x86_64")
if(NOT XPP_GLSLC)
    message(FATAL_ERROR "X++ requires glslc (Android NDK shader-tools)")
endif()

set(XPP_SHADER_SOURCES
        window.vert
        window.frag
        window_sgsr.frag
        window_fsr1.frag
        window_lanczos.frag
        window_stretch.frag
        window_postfx.frag)
set(XPP_SHADER_HEADERS)
foreach(shader IN LISTS XPP_SHADER_SOURCES)
    get_filename_component(name "${shader}" NAME)
    string(REPLACE "." "_" base "${name}")
    set(spv "${CMAKE_CURRENT_BINARY_DIR}/${base}.spv")
    set(hdr "${CMAKE_CURRENT_BINARY_DIR}/${base}.h")
    add_custom_command(
        OUTPUT "${hdr}"
        COMMAND ${XPP_GLSLC} --target-env=vulkan1.1 -O
                "${XPP_RENDERER_DIR}/${shader}" -o "${spv}"
        COMMAND ${CMAKE_COMMAND} -DINPUT_FILE=${spv} -DOUTPUT_FILE=${hdr}
                -DVAR_NAME=${base}_code -P "${CMAKE_CURRENT_SOURCE_DIR}/wfg/bin2c.cmake"
        DEPENDS "${XPP_RENDERER_DIR}/${shader}" "${CMAKE_CURRENT_SOURCE_DIR}/wfg/bin2c.cmake"
        COMMENT "Compiling ${shader} -> ${base}.h"
        VERBATIM)
    list(APPEND XPP_SHADER_HEADERS "${hdr}")
endforeach()
add_custom_target(xpp_window_shaders DEPENDS ${XPP_SHADER_HEADERS})

add_subdirectory(wfg)
add_subdirectory(ludashix11)

