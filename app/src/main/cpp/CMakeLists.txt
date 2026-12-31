cmake_minimum_required(VERSION 3.22.1)
project(wavpack_jni C)

include(FetchContent)
FetchContent_Declare(
    wavpack
    GIT_REPOSITORY https://github.com/dbry/WavPack.git
    GIT_TAG 5.8.0
    GIT_SHALLOW TRUE
)
set(WAVPACK_BUILD_PROGRAMS OFF CACHE BOOL "" FORCE)
set(WAVPACK_BUILD_DOCS OFF CACHE BOOL "" FORCE)
set(WAVPACK_BUILD_TESTS OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(wavpack)

add_library(wavpack_jni SHARED wavpack_jni.c)

target_include_directories(wavpack_jni PRIVATE ${wavpack_SOURCE_DIR}/include)
target_link_libraries(wavpack_jni PRIVATE wavpack log)
