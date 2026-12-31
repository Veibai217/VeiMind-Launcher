<div align="center">

# VeiMind Launcher

**An open-source Android launcher that runs Mindustry's desktop Java builds (`.jar`) directly on Android**

**Language / 语言:** [简体中文](README.md) | [English](README.en.md)

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20Material%203-757575?logo=jetpackcompose&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--3.0-blue)

**Author:** [Veibai](https://github.com/Veibai217/) · **Engineering & Documentation Collaboration:** WorkBuddy AI (Kimi)

</div>

---

> **Disclaimer:** VeiMind Launcher is an independent, third-party open-source project and is not affiliated with, endorsed by, or sponsored by Anuke or the official Mindustry team. Mindustry is copyrighted by its respective authors. The app **does not bundle or distribute the Mindustry game**. Game `.jar` files are downloaded by the user from the official [Anuken/Mindustry Releases](https://github.com/Anuken/Mindustry/releases), and Java runtimes are downloaded on demand from public OpenJDK Android builds.

---

## Table of Contents

- [Overview](#overview)
- [Features](#features)
- [In-Game Controls & HUD](#in-game-controls--hud)
- [Architecture](#architecture)
- [How It Works](#how-it-works)
- [Installation & Quick Start](#installation--quick-start)
- [Building from Source](#building-from-source)
- [GitHub Actions & In-App Updates](#github-actions--in-app-updates)
- [Bug Reports & Diagnostics](#bug-reports--diagnostics)
- [License & Third-Party Components](#license--third-party-components)

---

## Overview

**VeiMind Launcher** (`io.github.veibai.vml`) is a landscape-first Material Design 3 launcher for running Mindustry's **desktop Java `.jar` builds** on Android.

The official Android APK ships mobile-specific native libraries and touch UI, whereas desktop `Mindustry.jar` bundles glibc Linux / Windows / macOS shared libraries that cannot be loaded by Android's bionic linker, and uses JVM `.class` mod bytecode rather than Android's `classes.dex`. VeiMind Launcher bridges this gap with an **embedded bionic OpenJDK runtime, dual-VM isolation (ART + HotSpot), and a custom SDL2 video driver (`vml`)** — without modifying `Mindustry.jar` or requiring root.

- **UI & Design**: Immersive landscape layout with display-cutout awareness, Jetpack Compose + Material 3, left navigation drawer, bundled full `Youzai` typeface and white-background anchor icon, with R8 and `shrinkResources` enabled for release builds.
- **ABIs**: `arm64-v8a`, `armeabi-v7a`, `x86_64`.
- **Runtimes**: Automatic download and installation of Android bionic OpenJDK 17 / 21 / 25 (`MojoLauncher/android-openjdk-build-17-25`).

---

## Features

| Area | Capabilities |
| --- | --- |
| **Home & Onboarding** | Feature overview, GitHub project/author link ([Veibai217](https://github.com/Veibai217/)), one-tap runtime install guide, live permission status and shortcut buttons (notifications, install unknown apps, file access, battery optimization; all-files access is optional). |
| **Launch** | Per-instance JAR selection, RAM presets, audio toggle, touch UI mode (`-testMobile`), custom JVM and game arguments, and quick runtime install entry when Java is missing. |
| **Runtime Manager** | One-tap install/repair of OpenJDK 17, 21 and 25 (extracts only the device ABI slice to save space); bundled bridge `.so` status, ABI info and free storage; offline import of `.zip` / `.tar.xz` / `.tar.gz` packages; mirror mode selection and RTT probing. |
| **Version Browser** | Official `Anuken/Mindustry` Releases with fuzzy search (`1609` matches `v160.9`), release/pre-release/installed filters, grid or compact list layouts, pagination, changelogs and local `.jar` import. Four-tier fallback: GitHub REST API → disk cache → Atom feed → official tag list. |
| **Mod Browser** | Official `Anuken/MindustryMods` `mods.json` index; multi-field fuzzy search, type/tag filters, target-build compatibility filter and pagination. Save target can be a specific instance's `mods` folder or anywhere else via SAF. Live download progress shown in a top "Dynamic Island" capsule. |
| **Multi-Instance & Data Management** | Per-instance management of **mods, saves, maps and schematics** plus player name/UUID: batch import, raw or ZIP export, deletion; mod enable/disable writes `mod-<name>-enabled` into the game's native `settings.bin`; JAR swap, rename and delete; data directory policy (**isolated / shared / custom path**); full ZIP backup and restore with Zip Slip protection. |
| **In-Game Floating HUD** | Automatically collapses to a tiny "Menu" bubble once Mindustry finishes loading; tap to open live log and control card (ANSI codes stripped), drag freely, drag to bottom to hide, soft keyboard toggle, graceful quit and force stop. |
| **Personalization** | Categorized settings panels: custom imported icon, 5 `activity-alias` launcher icon color presets, pinned shortcuts; seed/HEX theme colors, dark/light mode, Material You dynamic color; custom `.ttf` font import or default Youzai font; **overall UI scale (0.70x–1.35x)** plus font scale; Simplified Chinese / Traditional Chinese / English. |
| **Two Notification Systems** | **Non-download events (no Toasts):** top-right cards that expand on tap (countdown pauses) and auto-dismiss after a 2-second progress bar. **Downloads:** top-center Dynamic Island pill (progress ring, percentage, speed, `+N` task badge) expanding into task controls with foreground-service keepalive. |
| **Diagnostics & Updates** | Log viewer with filtering, copy and `.txt` export covering launcher logs, `vm_stdout.log`, `last_log.txt`, `hs_err` and crash reports; GitHub Releases update check and in-app APK download/install. |

---

## In-Game Controls & HUD

### Touch & Input Mapping

| Gesture / Input | Action |
| --- | --- |
| Single-finger tap / drag | Left mouse button press, drag, release |
| Two-finger quick tap | Right mouse click (releases held left button first to prevent stuck state) |
| Two-finger slide | Mouse wheel scroll |
| External mouse | Left/middle/right buttons, wheel and hover motion |
| Hardware keyboard / soft keyboard | SDL scancode key events and UTF-8 `SDL_TEXTINPUT` text input |
| Android Back button | Toggle the in-game menu / log card |

### Floating Bubble & Log Card

- **Collapsed ("Menu" bubble)**: green dot = running, pulsing blue dot = starting, red dot = error. **Tap** to open the card; **drag** to move — it snaps to the nearest left/right safe edge on release and remembers its position.
- **Expanded (Log card)**:
  - Drag by the `⋮⋮` header to reposition. Tapping outside does **not** close it and passes touches through to the game, so you can watch logs while playing.
  - **Drag to the lower-middle screen area to hide**: border highlights and a "Release to collapse" hint appears; releasing folds it back into the bubble. A downward fling, **Collapse / Resume game**, or Back also closes it.
  - Footer controls: auto-scroll toggle, copy all logs, soft keyboard toggle, graceful quit (recommended) and confirmed force stop. On boot failure or abnormal exit the card reopens automatically with **Copy diagnostics**.

---

## Architecture

```mermaid
flowchart TB
    subgraph MAIN["Launcher Main Process (ART)"]
        UI["Compose Material 3 Screens"]
        VM["LauncherViewModel & Repositories"]
        DM["DownloadManager + Foreground Service<br/>Parallel segments · Slow-mirror circuit breaker · Resume"]
        NM["UiNotifier Top-Right Card Host"]
    end

    subgraph GAMEPROC["Isolated :game Process (game crashes don't kill launcher)"]
        subgraph ART_SIDE["ART Side (Window & Input)"]
            GA["GameActivity + GameSurfaceView<br/>SurfaceView / gestures / keyboard / IME"]
            RUNNER["libvmlrunner.so<br/>ANativeWindow* binding · stdout/stderr pipe capture"]
        end
        SHM["POSIX mmap shared page + AF_UNIX socketpair<br/>Native pointers and binary messages only"]
        subgraph VM_SIDE["Embedded HotSpot OpenJDK (bionic)"]
            BOOT["GameBootstrap + veimind-bridge.jar<br/>Preload bionic .so + SharedLibraryLoader.setLoaded"]
            SDL["libsdl-arc.so<br/>Pure-C 'vml' SDL video driver (EGL/GLES3) + JNI"]
            ARC["bionic libarc.so / libarc-freetype.so"]
            GAME["Unmodified Mindustry.jar<br/>DesktopLauncher.main (.class Java mods)"]
        end
    end

    JRE["OpenJDK 17/21/25 bionic runtime"]
    GH["GitHub Releases / MindustryMods<br/>Direct · https://v4.gh-proxy.org/ mirror"]

    UI --> VM --> DM
    VM --> GA
    GA --> RUNNER
    RUNNER <-->|"native pointers & byte streams"| SHM
    SHM <--> SDL
    BOOT --> SDL
    BOOT --> ARC
    BOOT --> GAME
    GAME --> SDL
    SDL -->|"eglSwapBuffers"| GA
    DM -.-> GH
    JRE --> VM_SIDE
```

**Tech stack**: Kotlin 2.0.21 · AGP 8.7.3 · Gradle 8.11.1 · Jetpack Compose BOM `2024.12.01` · Material 3 · JDK 17 · `compileSdk`/`targetSdk` 35 · `minSdk` 26 · NDK `27.0.12077973` · `org.tukaani:xz:1.9` · SDL2 `2.32.8` · OpenJDK 17/21/25 (bionic).

---

## How It Works

### 1. Dual-VM Isolation & Display Bridge
- **JVM launch**: Inside the isolated `:game` process, ART and HotSpot coexist as separate `JavaVM`s. The launcher starts HotSpot via OpenJDK's official `JLI_Launch` in `libjli.so` (on an 8MB native stack thread, with `-Xss2m`), keeps ART's `libsigchain` (resetting only `SIGQUIT` and ignoring `SIGPIPE`), never preloads `libjsig.so`, and loads runtime libs with `RTLD_LAZY | RTLD_GLOBAL`. No root and no external binary `exec`.
- **Pure-C `vml` video driver**: SDL's stock Android backend calls `SDLActivity` Java methods via JNI, which fails from HotSpot's `JNIEnv`. The custom C video driver `vml` (built into `libsdl-arc.so`) bridges `ANativeWindow*` pointers via shared memory into EGL/GLES3 rendering on Android's `SurfaceView` — **no `jobject` or `JNIEnv` is ever passed across VMs**.
- **Input & clipboard IPC**: Touch, wheel, keys and IME text travel over an `AF_UNIX` socketpair into `SDL_PushEvent` with `MSG_NOSIGNAL`; clipboard data passes through shared memory seqlocks.
- **Avoiding glibc extraction**: `GameBootstrap` `System.load()`s bionic `libsdl-arc.so`, `libarc.so` and `libarc-freetype.so` and calls `SharedLibraryLoader.setLoaded(...)` before `DesktopLauncher.main`, preventing Arc from unpacking desktop glibc `.so` files. 15 `*EXT` GL aliases map to GLES3 so Arc compiles `#version 300 es` shaders.
- **Scudo pointer tagging**: Disabled in `AndroidManifest.xml` (`android:allowNativeHeapPointerTagging="false"`, `android:memtagMode="off"`) for HotSpot/JNI pointer compatibility.

### 2. Data Isolation & Mods
- Redirects `-Dmindustry.data.dir`, `MINDUSTRY_DATA_DIR`, `XDG_DATA_HOME`, `user.home`, `user.dir`, `java.io.tmpdir` and `chdir()` so even the earliest `last_log.txt` write lands in the instance directory.
- Uses real writable POSIX paths (`filesDir/instances/<id>/data` by default) and streams external imports/exports via SAF on the app side — `content://` URIs are never passed to `java.io.File`.
- Patched `SdlApplication` reports `isDesktop()=false, isMobile()=true, isAndroid()=false` so `Vars.android=false`, allowing desktop `.class` Java mods to load through HotSpot's `URLClassLoader`.
- Mod toggles write the exact `settings.bin` key `mod-<name>-enabled` via an Arc-compatible binary reader/writer with zlib detection, atomic writes and `.bak` backups.

### 3. Cross-Version Arc Compatibility
Bridge `arc.backend.sdl.*` classes shadow each version's bundled Arc to keep SDL consistent across older builds (v135 through v160.9 series): reflective `NativeUtils` lookup, compatible `SdlGraphics` abstract methods (without referencing `Monitor`/`DisplayMode` signatures absent on newer Arc), reflective `SeqCompat` for `Seq.add` return-type differences, `WeakHashMap`-based IME state instead of `TextField.imeData`, and JNI forwarding aliases for legacy `Soloud.wavLoad`/`streamLoad` (plus safe no-op file dialog stubs).

### 4. Runtimes & Downloads
- Pure-Java `org.tukaani:xz` and safe TAR extraction (PAX/GNU headers, checksums, path containment, byte quotas) with staging validation (`libjvm.so`, `lib/modules`) and atomic replacement; offline archive import supported.
- Multi-threaded Range segmented downloading (default 6 threads) with resume and slow-mirror circuit breaking; falls back to single-stream when Range is unsupported.
- File downloads prefer `https://v4.gh-proxy.org/` prepended to the original URL in `auto` mode, with direct GitHub fallback and `api.github.com` direct-first; custom mirror prefixes supported.

### 5. Memory Safety & Crash Black Box
- `HeapSafety` caps excessive `-Xmx` against real device free/total RAM (Mindustry's `[RAM] Available` line reports `Runtime.maxMemory()`, not device RAM) and caps `-XX:MaxDirectMemorySize` (128–256MB) to reduce LMK/OOM SIGKILL kills. `1G–1.5G` per instance is recommended.
- `GameHudOverlay` runs with hardware acceleration disabled to avoid MIUI `libMiGL` conflicts, adhering to `OverlayRenderPolicy` (no overscroll glow, shadows or magnifier layers that require `Canvas.drawRenderNode` on a software canvas).
- `VmlExitDiagnostics` intercepts `System.exit` stacks, uncaught exceptions and shutdown hooks — writing synced files and sending over IPC directly — cross-checked with Android `ApplicationExitInfo` (LMK, native signals with tombstones, Java exceptions, clean exit 0) and Mindustry's own `crash_*.txt` files. Clean exits never show false crash alerts.

---

## Installation & Quick Start

### Requirements
- Android **8.0 (API 26)+**, 64-bit `arm64-v8a` recommended.
- At least **1 GB** free storage for the runtime and instances.
- Network access for downloading Java and game `.jar` files.

### Three Steps
1. Open **Runtime (运行环境)** and install **OpenJDK 21** (17 or 25 also supported).
2. Open **Versions (版本下载)** and download an official release such as `v160.9` or `v146` (or import a local `.jar`).
3. Open **Launch (启动)**, pick the instance (keep RAM at **1G–1.5G**) and tap **Launch**.

> Game data lives in the app's private directory by default, so **"All files access" is not required**.

---

## Building from Source

### Requirements
- JDK **17**, Android SDK Platform **35** + Build-Tools **35.0.0**
- NDK **27.0.12077973** + CMake **3.22.1** (only when rebuilding native `.so` files)
- Gradle Wrapper **8.11.1** (bundled)

```bash
git clone https://github.com/Veibai217/VeiMind-Launcher.git
cd VeiMind-Launcher
```

### Signing (Optional)
No private keys or passwords are committed. To sign Release builds with your own PKCS12 certificate, create `keystore.properties` (see `keystore.properties.example`):

```properties
storeFile=keystore-local/your-release.jks
storePassword=your_store_password
keyAlias=your_alias
keyPassword=your_key_password
```

Both `key=value` and `key "value"` formats are supported. Without `keystore.properties`, Release builds fall back to debug signing so forks build out of the box.

### Build & Test
```bash
./gradlew :app:testReleaseUnitTest   # JVM unit tests
./gradlew :app:assembleRelease       # R8 + shrinkResources Release APK
./gradlew :app:assembleDebug         # Beta Debug APK
```

Outputs: `app/build/outputs/apk/release/app-release.apk` and `app/build/outputs/apk/debug/app-debug.apk`.

### Rebuilding Bridge Components (only after editing `bridge-native/`)
Prebuilt bridge `.so` and `veimind-bridge.jar` are committed to the repo. After modifying bridge sources:

```bash
export ANDROID_HOME=/path/to/Android/Sdk
./bridge-native/build_native.sh arm64-v8a armeabi-v7a x86_64
./bridge-native/build_bridge_jar.sh /path/to/Mindustry.jar /path/to/jdk17
```

### Automated Versioning (`app/build.gradle`, `Asia/Shanghai`)
| Build | versionName | Example | versionCode |
| --- | --- | --- | --- |
| Release | `Official-YYYYmmdd` | `Official-20270101` | `YYYYmmdd` |
| Debug | `Beta-YYYYmmdd` | `Beta-20270101` | `YYYYmmdd` |

Use `-PbuildDate=20270101` for reproducible date pinning.

---

## GitHub Actions & In-App Updates

`.github/workflows/build.yml` runs unit tests and builds APKs on manual dispatch (`workflow_dispatch`), pushes to `main`/`master`, and `Official-*` / `Beta-*` tags; tag pushes attach both APKs to the GitHub Release automatically.

Add these repository **Settings → Secrets and variables → Actions** to enable cloud signing:

- `SIGNING_KEYSTORE_BASE64` (base64-encoded `.jks`)
- `SIGNING_STORE_PASSWORD`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`

The in-app updater checks GitHub Releases in **`Veibai217/VeiMind-Launcher`** by default (configurable under Settings → Updates) and installs non-debug release APKs via `FileProvider`. Keeping the repository name `VeiMind-Launcher` makes in-app auto-update work out of the box.

---

## Bug Reports & Diagnostics

Please open an [issue](https://github.com/Veibai217/VeiMind-Launcher/issues) with logs exported from the in-app **Logs (日志诊断)** page:

- `vm_stdout.log` (JVM stdout/stderr, `GameBootstrap`, SDL/EGL and Java exceptions)
- `last_log.txt` (Mindustry's own log)
- `crashes/vml-exit-analysis.txt` (automated exit cause analysis), `crash_*.txt` (Mindustry crash reports, also in `.local/share/Mindustry/`), `vml-jvm-exit.txt`, `vml-art-crash.txt`, and `hs_err_pid*.log`
- Game version (e.g. `v160.9`), JRE version (17/21/25), device model, Android version, ABI, instance RAM setting and reproduction steps.

---

## License & Third-Party Components

Released under the **GNU General Public License v3.0 (GPL-3.0)** (see [`LICENSE`](LICENSE)) for compatibility with Mindustry, which is also GPL-3.0.

See [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) and [`bridge-native/README.md`](bridge-native/README.md) for full notices: Mindustry (GPL-3.0, not bundled), Arc (Apache-2.0), SDL2 (Zlib), SoLoud (Zlib), FreeType (FTL/GPLv2), OpenJDK (GPL-2.0 with Classpath Exception, downloaded separately), xz-java (0BSD/Public Domain), and Jetpack Compose / AndroidX / Kotlin (Apache-2.0).
