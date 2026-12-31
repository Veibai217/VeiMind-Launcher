#!/usr/bin/env bash
# Reproducible native bridge build script (Linux host, Android NDK).
# Outputs libsdl-arc.so and libvmlrunner.so directly into ../app/src/main/jniLibs/<abi>/.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
PROJ_ROOT="$(cd "$ROOT/.." && pwd)"
NDK="${NDK_HOME:-${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/27.0.12077973}}"
if [[ -z "$NDK" || ! -d "$NDK" ]]; then
  echo "Please set NDK_HOME to Android NDK 27 path (e.g. /path/to/Android/Sdk/ndk/27.0.12077973)" >&2
  exit 1
fi

if [[ -n "${CMAKE_BIN:-}" ]]; then
  CMAKE="$CMAKE_BIN"
elif [[ -x "$ANDROID_HOME/cmake/3.22.1/bin/cmake" ]]; then
  CMAKE="$ANDROID_HOME/cmake/3.22.1/bin/cmake"
else
  CMAKE="cmake"
fi

ABIS="${@:-arm64-v8a armeabi-v7a x86_64}"

# Download SDL2 2.32.8 source if not cached (GitHub direct with gh-proxy fallback)
SDL_SRC="${SDL2_SOURCE:-$ROOT/deps/sdl2}"
if [[ ! -f "$SDL_SRC/include/SDL.h" ]]; then
  mkdir -p "$ROOT/deps"
  TAR="$ROOT/deps/SDL2-2.32.8.tar.gz"
  if [[ ! -f "$TAR" ]]; then
    curl -fL --retry 3 -o "$TAR" "https://github.com/libsdl-org/SDL/releases/download/release-2.32.8/SDL2-2.32.8.tar.gz" || \
    curl -fL --retry 3 -o "$TAR" "https://v4.gh-proxy.org/https://github.com/libsdl-org/SDL/releases/download/release-2.32.8/SDL2-2.32.8.tar.gz"
  fi
  mkdir -p "$SDL_SRC"
  tar -xzf "$TAR" -C "$SDL_SRC" --strip-components=1
fi

echo "== Preparing SDL2 patched tree =="
python3 "$ROOT/prepare_sdl2.py" "$SDL_SRC" "$ROOT/sdl2-patched"

STRIP="$(find "$NDK/toolchains/llvm/prebuilt" -name llvm-strip | head -n 1)"

for ABI in $ABIS; do
  echo "== Building $ABI =="
  SDL_B="$ROOT/build-sdl2/$ABI"
  BRIDGE_B="$ROOT/build-bridge/$ABI"

  "$CMAKE" -S "$ROOT/sdl2-patched" -B "$SDL_B" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM=android-24 \
    -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
    -DCMAKE_C_FLAGS="-I$ROOT/vml/include -ffunction-sections -fdata-sections" \
    -DSDL_SHARED=OFF -DSDL_STATIC=ON -DSDL_TEST=OFF -DSDL_TEST_LIBRARY=OFF \
    -DSDL_AUDIO=OFF -DSDL_HAPTIC=OFF -DSDL_JOYSTICK=OFF -DSDL_HIDAPI=OFF \
    -DSDL_POWER=OFF -DSDL_SENSOR=OFF -DSDL_LOCALE=OFF -DSDL_MISC=OFF -DSDL_FILESYSTEM=OFF \
    -DSDL_VULKAN=OFF -DSDL_OPENGL=OFF -DSDL_OPENGLES=ON -DSDL_RENDER=OFF -DSDL_CAMERA=OFF \
    -DSDL_OFFSCREEN=OFF -DSDL_DUMMYVIDEO=OFF

  "$CMAKE" --build "$SDL_B" --target SDL2-static -j "$(nproc)"

  "$CMAKE" -S "$ROOT" -B "$BRIDGE_B" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM=android-24 \
    -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release \
    -DVML_ROOT="$ROOT" \
    -DJNI_GEN_DIR="$ROOT/jni_gen" \
    -DSDL2_SOURCE_DIR="$ROOT/sdl2-patched" \
    -DSDL2_BUILD_DIR="$SDL_B"

  "$CMAKE" --build "$BRIDGE_B" -j "$(nproc)"

  # Strip debug symbols while keeping JNI dynamic exports
  "$STRIP" --strip-unneeded "$BRIDGE_B/libsdl-arc.so" "$BRIDGE_B/libvmlrunner.so"

  DEST="$PROJ_ROOT/app/src/main/jniLibs/$ABI"
  mkdir -p "$DEST"
  cp "$BRIDGE_B/libsdl-arc.so" "$BRIDGE_B/libvmlrunner.so" "$DEST/"
  echo "Installed into $DEST"
done
