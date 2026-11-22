# ── Embedded Wayland compositor (experimental parallel runtime) ──────────────
# Runs a libwayland-server compositor in-process so games launched via Wine's
# winewayland.drv can present into it. Protocol glue is pre-generated in
# generated/ (no host wayland-scanner needed at app build time). Built by the app
# (add_subdirectory from ../CMakeLists.txt) and on its own by standalone/ for
# build-waylandcomp.yml.
add_library(bannerwayland SHARED
        src/compositor.c
        src/vk_present.c
        src/effects_chain.c
        src/vk_loader.c
        src/sc_layer.c
        src/ahb_swapchain.c
        src/driver_probe.c
        src/waylandcomp_jni.c
        src/banner_ext.c
        src/wl_clipboard.c
        src/wl_text_input.c
        src/wl_toplevel_icon.c
        src/wl_color_mgmt.c
        src/hdr_compose.c
        src/blend_pass.c
        generated/color-management-v1-protocol.c
        generated/xdg-shell-protocol.c
        generated/linux-dmabuf-v1-protocol.c
        generated/viewporter-protocol.c
        generated/banner-desktop-v1-protocol.c
        generated/presentation-time-protocol.c
        generated/pointer-constraints-unstable-v1-protocol.c
        generated/relative-pointer-unstable-v1-protocol.c
        generated/wlr-data-control-unstable-v1-protocol.c
        generated/ext-data-control-v1-protocol.c
        generated/text-input-unstable-v3-protocol.c
        generated/xdg-toplevel-icon-v1-protocol.c
        generated/banner-ahb-v1-protocol.c
        src/framegen_bridge.c
        src/framegen_jni.c
)
target_include_directories(bannerwayland PRIVATE
        generated
        prebuilt/include
        src
        # The X11 Vulkan renderer's committed SPIR-V headers (*_frag.h / upscale_vert.h, made by
        # winlator/gen_shaders.sh): the screen-effect chain (src/effects_chain.c) runs the same bytes.
        ${CMAKE_CURRENT_SOURCE_DIR}/../winlator
)

# ── Frame generation ────────────────────────────────────────────────────────
# The compositor exposes frame generation through src/framegen_bridge.c and the JNI in
# src/framegen_jni.c. LSFG Native and Win-FG Native are the same engines the X11 renderer drives
# (winlator/lsfg, winlator/winfg) plus the WFG chain (winlator/wfg, ported from Bannerlator
# 3.2.0 / WinNative 72d145bc), fed from the compositor's own Turnip entry points. kind 2 is the
# WFG engine, the one Bannerlator's frame-generation UI drives.
set(BL_WINLATOR_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../winlator)
message(STATUS "bannerwayland: frame-generation engines LSFG + Win-FG")
target_sources(bannerwayland PRIVATE
        src/framegen_engine.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_probe.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_dll.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_dxbc.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_vkd.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_common.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_shaders.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_mipmaps.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_alpha.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_beta.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_gamma.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_delta.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_generate.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_chain.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_pacer.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_engine.cpp
        ${BL_WINLATOR_DIR}/lsfg/lsfg_governor.cpp
        ${BL_WINLATOR_DIR}/winfg/framegen.cpp
        ${BL_WINLATOR_DIR}/winfg/winfg_vkd.cpp
        ${BL_WINLATOR_DIR}/winfg/winfg_engine.cpp
        ${BL_WINLATOR_DIR}/wfg/wfg_engine.cpp
)

# WFG's dispatch layer is C; the compositor targets force -std=c++17, so it builds as its own
# static C library and is linked in (same split Bannerlator uses).
add_library(wfg_dis STATIC ${BL_WINLATOR_DIR}/wfg/vkr_dis.c)
target_include_directories(wfg_dis PRIVATE
        ${BL_WINLATOR_DIR}/wfg
        ${BL_WINLATOR_DIR}/wfg/gen
)
target_compile_options(wfg_dis PRIVATE -fvisibility=hidden)
target_include_directories(bannerwayland PRIVATE
        ${BL_WINLATOR_DIR}
        ${BL_WINLATOR_DIR}/lsfg
        ${BL_WINLATOR_DIR}/winfg
        ${BL_WINLATOR_DIR}/wfg
        ${BL_WINLATOR_DIR}/wfg/gen
)
target_compile_definitions(bannerwayland PRIVATE
        WINFG_UPSTREAM="v0.3.0"
        WFG_UPSTREAM="WinNative-72d145bc"
)
target_compile_options(bannerwayland PRIVATE $<$<COMPILE_LANGUAGE:CXX>:-std=c++17>)

add_library(wayland-server SHARED IMPORTED)
set_target_properties(wayland-server PROPERTIES IMPORTED_LOCATION
        ${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/lib/libwayland-server.so)
# Vulkan is loaded at runtime via adrenotools (Turnip), not linked directly — so the
# compositor uses Turnip's driver, which supports dmabuf import (drm_format_modifier).
target_link_libraries(bannerwayland
        wayland-server
        adrenotools
        dxbc
        wfg_dis
        dl
        log
        android
        atomic
)
