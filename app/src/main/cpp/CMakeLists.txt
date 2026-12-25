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
# The processor part is a library of its own, which the app loads when it starts.
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
if(NOT ANDROID_ABI STREQUAL "arm64-v8a")
    # only the test phone on GitHub: one plain build is enough there
    set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
else()
    # Phones: the CPU part is built several times, for older and newer processors, and the app loads the fastest one the phone can run.
    set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
    set(GGML_SYSTEM_ARCH "ARM" CACHE STRING "" FORCE)
    # Arm's own routines for these processors (KleidiAI, Apache-2.0): on an ARM server Qwen3.5 2B wrote 26 to 36% faster
    # with them and read 11 to 16% faster, with the builds for older and for newer processors alike.
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
endif()

# The part for the graphics chip (Vulkan), only in test APKs: it goes into the app when it has been measured to be faster on a phone.
option(THUNAI_GPU "Build the part of llama.cpp for the graphics chip" OFF)
if(THUNAI_GPU)
    # the NDK has the plain C headers only
    FetchContent_Declare(vulkan_headers
        URL https://github.com/KhronosGroup/Vulkan-Headers/archive/refs/tags/v1.4.341.tar.gz
        URL_HASH SHA256=8876aad926b2e72bdefddc34885472d5332e2d20aa3ed57313466f0bc982cf3f
        SOURCE_SUBDIR unused
        DOWNLOAD_EXTRACT_TIMESTAMP ON)
    FetchContent_MakeAvailable(vulkan_headers)
    set(Vulkan_INCLUDE_DIR "${vulkan_headers_SOURCE_DIR}/include" CACHE PATH "" FORCE)
    set(GGML_VULKAN ON CACHE BOOL "" FORCE)
    if(ANDROID)
        # It needs Android 9's Vulkan library. On an older Android it can't be loaded, and the processor does the work.
        set(Vulkan_LIBRARY "${CMAKE_SYSROOT}/usr/lib/${CMAKE_LIBRARY_ARCHITECTURE}/28/libvulkan.so" CACHE FILEPATH "" FORCE)
    endif()
endif()

FetchContent_MakeAvailable(llama)
if(THUNAI_GPU)
    # Another name than llama.cpp looks for: it is loaded only when the app asks for it. The headers come before the NDK's own.
    set_target_properties(ggml-vulkan PROPERTIES OUTPUT_NAME thunaigpu)
    target_include_directories(ggml-vulkan BEFORE PRIVATE "${vulkan_headers_SOURCE_DIR}/include")
endif()

add_library(aihelper SHARED llm.cpp)
target_link_libraries(aihelper llama ggml)
if(ANDROID)
    target_link_libraries(aihelper log)
endif()

# The test of the Pixel 9's TPU, only in test APKs: once as a program, which has a name like a library so that Android unpacks it, and once to load into the app.
# It only brings the way to Google's own library, which is on the phone.
option(THUNAI_TPU "Build the test of the TPU" OFF)
if(THUNAI_TPU)
    set(TPU ${CMAKE_CURRENT_SOURCE_DIR}/../../tpu/cpp)
    add_library(tpu_parts STATIC ${TPU}/tpu_chat.c ${TPU}/g4/npu_g4.c ${TPU}/g4/g4_tflite.c ${TPU}/g4/spm_bpe.c ${TPU}/g4/json.c)
    target_include_directories(tpu_parts PUBLIC ${TPU}/g4)
    set_target_properties(tpu_parts PROPERTIES POSITION_INDEPENDENT_CODE ON)
    if(NOT ANDROID_ABI STREQUAL "arm64-v8a")
        # the test phones on GitHub have no TPU: there it can pretend, so that everything around it is tested
        target_compile_definitions(tpu_parts PUBLIC TPU_PRETEND)
    endif()
    target_link_libraries(tpu_parts PUBLIC m dl z)
    add_executable(thunaitpu ${TPU}/tpu_main.c)
    set_target_properties(thunaitpu PROPERTIES PREFIX "lib" SUFFIX ".so" RUNTIME_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")
    target_link_libraries(thunaitpu PRIVATE tpu_parts)
    add_library(thunaitpuinside SHARED ${TPU}/tpu_inside.c)
    target_link_libraries(thunaitpuinside PRIVATE tpu_parts)
endif()
