# VeiMind Native Display Bridge (`bridge-native/`)

This directory contains the complete, reproducible source and build scripts for VeiMind's embedded-JVM display/input bridge. Prebuilt binaries for `arm64-v8a`, `armeabi-v7a`, and `x86_64` are already included in `app/src/main/jniLibs/`, so normal APK builds do **not** require running these scripts. Rebuild only when modifying bridge code.

## Why This Bridge Exists

Mindustry v8 (`v160.9`) desktop JAR uses `arc.backend.sdl.SdlApplication` and bundles only desktop glibc/MSVC/macOS native libraries. Running that JAR inside Android requires solving three problems simultaneously:

1. **Native library format:** Android's linker is bionic, not glibc. We statically link SDL2 (2.32.8) into `libsdl-arc.so` for bionic and bundle official Arc bionic `libarc.so` / `libarc-freetype.so`.
2. **Dual JavaVM conflict:** Android ART and the embedded OpenJDK HotSpot JVM run in the same process but have completely separate heaps. Passing `jobject` or `JNIEnv` between them causes instant crashes.
3. **GLSL & Java mod compatibility:** Desktop Arc shaders default to `#version 150` and desktop `Mods` expects `classes.dex` if `Vars.android` is true.

## How It Works

### Pure-C `"vml"` SDL Video Driver
- Registered first in SDL2's `bootstrap[]` array (`prepare_sdl2.py` patches `SDL_video.c`, `SDL_config.h.cmake` and `SDL_egl.c`, and disables Android JNI-dependent SDL modules).
- Uses only EGL + OpenGL ES (`libEGL.so`, `libGLESv2.so`, `libGLESv3.so`) and an `ANativeWindow*` C pointer obtained on the ART side.
- Communicates with ART **exclusively** via:
  - a POSIX `mmap(MAP_SHARED|MAP_ANONYMOUS)` page (`vml/include/vml_shared.h` layout: surface size, atomic generation counter, seqlock-protected clipboard and `ANativeWindow*` pointer), and
  - a full-duplex `AF_UNIX` socketpair for input events and HotSpot→ART requests (open URL, show/hide soft keyboard IME, set clipboard, status updates).
- Socket writes use `send(..., MSG_NOSIGNAL)` so closed sockets never raise a process-killing `SIGPIPE`.

### `veimind-bridge.jar`
- Placed **before** `Mindustry.jar` on `-Djava.class.path` so its `arc.backend.sdl.*` classes shadow the ones inside Mindustry's JAR.
- `GameBootstrap` preloads bionic `.so` files via `System.load(absolutePath)` and marks them loaded via `arc.util.SharedLibraryLoader.setLoaded(...)` before `DesktopLauncher.main` runs.
- Patched `SdlApplication` platform flags:
  - `getType() = ApplicationType.android` (GLES graphics detection)
  - `isDesktop() = false` (forces GLSL `#version 300 es` preprocessing)
  - `isMobile() = true` (ensures `out lowp vec4 fragColor;` gets explicit precision, mandatory in GLSL ES 3.00)
  - `isAndroid() = false` (keeps `Vars.android = false`, so Java `.class` mods load via `URLClassLoader` rather than requiring `classes.dex`)

### JRE Launch (`vml/launcher/vml_runner.cpp` — `libvmlrunner.so`)
Loaded by ART in the isolated `:game` process:
1. Creates the mmap page and socketpair.
2. Preloads `<jre>/lib/server/libjvm.so` and companion `.so` files in dependency order with `RTLD_NOW | RTLD_GLOBAL` so internal HotSpot `System.loadLibrary` calls resolve by SONAME.
3. Redirects stdout/stderr to a pipe captured into `<dataDir>/vm_stdout.log` and streamed to Compose UI.
4. Calls `JNI_CreateJavaVM` with `-Dmindustry.data.dir`, `user.home`, `XDG_DATA_HOME`, `java.class.path=<bridgeJar>:<Mindustry.jar>`, `--add-opens` flags and `-Dvml.shm` / `-Dvml.sock`.
5. Invokes `io.github.veibai.vml.bridge.GameBootstrap.main(String[])` on a dedicated native thread.

## Rebuilding

### 1. Bridge JAR (`veimind-bridge.jar`)
```bash
export JAVA_HOME=/path/to/jdk-17
./build_bridge_jar.sh [path/to/Mindustry.jar]
```
Downloads `Mindustry.jar` v160.9 (with `https://v4.gh-proxy.org/` fallback) if not supplied, compiles `java-src/` with `--release 17` and writes `../app/src/main/assets/bridge/veimind-bridge.jar`.

### 2. Native `.so` Libraries (`libsdl-arc.so`, `libvmlrunner.so`)
Requires Linux host, Android NDK 27, CMake 3.22+, and Python 3.

```bash
export ANDROID_HOME=/path/to/Android/Sdk
export NDK_HOME=$ANDROID_HOME/ndk/27.0.12077973
./build_native.sh arm64-v8a armeabi-v7a x86_64
```

- Fetches SDL2 `2.32.8` source if not cached (`deps/`), patches via `prepare_sdl2.py`, builds static `libSDL2.a`, then builds `libsdl-arc.so` using pre-generated jnigen JNI wrappers in `jni_gen/`.
- Uses `c++_static` STL so `libsdl-arc.so` has zero dependency on `libc++_shared.so`.
- Strips debug symbols via `llvm-strip` and copies outputs into `../app/src/main/jniLibs/<abi>/`.
- `app/src/main/jniLibs/<abi>/libarc.so` and `libarc-freetype.so` are official prebuilt binaries from Arc commit `2f367c89060e89f743982012fba27c932736b050` (Apache-2.0).

### Regenerating `jni_gen/` (Only Needed If Updating Arc Version)
`jni_gen/` holds jnigen-generated C++ JNI wrappers from Arc's `SDL.java` and `SDLGL.java` (jnigen `3.1.2`). If upgrading the Arc commit, run Arc's `backend-sdl` `jnigen` Gradle task with `arc-core` classes on its classpath output directory, then copy `arc_backend_sdl_jni_SDL.cpp/.h` and `arc_backend_sdl_jni_SDLGL.cpp/.h` into `jni_gen/`, and recompile the Java sources in `java-src` against the matching `Mindustry.jar`.

## Licenses

- `vml/` custom driver, bridge JNI and launcher C++ code: project license (GPL-3.0).
- `java-src/arc/backend/sdl/*` adapted from Anuken/Arc: Apache License 2.0.
- SDL2 statically linked: zlib License.
