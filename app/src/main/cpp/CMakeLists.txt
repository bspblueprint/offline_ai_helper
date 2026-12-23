cmake_minimum_required(VERSION 3.22.1)
project(aihelper C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp, a fixed version: the same code every build. Its MIT licence is in the app's About screen.
include(FetchContent)
set(LLAMA_TAG b13663)
FetchContent_Declare(llama
    URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/${LLAMA_TAG}.tar.gz
    URL_HASH SHA256=d803dd3f06e2f7c2ce198ea9c358040322d2d9e10e9c1eeb5db765f65e00058b
    PATCH_COMMAND ${CMAKE_COMMAND} -P ${CMAKE_CURRENT_LIST_DIR}/patch-llama.cmake
    DOWNLOAD_EXTRACT_TIMESTAMP ON)

set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(LLAMA_STANDALONE OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
# The processor part and the graphics part are libraries of their own, which the app loads when it needs them.
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
if(NOT ANDROID_ABI STREQUAL "arm64-v8a")
    # only the test phone on GitHub: one plain build is enough there
    set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
else()
    # Phones: the CPU part is built several times, for older and newer processors, and the app loads the fastest one the phone can run.
    set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
    set(GGML_SYSTEM_ARCH "ARM" CACHE STRING "" FORCE)
endif()

# The graphics chip (GPU), through Vulkan. The NDK's Vulkan headers are too old for llama.cpp, so these are Khronos's own, a fixed version.
FetchContent_Declare(vulkan_headers
    URL https://github.com/KhronosGroup/Vulkan-Headers/archive/refs/tags/v1.4.372.tar.gz
    URL_HASH SHA256=836b7b577972bbc7b263a0f42471dae3763f73b1c9936c07995abf53daaaa182
    DOWNLOAD_EXTRACT_TIMESTAMP ON
    SOURCE_SUBDIR headers-only)
FetchContent_MakeAvailable(vulkan_headers)
set(Vulkan_INCLUDE_DIR "${vulkan_headers_SOURCE_DIR}/include" CACHE PATH "" FORCE)
if(ANDROID)
    # Android 11's list of Vulkan functions. The app itself runs on Android 8, whose list is too short; there this library just doesn't load.
    set(Vulkan_LIBRARY "${CMAKE_SYSROOT}/usr/lib/${CMAKE_LIBRARY_ARCHITECTURE}/30/libvulkan.so" CACHE FILEPATH "" FORCE)
endif()
set(GGML_VULKAN ON CACHE BOOL "" FORCE)

FetchContent_MakeAvailable(llama)
# Under a name of its own, llama.cpp doesn't load it at start; the app does, once someone wants the graphics chip.
set_target_properties(ggml-vulkan PROPERTIES OUTPUT_NAME thunai-gpu)

add_library(aihelper SHARED llm.cpp)
target_link_libraries(aihelper llama ggml ${CMAKE_DL_LIBS})
if(ANDROID)
    target_link_libraries(aihelper log)
endif()
