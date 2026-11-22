cmake_minimum_required(VERSION 3.22.1)
if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(LudashiX11 LANGUAGES C CXX)
endif()
file(GLOB CORE_SOURCES CONFIGURE_DEPENDS core/*.cpp core/io/*.cpp core/cursor/*.cpp base/*.cpp)
set(NATIVE_SOURCES src/native_drawable.cpp src/native_screen.cpp src/native_extensions.cpp src/native_glx.cpp src/native_randr.cpp src/native_compat.cpp src/native_xinput.cpp src/native_displayx_bridge.cpp)
if(ANDROID)
    # The app's Vulkan renderer sources are compiled into this library.  The app
    # already defines a (different) vulkan_renderer target for the Winlator
    # Mali+ host renderer, so the reference list is spelled out here instead of
    # reading target properties.
    set(RENDERER_VULKAN_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../winlator/renderer/vulkan)
    set(VULKAN_CONTEXT_SOURCE ${RENDERER_VULKAN_DIR}/VulkanRendererContext.cpp)
    set(VULKAN_CONTEXT_LEGACY ${CMAKE_CURRENT_BINARY_DIR}/VulkanRendererContext_legacy.cpp)
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${VULKAN_CONTEXT_SOURCE})
    file(READ ${VULKAN_CONTEXT_SOURCE} VULKAN_CONTEXT_TEXT)

    set(PIPELINE_OPT_INCLUDE_MARKER "#include <dlfcn.h>\n")
    string(FIND "${VULKAN_CONTEXT_TEXT}" "${PIPELINE_OPT_INCLUDE_MARKER}" PIPELINE_OPT_INCLUDE_POS)
    if(PIPELINE_OPT_INCLUDE_POS EQUAL -1)
        message(FATAL_ERROR "VulkanRendererContext.cpp changed: pipeline-opt include marker not found")
    endif()
    string(REPLACE
        "${PIPELINE_OPT_INCLUDE_MARKER}"
        "#include <dlfcn.h>\n#include \"VulkanRendererPipelineOpt.h\"\n"
        VULKAN_CONTEXT_TEXT
        "${VULKAN_CONTEXT_TEXT}")

    set(PIPELINE_OPT_DESTROY_MARKER "    vk_.DeviceWaitIdle(device);\n    for (auto& [id, wt] : texMap) destroyWinTex(wt);")
    string(FIND "${VULKAN_CONTEXT_TEXT}" "${PIPELINE_OPT_DESTROY_MARKER}" PIPELINE_OPT_DESTROY_POS)
    if(PIPELINE_OPT_DESTROY_POS EQUAL -1)
        message(FATAL_ERROR "VulkanRendererContext.cpp changed: pipeline-opt destroy marker not found")
    endif()
    string(REPLACE
        "${PIPELINE_OPT_DESTROY_MARKER}"
        "    vk_.DeviceWaitIdle(device);\n    VulkanRendererDestroyOpaquePipeline(this);\n    for (auto& [id, wt] : texMap) destroyWinTex(wt);"
        VULKAN_CONTEXT_TEXT
        "${VULKAN_CONTEXT_TEXT}")

    set(LANCZOS_DESTROY_MARKER "    if (fsr1Pipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, fsr1Pipeline, nullptr);\n")
    string(FIND "${VULKAN_CONTEXT_TEXT}" "${LANCZOS_DESTROY_MARKER}" LANCZOS_DESTROY_POS)
    if(LANCZOS_DESTROY_POS EQUAL -1)
        message(FATAL_ERROR "VulkanRendererContext.cpp changed: Lanczos destroy marker not found")
    endif()
    string(REPLACE
        "${LANCZOS_DESTROY_MARKER}"
        "    if (fsr1Pipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, fsr1Pipeline, nullptr);\n    if (lanczosPipeline != VK_NULL_HANDLE) vk_.DestroyPipeline(device, lanczosPipeline, nullptr);\n"
        VULKAN_CONTEXT_TEXT
        "${VULKAN_CONTEXT_TEXT}")

    set(RECORD_CMD_MARKER "void VulkanRendererContext::recordCmdBuf(VkCommandBuffer cb, uint32_t imgIdx,")
    set(RENDER_LOOP_MARKER "\nvoid VulkanRendererContext::renderLoop() {")
    string(FIND "${VULKAN_CONTEXT_TEXT}" "${RECORD_CMD_MARKER}" RECORD_CMD_POS)
    string(FIND "${VULKAN_CONTEXT_TEXT}" "${RENDER_LOOP_MARKER}" RENDER_LOOP_POS)
    if(RECORD_CMD_POS EQUAL -1 OR RENDER_LOOP_POS EQUAL -1)
        message(FATAL_ERROR "VulkanRendererContext.cpp changed: unable to isolate legacy recordCmdBuf")
    endif()
    string(REPLACE
        "${RECORD_CMD_MARKER}"
        "#if 0\n${RECORD_CMD_MARKER}"
        VULKAN_CONTEXT_TEXT
        "${VULKAN_CONTEXT_TEXT}")
    string(REPLACE
        "${RENDER_LOOP_MARKER}"
        "\n#endif\n${RENDER_LOOP_MARKER}"
        VULKAN_CONTEXT_TEXT
        "${VULKAN_CONTEXT_TEXT}")

    set(FILTER_CREATE_MARKER "    if (mode == 3 && fsr1Pipeline == VK_NULL_HANDLE) createFsr1Pipeline();\n")
    string(FIND "${VULKAN_CONTEXT_TEXT}" "${FILTER_CREATE_MARKER}" FILTER_CREATE_POS)
    if(FILTER_CREATE_POS EQUAL -1)
        message(FATAL_ERROR "VulkanRendererContext.cpp changed: filter creation marker not found")
    endif()
    string(REPLACE
        "${FILTER_CREATE_MARKER}"
        "    if (mode == 3 && fsr1Pipeline == VK_NULL_HANDLE) createFsr1Pipeline();\n    if (mode == 4 && lanczosPipeline == VK_NULL_HANDLE) createLanczosPipeline();\n"
        VULKAN_CONTEXT_TEXT
        "${VULKAN_CONTEXT_TEXT}")

    string(REPLACE
        "auto modeName=[](int m){ return m==1?\"NEAREST\":m==2?\"SGSR\":m==3?\"FSR1\":\"LINEAR\"; };"
        "auto modeName=[](int m){ return m==1?\"NEAREST\":m==2?\"SGSR\":m==3?\"FSR\":m==4?\"LANCZOS2\":m==5?\"COLOR_BOOST\":\"LINEAR\"; };"
        VULKAN_CONTEXT_TEXT
        "${VULKAN_CONTEXT_TEXT}")
    string(REPLACE
        "filterMode, filterMode==3?\"FSR1\":filterMode==2?\"SGSR\":filterMode==1?\"NEAREST\":\"LINEAR\");"
        "filterMode, filterMode==5?\"COLOR_BOOST\":filterMode==4?\"LANCZOS2\":filterMode==3?\"FSR\":filterMode==2?\"SGSR\":filterMode==1?\"NEAREST\":\"LINEAR\");"
        VULKAN_CONTEXT_TEXT
        "${VULKAN_CONTEXT_TEXT}")

    file(WRITE ${VULKAN_CONTEXT_LEGACY} "${VULKAN_CONTEXT_TEXT}")

    set(RENDERER_SOURCES
        ${VULKAN_CONTEXT_LEGACY}
        ${RENDERER_VULKAN_DIR}/VulkanRendererFilters.cpp
        ${RENDERER_VULKAN_DIR}/VulkanRendererWfg.cpp
        ${RENDERER_VULKAN_DIR}/VulkanRendererPipelineOpt.cpp
        ${RENDERER_VULKAN_DIR}/vk_dispatch.c
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_dll.c
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_common.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_shaders.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_mipmaps.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_generate.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_alpha.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_beta.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_gamma.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_delta.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_chain.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_pacer.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/lsfg_dxbc.cpp
        ${RENDERER_VULKAN_DIR}/lsfg/vkr_lsfg.cpp
        ${RENDERER_VULKAN_DIR}/view_transformation.cpp
        ${RENDERER_VULKAN_DIR}/xform.cpp
    )

    add_library(ludashix11 SHARED ${CORE_SOURCES} ${NATIVE_SOURCES} ${RENDERER_SOURCES}
        src/native_renderer.cpp src/native_egl_renderer.cpp src/native_displayx_renderer.cpp src/native_jni.cpp)
    target_compile_definitions(ludashix11 PRIVATE LUDASHI_NATIVE_X11=1 LSFG_DXBC_TRANSLATION=1)
    target_include_directories(ludashix11 PRIVATE
        ${RENDERER_VULKAN_DIR}
        ${CMAKE_CURRENT_SOURCE_DIR}/../winlator/renderer/vulkan
        ${CMAKE_CURRENT_BINARY_DIR}/..)
    target_include_directories(ludashix11 PRIVATE ${CMAKE_CURRENT_BINARY_DIR})
    target_link_libraries(ludashix11 PRIVATE android log vulkan EGL GLESv2 adrenotools dl atomic wfg dxbc)
else()
    add_executable(ludashix11_host ${CORE_SOURCES} ${NATIVE_SOURCES} tests/host_backend.cpp)
    set(LUDASHI_TARGET ludashix11_host)
    target_include_directories(ludashix11_host PRIVATE tests/stubs)
    target_link_libraries(ludashix11_host PRIVATE pthread)
    target_compile_definitions(ludashix11_host PRIVATE LUDASHI_HOST_TEST=1)
    add_executable(ludashix11_renderer_test tests/test_renderer.cpp src/native_renderer.cpp
        src/native_drawable.cpp core/drawable.cpp)
    target_include_directories(ludashix11_renderer_test PRIVATE tests/renderer_stubs tests/stubs . include third_party)
    target_compile_features(ludashix11_renderer_test PRIVATE cxx_std_20)
    target_compile_options(ludashix11_renderer_test PRIVATE -include ${CMAKE_CURRENT_SOURCE_DIR}/include/common.h)
    target_link_libraries(ludashix11_renderer_test PRIVATE pthread)
endif()
if(ANDROID)
    set(LUDASHI_TARGET ludashix11)
    if(TARGET xpp_window_shaders)
        add_dependencies(ludashix11 xpp_window_shaders)
    endif()
endif()
set_target_properties(${LUDASHI_TARGET} PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_include_directories(${LUDASHI_TARGET} PRIVATE . include third_party)
target_compile_definitions(${LUDASHI_TARGET} PRIVATE FMT_HEADER_ONLY=1)
target_compile_options(${LUDASHI_TARGET} PRIVATE "$<$<COMPILE_LANGUAGE:CXX>:-include;${CMAKE_CURRENT_SOURCE_DIR}/include/common.h>"
    -Wall -Wextra -Wno-unused-parameter -Wno-missing-field-initializers -fvisibility=hidden)
