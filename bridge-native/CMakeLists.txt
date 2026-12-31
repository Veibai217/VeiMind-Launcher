cmake_minimum_required(VERSION 3.22.1)
project(veimind_bridge LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Passed via -D from build_native.sh:
#   VML_ROOT            = /tmp/vml-bridge (or bridge-native dir in repo)
#   JNI_GEN_DIR         = dir containing arc_backend_sdl_jni_SDL.cpp/.h and SDLGL.cpp/.h
#   SDL2_SOURCE_DIR     = patched SDL2 source root
#   SDL2_BUILD_DIR      = SDL2 cmake binary dir (contains libSDL2.a and include/SDL_config.h)
#   ANDROID_ABI         = provided by NDK toolchain

add_library(sdl-arc SHARED
    ${VML_ROOT}/vml/bridge/bridge_jni.cpp
    ${JNI_GEN_DIR}/arc_backend_sdl_jni_SDL.cpp
    ${JNI_GEN_DIR}/arc_backend_sdl_jni_SDLGL.cpp
)

target_include_directories(sdl-arc PRIVATE
    ${VML_ROOT}/vml/include
    ${JNI_GEN_DIR}
    ${SDL2_SOURCE_DIR}/include
    ${SDL2_BUILD_DIR}/include
)

target_compile_options(sdl-arc PRIVATE
    -O2
    -fPIC
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -Wno-deprecated-declarations
    -Wno-unused-parameter
    -Wno-pointer-sign
)

# JNI functions must remain visible for HotSpot/ART dlsym lookup even with -fvisibility=hidden.
# JNIEXPORT in jni.h expands to __attribute__((visibility("default"))) which overrides target default.

target_link_options(sdl-arc PRIVATE
    -Wl,--gc-sections
    -Wl,--exclude-libs,ALL
    -Wl,-u,VML_bootstrap
)

target_link_libraries(sdl-arc PRIVATE
    ${SDL2_BUILD_DIR}/libSDL2.a
    android
    log
    m
    dl
    EGL
    GLESv2
    GLESv3
)

add_library(vmlrunner SHARED
    ${VML_ROOT}/vml/launcher/vml_runner.cpp
)

target_include_directories(vmlrunner PRIVATE
    ${VML_ROOT}/vml/include
)

target_compile_options(vmlrunner PRIVATE
    -O2
    -fPIC
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
    -Wno-unused-parameter
)

target_link_options(vmlrunner PRIVATE
    -Wl,--gc-sections
)

target_link_libraries(vmlrunner PRIVATE
    android
    log
    m
    dl
)
