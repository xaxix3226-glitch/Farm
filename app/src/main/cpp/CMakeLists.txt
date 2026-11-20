cmake_minimum_required(VERSION 3.22.1)
project("clipfarm-whisper")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Always compile native code optimized, even for debug APKs (otherwise transcription is extremely slow).
set(CMAKE_BUILD_TYPE "Release" CACHE STRING "" FORCE)

# Download and build the real whisper.cpp (and ggml) at build time.
include(FetchContent)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    whisper_cpp
    GIT_REPOSITORY https://github.com/ggml-org/whisper.cpp.git
    GIT_TAG v1.9.3
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(whisper_cpp)

# Our JNI bridge. Named clipfarm_whisper because "whisper" is already whisper.cpp's own target.
add_library(clipfarm_whisper SHARED whisper-jni.cpp)

find_library(log-lib log)
target_link_libraries(clipfarm_whisper whisper ${log-lib} android)
