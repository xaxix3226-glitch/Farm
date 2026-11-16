cmake_minimum_required(VERSION 3.22.1)
project("whisper-android")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Optimization flags for ARM64
if (${ANDROID_ABI} STREQUAL "arm64-v8a")
    add_compile_options(-O3 -fPIC -DGGML_USE_CPU)
endif()

add_library(
    whisper
    SHARED
    whisper-jni.cpp
)

target_include_directories(
    whisper
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
)

find_library(log-lib log)

target_link_libraries(
    whisper
    ${log-lib}
)
