<div align="center">

# VeiMind Launcher

**An Android launcher for Mindustry desktop JAR builds · Multi-instance isolation · Mod toolkit · Native SDL + GLES display bridge**

**Language Switch / 语言切换:** [简体中文](README.md) | [English](README.en.md)

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20Material%203-757575?logo=jetpackcompose&logoColor=white)
![Language](https://img.shields.io/badge/Language-Kotlin%202.0-7F52FF?logo=kotlin&logoColor=white)
![Package](https://img.shields.io/badge/Package-io.github.veibai.vml-3B5BDB)
![License](https://img.shields.io/badge/License-GPL--3.0-blue)

**Author:** Veibai · **Architecture & Code Signature:** WorkBuddy AI (Kimi)

</div>

---

> **Disclaimer:** VeiMind Launcher is an independent, open-source third-party launcher. It is not affiliated with, endorsed by, or sponsored by Anuke or the official Mindustry team. Mindustry is copyrighted by its respective authors. The app **does not bundle or ship the Mindustry game itself**; users download the official `Mindustry.jar` from `Anuken/Mindustry` GitHub Releases inside the app.

---

## Table of Contents

- [Overview](#overview)
- [Three Questions from the Player's Perspective](#three-questions-from-the-players-perspective)
- [Features](#features)
- [Architecture](#architecture)
- [Display Bridge & File-Access Engineering](#display-bridge--file-access-engineering)
- [Automatic Runtime Provisioning & Mirrors](#automatic-runtime-provisioning--mirrors)
- [Building, Versioning & Signing](#building-versioning--signing)
- [Testing Feedback & Log Collection](#testing-feedback--log-collection)
- [License Choice](#license-choice)
- [Third-Party Acknowledgements](#third-party-acknowledgements)

---

## Overview

**VeiMind Launcher** (`io.github.veibai.vml`, Chinese name `VeiMind 启动器`) is a landscape-first, immersive Material Design 3 (MD3) launcher for running Mindustry's desktop Java `.jar` builds on Android, while keeping different game versions, mods, saves and maps cleanly isolated.

It bundles the full `Youzai` font (`悠哉.ttf`, unpacked in full from `font.zip`) as the default typeface, renders the supplied `anchor.svg` through Android VectorDrawables on a pure white adaptive-icon background, and enables R8 code shrinking and `shrinkResources` for release builds.

---

## Three Questions from the Player's Perspective

Before writing code, we asked ourselves three questions from a real player's point of view:

### 1. What do I truly need?
- **Games must actually launch and be playable**, not crash or stay on a black screen. On Android there is no out-of-the-box JVM for desktop JARs, and `Mindustry.jar` ships glibc desktop `.so` libraries that cannot be loaded by Android's bionic linker.
- **Zero-friction setup.** Finding a Java runtime, setting environment variables and decompressing archives should be a one-tap operation with mirror acceleration for users behind slow GitHub connections.
- **Clean, beautiful, touch-friendly UI.** Full landscape immersion, Material 3 design, and custom non-Toast notifications.

### 2. What else will I want?
- **Isolation between versions.** Playing a v146 modpack alongside the latest v160.9 must never corrupt or overwrite the other version's saves, mods or settings.
- **Convenient mod & save management.** Toggle mods on/off without renaming files in a file manager, import/export mods, saves, maps and schematics, backup/restore entire instances, and edit player name/UUID.
- **Personalization.** Custom app logo/icon, theme colors, imported fonts, multiple languages, and choosing whether a downloaded mod goes into a specific version's `mods` folder or anywhere else on the phone.
- **Actionable diagnostics.** View, copy and export logs to share with the developer.

### 3. What pain points will I hit?
- **"The game ran, but my mods/saves weren't loaded."** Usually caused by mismatched data directories or trying to feed `content://` URIs into `java.io.File` APIs.
- **GitHub slowness & API rate limits in China** (`403` after 60 anonymous API calls/hour per IP).
- **Background download termination** when switching apps during large JAR/JRE downloads.
- **Native renderer crashes killing the launcher UI** along with the game.
- **Notification overload or ambiguity:** ambiguous Toasts for status events and missing progress visibility for downloads.

Every section below explains how VeiMind addresses these specific issues.

---

## Features

| Area | Capabilities |
| --- | --- |
| **Design & Navigation** | Locked landscape, immersive edge-to-edge drawing into cutout/camera areas; Jetpack Compose **Material 3** throughout; swipe-open left `ModalNavigationDrawer`; bundled full `Youzai` font and anchor icon. |
| **Home** | Feature overview, GitHub button (`https://github.com/Veibai217/`), one-tap runtime install guide, live permission status & grant shortcuts (notifications, install unknown apps, all-files access, battery optimization whitelist), quick launch of selected instance. |
| **Play** | Pick any installed JAR instance; per-instance RAM allocation, audio toggle, `-testMobile` touch UI mode, custom JVM and game arguments; direct runtime install entry when Java is missing. |
| **Version Browser** | Fuzzy search (`1609` matches `v160.9` via compact-digit matching plus subsequence scoring), stable/pre-release/installed filters, paged grid with previous/next/jump-to-page/page-size controls, changelog viewer, local `.jar` import. Four-tier fallback: GitHub REST API → disk cache → Atom release feed → curated official tag list. |
| **Mod Browser** | Powered by official `Anuken/MindustryMods` `mods.json`; multi-field fuzzy search, category chips (Java / Script / Content / Popular / top tags), compatibility filter against target build, pagination. Download target can be **any instance's `mods` directory** OR **any other location on the phone via SAF document picker**. Download status shown in a Dynamic Island pill. |
| **Instance & Data Manager** | Manage **mods, saves, maps and schematics** per version: batch import, raw single-file or multi-file ZIP export, multi-select deletion; mod enable/disable writes `mod-<name>-enabled` into `settings.bin` (matching Mindustry's exact source logic); rename/delete instance, replace JAR; edit nickname and UUID; data directory policy (**isolated / global shared / custom path**); full ZIP backup & restore with Zip-Slip protection. |
| **Environment** | Auto-install OpenJDK **17 / 21 / 25** (Android bionic builds); inspect bundled SDL/GL bridge libraries, supported ABIs and free storage; mirror mode (auto / direct / gh-proxy / custom prefix) plus live RTT probe. |
| **Logs & Diagnostics** | Launcher live log plus per-instance `last_log.txt`, `vm_stdout.log` and `crashes/` reports; line filtering, copy-all and export to `.txt`. |
| **Settings** | Custom app icon (imported logo in-app + pin desktop shortcut, plus 5 preset `activity-alias` colors that genuinely switch the system launcher icon); seed color + HEX input + dark/light/system + Material You dynamic color; import `.ttf`/`.otf` font or reset to bundled Youzai + font scale; Simplified Chinese / Traditional Chinese / English / System language; default RAM & Java version & mirror prefix; automatic GitHub Releases update check and in-app APK download/install. |
| **Two Notification Systems** | **Non-download notifications (strictly NO Toast):** cards slide out from the **top-right corner**; tapping expands full content (countdown pauses while expanded for readability); a bottom progress bar fills over **2 seconds**, after which the card retracts. **Download notifications:** a dark **Dynamic Island** capsule at top-center with progress ring, percentage, transfer speed and `+N` multi-task badge, expanding into a task list with cancel and retry controls, backed by a foreground service so Android doesn't kill downloads. |

---

## Architecture

```mermaid
flowchart TB
    subgraph MAIN["Launcher Main Process (ART)"]
        UI["Compose Material 3 Screens"]
        VM["LauncherViewModel + Repositories<br/>Instances / Versions / Mods"]
        DM["DownloadManager + Foreground Service<br/>Mirror fallback · Range resume · Island StateFlow"]
        NM["UiNotifier + Top-Right Card Host<br/>Non-download notices, 2s progress bar"]
    end

    subgraph GAMEPROC["Isolated :game Process (native crashes never kill UI)"]
        subgraph ART_SIDE["ART Side (Android window & input)"]
            GA["GameActivity + GameSurfaceView<br/>SurfaceView / touch gestures / keyboard / IME"]
            RUNNER["libvmlrunner.so (pure native)<br/>ANativeWindow* access · stdout/stderr log capture"]
        end
        SHM["POSIX mmap shared page + AF_UNIX socketpair<br/>Zero jobject / JNIEnv shared across VMs"]
        subgraph VM_SIDE["HotSpot OpenJDK Side (bionic JVM)"]
            BOOT["GameBootstrap + veimind-bridge.jar<br/>Preloads bionic .so + SharedLibraryLoader.setLoaded"]
            SDL["libsdl-arc.so<br/>Custom pure-C 'vml' video driver (EGL/GLES3) + JNI"]
            ARC["Official bionic libarc.so / libarc-freetype.so<br/>stb_image / Buffers / SoLoud OpenSL ES / FreeType"]
            GAME["Unmodified Mindustry.jar<br/>DesktopLauncher.main (.class Java mods)"]
        end
    end

    GH["GitHub Releases / MindustryMods<br/>Direct · https://v4.gh-proxy.org/ · jsDelivr"]

    UI --> VM --> DM
    VM --> RUNNER
    GA --> RUNNER
    RUNNER <-->|"native pointers & byte streams only"| SHM
    SHM <--> SDL
    BOOT --> SDL
    BOOT --> ARC
    BOOT --> GAME
    GAME --> SDL
    SDL -->|"eglSwapBuffers"| GA
    DM -.-> GH
```

- **Language & UI:** Kotlin 2.0.21, Jetpack Compose BOM `2024.12.01`, Material 3.
- **Embedded JVM:** OpenJDK 17/21/25 built for Android bionic, loaded in-process inside the isolated `:game` process with bionic Scudo heap pointer tagging disabled in the manifest (`android:allowNativeHeapPointerTagging="false"`, `android:memtagMode="off"` for HotSpot/JNI pointer compatibility) via OpenJDK's official launcher interface `JLI_Launch` from `libjli.so` (which spawns a fresh 2MB-stack thread for `JNI_CreateJavaVM`). Before launch it clears ART signal handlers, never preloads `libjsig.so`, and preloads core runtime libs with `RTLD_LAZY | RTLD_GLOBAL`. No root, no external process `exec` (which Android 10+ SELinux blocks inside app data dirs).
- **Native bridge:** Cross-compiled with Android NDK 27 + CMake for `arm64-v8a`, `armeabi-v7a`, and `x86_64`. Sources and reproducible build scripts are included under [`bridge-native/`](bridge-native/README.md).

---

## Display Bridge & File-Access Engineering

Reading Mindustry v8 (`v160.9`, `archash=2f367c89...`) revealed a critical fact: the desktop backend has migrated from LWJGL3 to **Arc's SDL2 backend** (`arc.backend.sdl.SdlApplication`), and the published `Mindustry.jar` bundles **glibc Linux/Windows/macOS** native libraries, which bionic cannot load directly.

### 1. Two-JavaVM Safe Display Bridge
ART and the embedded HotSpot JVM are two separate `JavaVM`s in one process. SDL's stock Android backend calls `org.libsdl.app.SDLActivity` Java methods via JNI, which crashes when invoked through HotSpot's JNI environment. We therefore wrote a **pure-C SDL2 video driver named `vml`** (registered first in `bootstrap[]`):

- The ART side acquires `ANativeWindow*` from the Android `Surface` and publishes its pointer into shared `mmap` memory.
- The HotSpot side creates an EGL window surface and renders GLES3 directly into Android's `SurfaceView`.
- Touch, mouse buttons/wheel, hardware keys and soft-IME text travel as binary messages over an `AF_UNIX` socketpair into SDL's thread-safe `SDL_PushEvent`. Surface destroy/resize safely recreates EGL surfaces while reusing the context.
- Only **15 `*EXT` framebuffer aliases** needed mapping for GLES3 out of 232 GL calls in `SDLGL`. Combined with patched `SdlApplication`/`SdlGraphics` classes placed first on the JVM classpath, Arc's `Shader` preprocessor emits valid GLSL ES `#version 300 es` code.
- All socket writes use `MSG_NOSIGNAL` to prevent `SIGPIPE` from terminating the game process if a peer socket closes.

### 2. Native Library Preloading
`GameBootstrap` runs before `DesktopLauncher.main`. It `System.load`s our bionic `libsdl-arc.so` plus official Arc bionic `libarc.so` and `libarc-freetype.so`, then calls Arc's public `SharedLibraryLoader.setLoaded(...)` for `"sdl-arc"`, `"arc"` and `"arc-freetype"`. Arc therefore never extracts desktop glibc `.so` files from `Mindustry.jar`. Everything is loaded by HotSpot's system `AppClassLoader` so JNI symbols bind to the exact classloader that owns the native handles.

### 3. Eliminating File-Access Barriers ("Mods Not Found" Prevention)
- Launches pass `-Dmindustry.data.dir=<instance data dir>` and `MINDUSTRY_DATA_DIR`. Before JVM startup, native code also sets `XDG_DATA_HOME`, `user.home`, `java.io.tmpdir`, `user.dir` and `chdir()` into the instance folder.
  - Why `XDG_DATA_HOME` matters: in `DesktopLauncher.main`, `loadFileLogger` runs **before** `ClientLauncher.setup()` applies `mindustry.data.dir`. Pre-setting `XDG_DATA_HOME` redirects even that very first `last_log.txt` write into the instance directory.
- Runtime paths are always **real writable POSIX paths** (default: `filesDir/instances/<id>/data`, requiring zero storage permissions). `content://` URIs are never handed to the JVM; external imports/exports stream bytes through SAF on the app side.
- Data directory writability is probed before launch. If a custom external directory is unwritable, VeiMind falls back to the isolated directory and posts a top-right notification instead of failing silently.
- **Java `.class` Mod Support:** HotSpot executes `.class` files rather than Android's `classes.dex`. Our patched `SdlApplication` reports `isDesktop()=false, isMobile()=true, isAndroid()=false`, which sets Mindustry's `Vars.android=false`. `Mods` then looks for `.class` files and loads them via `URLClassLoader`. The mod downloader also prefers **non-`dexed` `.jar` assets** (official Android prefers `dexed*.jar`, which HotSpot cannot execute). We verified this empirically by compiling a probe `.class` mod and running unmodified `Mindustry.jar` to full menu load.
- **Mod Enable/Disable:** `LoadedMod.shouldBeEnabled()` reads `"mod-" + name + "-enabled"` in `settings.bin`. VeiMind implements the exact Arc `Settings` binary format (including zlib header detection, atomic file replacement and backups). Verified on real Mindustry 160.9: setting the flag to `false` prevents the mod from loading on next launch.

---

## Automatic Runtime Provisioning & Mirrors

### One-Tap OpenJDK Install
- Supports **OpenJDK 17, 21 and 25** Android bionic packages from `MojoLauncher/android-openjdk-build-17-25` (`universal.tar.xz` + `bin-<arch>.tar.xz`).
- Extracts **only the device-matching ABI slice** (saves ~30% decompression I/O and disk space).
- Uses pure-Java `org.tukaani:xz` + a custom safe TAR extractor (PAX `x`, GNU longname `L`, checksum verification, Zip/Tar-Slip containment, total byte quota) — never executes external `tar` or `xz` binaries.
- Unpacks into a staging directory, verifies `lib/server/libjvm.so` and `lib/modules`, then atomically swaps directories with rollback on failure. Local `.zip` / `.tar.xz` / `.tar.gz` runtime import is also supported.

### China Network Detection & GitHub Mirrors
- **Auto mode (default):** probes GitHub RTT, gh-proxy RTT and domestic RTT in parallel. Fast GitHub (<1.2s) prefers direct downloads with mirror fallback; slow/unreachable GitHub with working domestic network switches priority to mirrors.
- **Mirror rule** (exact user specification — simply append the full target URL):
  ```
  https://v4.gh-proxy.org/ + original_url
  e.g. https://v4.gh-proxy.org/https://github.com/Anuken/Mindustry/releases/download/v160.9/Mindustry.jar
  ```
  Raw GitHub file requests also get jsDelivr CDN fallbacks. Users can force `gh-proxy` or configure a custom mirror prefix in Settings.

---

## Building, Versioning & Signing

### Automated Version Names (`app/build.gradle`, timezone `Asia/Shanghai`)

| Build Type | versionName format | Example | versionCode |
| --- | --- | --- | --- |
| Release | `Official-YYYYmmdd` | `Official-20261231` | `YYYYmmdd` (`20261231`) |
| Debug (pre-release) | `Beta-YYYYmmdd` | `Beta-20261231` | `YYYYmmdd` |

Pass `-PbuildDate=20261231` to pin a reproducible build date.

### Requirements
- JDK **17**
- Android SDK Platform **35**, Build-Tools **35.0.0**
- NDK **27.0.12077973** & CMake **3.22.1** (only needed when rebuilding native `.so` files)
- Gradle Wrapper **8.11.1** (included)

### Signing (Secret-Safe)
- Place your `Veibai.jks` (PKCS12) at `keystore-local/Veibai.jks` (gitignored) and create `keystore.properties` in the root (see `keystore.properties.example`):

  ```properties
  storeFile=keystore-local/Veibai.jks
  storePassword=your_store_password
  keyAlias=your_alias
  keyPassword=your_key_password
  ```
- Both `key=value` and `key "value"` (keystone.prop style) formats are accepted. If `keystore.properties` is missing, release builds fall back to debug signing with a printed notice so forks can build out of the box.

### Build Commands
```bash
./gradlew :app:testDebugUnitTest   # JVM unit tests (fuzzy, pagination, settings.bin, tar/XZ, keycodes)
./gradlew :app:assembleRelease     # Official-YYYYmmdd signed release with R8 + shrinkResources
./gradlew :app:assembleDebug       # Beta-YYYYmmdd debug build
```

Outputs:
- `app/build/outputs/apk/release/app-release.apk`
- `app/build/outputs/apk/debug/app-debug.apk`

### GitHub Actions & Auto-Update Releases
A CI workflow is provided in `.github/workflows/build.yml`. Add these GitHub Actions Secrets to enable cloud signing and automatic APK uploads on tags matching `Official-*` or `Beta-*`:

- `SIGNING_KEYSTORE_BASE64` (`base64 Veibai.jks` output)
- `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`

The in-app updater checks GitHub Releases in the configurable repository (default `Veibai217/VeiMind-Launcher`, editable in Settings), compares `Official-YYYYMMDD`/`Beta-YYYYMMDD` date codes (or semver tags), downloads the non-debug `.apk` asset and installs it through `FileProvider` (guiding the user to grant unknown-sources permission first if needed).

---

## Testing Feedback & Log Collection

1. **Inside the app:** Open **Logs** (`日志诊断`):
   - Select `vm_stdout.log` (JVM stdout/stderr — contains Java stack traces, native load messages, `GameBootstrap` and EGL logs), `last_log.txt` (Mindustry's own log), or `crashes/veimind-last-crash.txt` (auto-generated crash report).
   - Tap **Copy all** to paste into chat, or **Export log file** to send the `.txt` file.
2. **In-game floating bubble & live log card:**
   - Once Mindustry enters its main program, the boot card automatically folds into a tiny translucent **Menu** bubble (green dot = running, pulsing blue = starting, red = error) with no full-screen scrim — touches outside the bubble go straight to the game.
   - **Tap** the bubble to expand the live log card (ANSI color codes stripped; **Follow** auto-scroll toggle and one-tap copy). Drag the **card header** to move it anywhere; tapping outside never dismisses it.
   - **Drag to hide:** drag the card header into the lower part of the screen (the header highlights and a "Release to collapse" pill appears) and release — or fling downward, tap **Collapse / Resume game**, or press **Back** — to fold it back into the bubble. The bubble itself is draggable too and snaps to the nearest left/right safe edge (position remembered).
   - Bottom actions cover **Keyboard**, **Quit game** (graceful), and **Force stop**; on boot failure or abnormal exit the card reopens automatically with a **Copy diagnostics** button.
   - **Heap safety guard (anti-LMK)**: Mindustry's `[RAM] Available: x GB` line prints `Runtime.maxMemory()` (`-Xmx`), **not free phone RAM**. Setting 3G–4G heap on a phone plus native texture/driver memory easily triggers Android's low-memory killer (SIGKILL with no Java stack trace). `HeapSafety` caps excessive `-Xmx` according to device total/free RAM (typically ≤ 2G on 6–8G phones, 3G on 10G+ devices) and explicitly caps `-XX:MaxDirectMemorySize` (128–256MB). **1G–1.5G** per instance is recommended.
   - **Crash black box & exit cause analysis**: `VmlExitDiagnostics` inside the JVM intercepts `System.exit` caller stacks, wraps thread uncaught-exception handlers and registers a shutdown hook — writing synced files directly to disk AND pushing over the socketpair IPC (independent of the stdout pipe pump). The launcher cross-checks Android `ApplicationExitInfo` (LMK/OOM kills, native signals with tombstone traces, ANR, exit code 0) and includes Mindustry's own `.local/share/Mindustry/crash_*.txt` reports. **Clean exits (code 0) no longer trigger false "abnormal exit" error cards**, and real exits show a Chinese root-cause summary and stack trace on the first screen.
   - **Software-canvas safe HUD overlay**: `GameActivity` keeps window hardware acceleration disabled to prevent Android's `RenderThread` from conflicting with embedded HotSpot's EGL context on MIUI (`libMiGL`). The game renders in a native `SurfaceView` layer, while Compose HUD overlays are drawn on a software `Canvas`. Because `Canvas.drawRenderNode()` throws on software canvases, `OverlayRenderPolicy` disables all scroll overscroll effects (`LocalOverscrollConfiguration = null`, preventing `DrawGlowOverscrollModifier` crashes), forces zero shadow elevation on surfaces and buttons, avoids selection magnifiers and separate `Dialog` windows, and uses inline confirmation UI. An ART-side uncaught-exception recorder also writes `crashes/vml-art-crash.txt` so any UI thread crash surfaces immediately with its full stack trace.
3. When reporting an issue, include:
   - Mindustry version (e.g. `v160.9`) and OpenJDK runtime version (17/21/25)
   - Device model, Android version and CPU ABI
   - Exact stage of failure (env download, boot screen, black screen, launcher return, missing mods, touch offset) and how long you waited.

---

## License Choice

This repository includes **GNU General Public License v3.0 (`GPL-3.0`)**, which we **strongly recommend** choosing:

| License | Assessment | Recommendation |
| --- | --- | --- |
| **GPL-3.0 (Recommended)** | Mindustry itself is GPL-3.0. Deep runtime bridging, use of Arc classes and shared runtime formats make GPL-3.0 the cleanest, conflict-free choice. Matches sister projects (PojavLauncher, ZalithLauncher, Xenon-Mobile) and open-sourcing full source on GitHub. | ★★★★★ |
| Apache-2.0 | Permissive for original UI code, but distributing executables tied into GPL-3.0 runtime ecosystems creates blurred licensing boundaries. | ★★☆☆☆ |
| MIT | Minimal restrictions, but confusing for downstream GPL-3.0 combinations. | ★☆☆☆☆ |

To switch licenses before your first public release, replace `LICENSE` and update the badge URL in both `README.md` and `README.en.md`.

---

## Third-Party Acknowledgements

See [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) for full notices: Mindustry (GPL-3.0), Arc (Apache-2.0), SDL2 (Zlib), SoLoud (Zlib), FreeType (FTL/GPLv2), OpenJDK (GPL-2.0 w/ Classpath Exception — downloaded separately as a runtime, not bundled), xz-java (0BSD/Public Domain), Jetpack Compose & AndroidX (Apache-2.0), Kotlin (Apache-2.0).

---

## Credits

- Project Owner & Author: **Veibai** ([@Veibai217](https://github.com/Veibai217/))
- Initial Engineering, Native Bridge & Documentation Signature: **WorkBuddy AI (Kimi)**

When filing issues, attaching a log exported from the **Logs** page helps us fix bugs much faster!
