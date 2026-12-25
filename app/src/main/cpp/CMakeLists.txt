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

FetchContent_MakeAvailable(llama)

add_library(aihelper SHARED llm.cpp)
target_link_libraries(aihelper llama ggml)
if(ANDROID)
    target_link_libraries(aihelper log)
endif()
