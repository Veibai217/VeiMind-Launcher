#!/usr/bin/env python3
"""
Prepare a patched SDL2 source tree for VeiMind Launcher's pure-C 'vml' video driver.

Changes applied deterministically to a clean SDL 2.32.8 tree:
1. Disable Android Java SDLActivity JNI modules (core/android, video/android, audio/android,
   joystick/android, filesystem/android, etc.) - these expect an ART SDLActivity class which
   cannot be called from a HotSpot JVM thread.
2. Compile our custom src/video/vml driver (SDL_VIDEO_DRIVER_VML) and register it FIRST in
   SDL_video.c bootstrap[] so it is selected by default for SDL_Init(SDL_INIT_VIDEO).
3. Patch SDL_egl.c default library names for VML to Android's libEGL.so / libGLESv2.so.
4. Keep POSIX timers, pthreads, dlopen loadso, atomic and core event queue intact.
"""
import os
import re
import shutil
import sys

SRC_SDL = sys.argv[1]
DST_SDL = sys.argv[2]
VML_DIR = os.path.dirname(os.path.abspath(__file__))

if os.path.exists(DST_SDL):
    shutil.rmtree(DST_SDL)
shutil.copytree(SRC_SDL, DST_SDL, symlinks=True)

# Copy vml driver files
vml_dst_dir = os.path.join(DST_SDL, 'src', 'video', 'vml')
os.makedirs(vml_dst_dir, exist_ok=True)
for name in ('SDL_vmlvideo.h', 'SDL_vmlvideo.c', 'SDL_vmlstubs.c'):
    shutil.copy2(os.path.join(VML_DIR, 'vml', 'sdl_vml', name), os.path.join(vml_dst_dir, name))

# --- Patch CMakeLists.txt if(ANDROID) block (the big platform block) ---
cmake_path = os.path.join(DST_SDL, 'CMakeLists.txt')
lines = open(cmake_path, encoding='utf-8').read().splitlines()

start_idx = None
for i, line in enumerate(lines):
    if line.strip() == 'if(ANDROID)':
        # platform block around line 1262 is the first bare `if(ANDROID)` in Platform-specific settings
        start_idx = i
        break
assert start_idx is not None, 'if(ANDROID) platform block not found'

# The platform block is `if(ANDROID) ... elseif(UNIX ...) ... endif()`. Replace ONLY the
# if(ANDROID) branch body, keeping `if(ANDROID)` and the following `elseif(...)` intact.
end_idx = None
for j in range(start_idx + 1, len(lines)):
    s = lines[j]
    if s.startswith('elseif(') or s.startswith('else(') or s.startswith('endif('):
        end_idx = j  # exclusive
        break
assert end_idx is not None, 'Top-level elseif/endif after if(ANDROID) not found'

