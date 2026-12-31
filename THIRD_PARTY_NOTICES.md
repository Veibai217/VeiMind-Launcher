# Third-Party Notices

VeiMind Launcher acknowledges and thanks the following open-source projects. Each component remains under its own license; no ownership of upstream code is claimed.

## 1. Mindustry (Game Runtime — NOT bundled in APK)
- **Project:** https://github.com/Anuken/Mindustry
- **License:** GNU General Public License v3.0 (GPL-3.0)
- **Usage:** Users download official `Mindustry.jar` releases from Anuken's GitHub Releases at runtime. VeiMind's engineering is informed by reading Mindustry source code (data directories, mod loader, mod browser URLs, `settings.bin` semantics).
- Copyright (c) Anuken and contributors.

## 2. Arc (Framework Classes & Bionic Native Libraries)
- **Project:** https://github.com/Anuken/Arc
- **License:** Apache License 2.0
- **Usage:**
  - Modified `arc.backend.sdl.*` classes compiled into `assets/bridge/veimind-bridge.jar` (source included in `bridge-native/java-src/`). Apache 2.0 NOTICE requirement: `SdlApplication.java` and `SdlGraphics.java` are adapted from Arc (`backends/backend-sdl`).
  - Official prebuilt Android bionic `libarc.so` and `libarc-freetype.so` extracted from Arc commit `2f367c89060e89f743982012fba27c932736b050` (`natives/natives-android/libs` and `natives/natives-freetype-android/libs`).

## 3. Simple DirectMedia Layer (SDL2)
- **Project:** https://github.com/libsdl-org/SDL (version 2.32.8)
- **License:** zlib License
- **Usage:** Statically linked (minimal POSIX/GLES configuration) into `libsdl-arc.so` to power our custom pure-C `"vml"` video driver.
- Copyright (C) 1997–2025 Sam Lantinga <slouken@libsdl.org>

## 4. SoLoud Audio Engine
- **Project:** https://github.com/Anuken/soloud (fork used by Arc, version tag `2026.09.04`)
- **License:** zlib License
- **Usage:** Compiled inside official Arc `libarc.so` for audio playback via OpenSL ES on Android.

## 5. FreeType
- **Project:** https://freetype.org / https://github.com/freetype/freetype
- **License:** Dual-licensed under FreeType License (FTL, BSD-like) or GPLv2. FreeType License applies here.
- **Usage:** Compiled inside official Arc `libarc-freetype.so` for desktop font rasterization.

## 6. OpenJDK (Downloaded Separately as Runtime)
- **Project:** OpenJDK (Android bionic builds packaged by MojoLauncher / PojavLauncher ecosystem: https://github.com/MojoLauncher/android-openjdk-build-17-25)
- **License:** GNU General Public License v2.0 with the Classpath Exception
- **Usage:** Downloaded on demand by the user via the Runtime page; not bundled inside the APK.

## 7. xz-java (`org.tukaani:xz`)
- **Project:** https://tukaani.org/xz/java.html
- **License:** 0BSD / Public Domain
- **Usage:** Pure-Java decompression of `.tar.xz` runtime entries in Android without executing native binaries.

## 8. AndroidX, Jetpack Compose & Kotlin
- **Projects:** Google Jetpack / AndroidX (Compose, Material3, Activity, Lifecycle, Core) and JetBrains Kotlin & Kotlinx Coroutines
- **License:** Apache License 2.0