new_block = '''if(ANDROID)
  # VeiMind custom Android configuration: pure C/POSIX + native EGL/GLES, no SDLActivity JNI.
  set(SDL_FILESYSTEM 0 CACHE BOOL "Disable SDL filesystem" FORCE)
  set(SDL_HAPTIC 0 CACHE BOOL "Disable SDL haptic" FORCE)
  set(SDL_JOYSTICK 0 CACHE BOOL "Disable SDL joystick" FORCE)
  set(SDL_HIDAPI 0 CACHE BOOL "Disable SDL HIDAPI" FORCE)
  set(SDL_POWER 0 CACHE BOOL "Disable SDL power" FORCE)
  set(SDL_SENSOR 0 CACHE BOOL "Disable SDL sensor" FORCE)
  set(SDL_LOCALE 0 CACHE BOOL "Disable SDL locale" FORCE)
  set(SDL_MISC 0 CACHE BOOL "Disable SDL misc" FORCE)
  set(SDL_AUDIO 0 CACHE BOOL "Disable SDL audio" FORCE)
  set(SDL_CAMERA 0 CACHE BOOL "Disable SDL camera" FORCE)

  list(APPEND SOURCE_FILES ${ANDROID_NDK}/sources/android/cpufeatures/cpu-features.c)

  # SDL_spinlock.c needs ARM mode on armeabi-v7a
  cmake_push_check_state(RESET)
  set(CMAKE_REQUIRED_FLAGS "-Werror=unused-command-line-argument")
  check_c_compiler_flag(-marm HAVE_ARM_MODE)
  if(HAVE_ARM_MODE)
    set_property(SOURCE "${SDL2_SOURCE_DIR}/src/atomic/SDL_spinlock.c" APPEND_STRING PROPERTY COMPILE_FLAGS " -marm")
  endif()
  cmake_pop_check_state()

  if(SDL_LOADSO)
    set(SDL_LOADSO_DLOPEN 1)
    file(GLOB LOADSO_SOURCES ${SDL2_SOURCE_DIR}/src/loadso/dlopen/*.c)
    list(APPEND SOURCE_FILES ${LOADSO_SOURCES})
    set(HAVE_SDL_LOADSO TRUE)
  endif()

  if(SDL_TIMERS)
    set(SDL_TIMER_UNIX 1)
    file(GLOB TIMER_SOURCES ${SDL2_SOURCE_DIR}/src/timer/unix/*.c)
    list(APPEND SOURCE_FILES ${TIMER_SOURCES})
    set(HAVE_SDL_TIMERS TRUE)
  endif()

  if(SDL_VIDEO)
    set(SDL_VIDEO_DRIVER_VML 1)
    set(SDL_VIDEO_DRIVER_DUMMY 0)
    file(GLOB VML_VIDEO_SOURCES ${SDL2_SOURCE_DIR}/src/video/vml/*.c)
    list(APPEND SOURCE_FILES ${VML_VIDEO_SOURCES})
    set(HAVE_SDL_VIDEO TRUE)

    list(APPEND EXTRA_LIBS dl log android m)
    target_compile_definitions(sdl-build-options INTERFACE "-DGL_GLEXT_PROTOTYPES")

    if(SDL_OPENGLES)
      set(SDL_VIDEO_OPENGL_EGL 1)
      set(HAVE_OPENGLES TRUE)
      set(SDL_VIDEO_OPENGL_ES 1)
      set(SDL_VIDEO_RENDER_OGL_ES 1)
      set(SDL_VIDEO_OPENGL_ES2 1)
      set(SDL_VIDEO_RENDER_OGL_ES2 1)
      list(APPEND EXTRA_LIBS GLESv2 GLESv3 EGL)
    endif()
  endif()
  CheckPTHREAD()

  list(APPEND EXTRA_LIBS dl log android)'''.splitlines()

lines[start_idx:end_idx] = new_block + ['', '']
open(cmake_path, 'w', encoding='utf-8').write('\n'.join(lines) + '\n')

# --- Patch SDL_video.c bootstrap list ---
sv_path = os.path.join(DST_SDL, 'src', 'video', 'SDL_video.c')
sv = open(sv_path, encoding='utf-8').read()
old_boot = 'static VideoBootStrap *bootstrap[] = {\n'
assert old_boot in sv
sv = sv.replace(old_boot, old_boot + '#ifdef SDL_VIDEO_DRIVER_VML\n    &VML_bootstrap,\n#endif\n', 1)
# extern declaration via SDL_video.h? VideoBootStrap type is in SDL_sysvideo.h
extern_marker = '/* Available video drivers */'
assert extern_marker in sv
sv = sv.replace(extern_marker, '#ifdef SDL_VIDEO_DRIVER_VML\n#include "vml/SDL_vmlvideo.h"\n#endif\n\n' + extern_marker, 1)
open(sv_path, 'w', encoding='utf-8').write(sv)

# --- Patch SDL_egl.c default library names for VML ---
egl_path = os.path.join(DST_SDL, 'src', 'video', 'SDL_egl.c')
egl = open(egl_path, encoding='utf-8').read()
old_elif = '#elif defined(SDL_VIDEO_DRIVER_ANDROID) || defined(SDL_VIDEO_DRIVER_VIVANTE)'
assert old_elif in egl
egl = egl.replace(old_elif, '#elif defined(SDL_VIDEO_DRIVER_ANDROID) || defined(SDL_VIDEO_DRIVER_VIVANTE) || defined(SDL_VIDEO_DRIVER_VML)', 1)
open(egl_path, 'w', encoding='utf-8').write(egl)

# Ensure SDL_VIDEO_DRIVER_VML is actually defined in generated SDL_config.h (SDL_config.h.cmake
# only templates known options; literal #define lines pass straight through).
cfg_tpl = os.path.join(DST_SDL, 'include', 'SDL_config.h.cmake')
with open(cfg_tpl, 'a', encoding='utf-8') as f:
    f.write('\n#ifndef SDL_VIDEO_DRIVER_VML\n#define SDL_VIDEO_DRIVER_VML 1\n#endif\n')

print('Prepared patched SDL2 tree at', DST_SDL)
