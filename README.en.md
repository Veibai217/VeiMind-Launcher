<div align="center">

# VeiMind Launcher

**A Mindustry Jar Launcher for Android**

**Language / 语言:** [简体中文](README.md) | [English](README.en.md)

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20Material%203-757575?logo=jetpackcompose&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--3.0-blue)

**Author:** Veibai · **Co-collaborator:** Kimi Ai

</div>

---

> **Disclaimer**: VeiMind Launcher is an independently developed third-party open-source launcher and is not affiliated with or endorsed by Anuke or the official Mindustry team. Mindustry copyright belongs to its original authors. This application **does not bundle or distribute the Mindustry game itself**. The game `.jar` is downloaded by the user from the official [Anuken/Mindustry Releases](https://github.com/Anuken/Mindustry/releases) through the in-app version page, and the Java runtime is downloaded on demand from public OpenJDK Android build repositories.

---

## Installation and Quick Start

### System Requirements
- Android **8.0 (API 26) or later**; 64-bit `arm64-v8a` devices are recommended.
- It is recommended to reserve **1 GB or more** of available storage space (for storing the Java runtime and game instance data).
- Internet access is required when installing the runtime and downloading the game for the first time.

### Three Quick Start Steps
1. **Install the runtime**: Open the "Runtime Environment" page, install OpenJDK **21** (17 or 25 are also optional), and wait for the automatic download and extraction to complete.
2. **Download a game version**: Open the "Version Download" page and download the required official version (for example, `v160.9` or `v146`), or import a local `.jar`.
3. **Launch the game**: Go to the "Launch" page, select an instance (it is recommended to set the instance memory to **1G ~ 1.5G**; setting 3G/4G heap memory on mobile devices is not recommended to avoid being killed by the system due to low memory), and click "Launch". If you need a touchscreen UI layout, enable the instance's touch layout option.

> **Permission Notes**: Game data is stored in the app's private directory by default and **does not rely on the "All files access" permission**. Permissions are requested as needed when importing/exporting or backing up from public directories on the phone, installing an update APK, or showing system notifications. The app provides corresponding entry points and guidance.

---

## Building from Source

### Environment Requirements
| Dependency | Version Requirement |
| --- | --- |
| JDK | **17** (for Gradle/AGP builds; the embedded runtime JRE is downloaded separately by the app) |
| Android SDK | Platform **35**, Build-Tools **35.0.0** |
| NDK / CMake | NDK **27.0.12077973**, CMake **3.22.1** (only needed when rebuilding `.so` after modifying native code) |
| Gradle | Wrapper **8.11.1** (the repository includes `./gradlew`) |

### 1. Clone the Repository
```bash
git clone https://github.com/Veibai217/VeiMind-Launcher.git
cd VeiMind-Launcher
```

### 2. Configure Release Signing (Optional)
The repository **does not contain any private keys or passwords**. To build a Release package signed with your own certificate, create `keystore.properties` in the project root directory (see [`keystore.properties.example`](keystore.properties.example) for the template, PKCS12 format):

```properties
storeFile=keystore-local/your-release.jks
storePassword=your-store-password
keyAlias=your-alias
keyPassword=your-key-password
```

`keystore.properties`, `*.jks`, `keystore-local/`, and `local.properties` are all ignored in `.gitignore`. The parser supports both standard Java `key=value` format and `key "value"` space-separated format. When `keystore.properties` is not provided, Release builds automatically fall back to debug signing, making it easy for anyone to build directly after cloning.

### 3. Run Tests and Package
```bash
# Run JVM unit tests
./gradlew :app:testReleaseUnitTest

# Build the release version
./gradlew :app:assembleRelease

# Build the Debug test version
./gradlew :app:assembleDebug
```
Output paths: `app/build/outputs/apk/release/app-release.apk` and `app/build/outputs/apk/debug/app-debug.apk`.

### 4. Rebuilding After Modifying the Native Bridge or Bridge Java Code
The repository already includes prebuilt bridge `.so` files (`app/src/main/jniLibs/`) and `veimind-bridge.jar` (`app/src/main/assets/bridge/`). Regular application-layer modifications can be built directly with Gradle commands. If you modify source code under `bridge-native/`:

```bash
# 1) Recompile the native libraries libsdl-arc.so and libvmlrunner.so
#    (automatically fetches SDL 2.32.8 source and compiles for multiple ABIs)
export ANDROID_HOME=/path/to/Android/Sdk
./bridge-native/build_native.sh arm64-v8a armeabi-v7a x86_64

# 2) Recompile veimind-bridge.jar
#    (pass a Mindustry.jar and a JDK 17 path for javac compilation)
./bridge-native/build_bridge_jar.sh /path/to/Mindustry.jar /path/to/jdk17
```

### 5. Version Numbering Rules (Gradle Automation)
Version numbers are automatically generated in `app/build.gradle` based on the build date in the `Asia/Shanghai` timezone:

| Build Type | versionName | Example | versionCode |
| --- | --- | --- | --- |
| Release | `Official-YYYYmmdd` | `Official-20270101` | `YYYYmmdd` (e.g. `20270101`) |
| Debug | `Beta-YYYYmmdd` | `Beta-20270101` | `YYYYmmdd` |

You can specify the date via `-PbuildDate=20270101` to achieve reproducible builds.

---

## Issue Feedback and Log Diagnosis

If you encounter launch failures, crashes, black screens, mods not loading, or touch anomalies, you are welcome to submit feedback on [GitHub Issues](https://github.com/Veibai217/VeiMind-Launcher/issues), and attach diagnostic materials copied or exported from the in-app "Log Diagnosis" page:

1. **Key Log Files**
   - `vm_stdout.log`: Standard output and error streams of the embedded JVM, including `GameBootstrap`, SDL/EGL, native library loading, and Java exception information.
   - `last_log.txt`: Mindustry's own game log (located in the instance data directory or `.local/share/Mindustry/`).
   - `crashes/` and related diagnostic files:
     - `vml-exit-analysis.txt`: Automatic exit root cause analysis (distinguishes LMK low-memory kills, native signal crashes and Tombstones, Java exceptions, or normal exits).
     - `crash_*.txt`: Full Java exception reports written by Mindustry's own `CrashHandler` (may also be located under `.local/share/Mindustry/`).
     - `vml-jvm-exit.txt` / `vml-art-crash.txt` / `hs_err_pid*.log`: JVM exit interception stack traces, UI-layer exception stack traces, or HotSpot native crash logs.
2. **Basic Environment Information**
   - Game instance version (such as `v146`, `v160.9`) and selected OpenJDK version (17/21/25).
   - Device model, Android system version, CPU architecture (such as `arm64-v8a`), and instance memory setting.
   - Stage at which the problem occurs (environment download / JVM startup / resource loading / after entering the main menu) and reproduction steps.

---

## License and Third-Party Components

This project is open source under the **GNU General Public License v3.0 (GPL-3.0)**. The full license text is available in [`LICENSE`](LICENSE) in the root directory. Because the project deeply bridges and runs the Mindustry desktop version, which is also licensed under GPL-3.0, using GPL-3.0 maintains compatibility and consistency with the upstream license system.

Major third-party open-source components (see [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) and [`bridge-native/README.md`](bridge-native/README.md) for full declarations):

- **Mindustry** (GPL-3.0) — Anuken and community contributors (not distributed with the APK; downloaded by users from the official Releases)
- **Arc** (Apache-2.0) — Anuken (`arc.backend.sdl` patch classes and official bionic `libarc.so` / `libarc-freetype.so`)
- **SDL2** (Zlib License) — Sam Lantinga and SDL contributors (statically linked into `libsdl-arc.so`)
- **SoLoud** (Zlib License) — Jari Komppa et al. (audio is provided embedded in Arc `libarc.so`)
- **FreeType** (FTL / GPLv2 dual-licensed) — FreeType team (`libarc-freetype.so`)
- **OpenJDK** (GPL-2.0 with Classpath Exception) — OpenJDK community (runtime downloaded on demand and not packaged into the APK)
- **xz-java (`org.tukaani:xz`)** (0BSD / Public Domain) — Lasse Collin et al.
- **Jetpack Compose / AndroidX / Kotlin** (Apache-2.0) — Google / JetBrains

---

## Core Implementation Principles

### 1. Dual-VM Isolation and Graphics Bridging
- **JVM Startup Method**: In the isolated `:game` process, ART and embedded HotSpot are two independent `JavaVM`s. The launcher starts the embedded JVM through the **`JLI_Launch`** interface of OpenJDK's official launcher library `libjli.so` (called on an 8 MB native stack thread, with Java stack parameter `-Xss2m`); it preserves the ART `libsigchain` signal chain (only restoring `SIGQUIT` to default to avoid being intercepted by ART's routing, and ignoring `SIGPIPE`), does not preload `libjsig.so`, and preloads core runtime libraries with `RTLD_LAZY | RTLD_GLOBAL`. No root is required, and no external binary programs are executed.
- **Pure C Video Driver `vml`**: SDL's default Android backend depends on the `SDLActivity` Java class and cannot work under the embedded HotSpot `JNIEnv`. The project implements a pure C SDL2 video driver `"vml"` statically linked into `libsdl-arc.so` (registered first in the driver table): the ART side converts the Android `Surface` into an `ANativeWindow*` native pointer and writes it into a shared memory page; the HotSpot side establishes an EGL context and draws directly to the `SurfaceView` with GLES3, **without passing any `jobject` / `JNIEnv` across virtual machines**.
- **Input and Lifecycle Channel**: Touch, mouse wheel, physical keys, and IME text are sent through an `AF_UNIX socketpair` binary protocol into the SDL thread-safe queue `SDL_PushEvent`; socket writes uniformly use `MSG_NOSIGNAL`; the clipboard is passed via shared-memory seqlock; when the app goes to the background, an SDL focus-loss event is sent, and when it returns to the foreground, the EGLSurface is rebuilt.
- **Bypassing Desktop Native Library Extraction**: Before calling `DesktopLauncher.main`, `GameBootstrap` preloads the bionic versions of `libsdl-arc.so`, `libarc.so`, and `libarc-freetype.so` via absolute-path `System.load()` (the latter two are taken from the official bionic prebuilt libraries of the corresponding Arc commit), and calls `SharedLibraryLoader.setLoaded(...)` to mark them as loaded, so Arc no longer extracts glibc `.so` files from the JAR. Among 232 GL calls, 15 `*EXT` aliases are mapped to GLES3 core functions; together with classpath-preceding `SdlApplication`/`SdlGraphics`, this makes Arc's shader preprocessor output valid **GLSL ES `#version 300 es`** code.
- **HotSpot Memory Compatibility**: `AndroidManifest.xml` disables Scudo heap pointer top-byte tagging (`android:allowNativeHeapPointerTagging="false"` and `android:memtagMode="off"`), avoiding HotSpot and JNI native pointer arithmetic being judged by the bionic allocator as pointer tag truncation and causing an abort.

### 2. Data Isolation and Mod Mechanism
- **Directory Redirection**: It simultaneously sets `-Dmindustry.data.dir`, the environment variable `MINDUSTRY_DATA_DIR`, `XDG_DATA_HOME`, as well as `user.home`, `user.dir`, and `java.io.tmpdir`, and calls `chdir()` to the instance directory before the JVM starts. Because the first line of `DesktopLauncher.main` initializes the file log before `ClientLauncher.setup()` applies `mindustry.data.dir`, presetting `XDG_DATA_HOME` isolates even the earliest `last_log.txt` into the instance directory.
- **Real POSIX Paths**: Runtime data directories all use real file paths writable by the app (default `filesDir/instances/<id>/data`). SAF `content://` URIs are never passed to JVM `java.io.File`; external location import/export and backup are uniformly performed in the launcher Java layer through SAF byte streams. If the custom directory write probe is not writable, it automatically falls back to the isolated directory and shows a prompt via the card in the upper-right corner.
- **Desktop `.class` Java Mod Loading**: The bridge `SdlApplication` returns `isDesktop()=false, isMobile()=true, isAndroid()=false`, making Mindustry's `Vars.android=false`, so `Mods` looks for `.class` files according to desktop rules and loads them through HotSpot `URLClassLoader` (instead of requiring `classes.dex`); mod downloads also prefer standard non-`dexed` `.jar` files.
- **Mod Enable/Disable**: The game determines whether a mod is enabled via `Core.settings.getBool("mod-" + name + "-enabled", true)`. The launcher implements a `settings.bin` reader/writer consistent with Arc `Settings` binary format (supporting zlib compression header detection, atomic replacement, and `.bak` backup), allowing mods to be toggled directly without launching the game.

### 3. Cross-Version Arc Compatibility
The `arc.backend.sdl.*` patch classes in `veimind-bridge.jar` are placed before the instance `Mindustry.jar` to ensure video driver consistency, while compatibility handling is implemented for differences between Arc versions from v135 to v160.9:
- `arc.util.NativeUtils` (not included in older Arc versions) is changed to reflective on-demand invocation.
- `SdlGraphics` supplements old `arc.Graphics` abstract methods (`setWindowedMode` / `setBorderless` / `setResizable` / `supportsDisplayModeChange`), and method signatures do not reference `Monitor`/`DisplayMode` types that only exist in newer versions.
- `SeqCompat` caches reflective calls to `Seq.add` to be compatible with both `void` and fluent return signatures; IME composition state is stored in an internal `WeakHashMap` of `SdlInput` rather than relying on the old `TextField.imeData` field, which does not exist in older versions.
- `libsdl-arc.so` provides JNI forwarding symbols from old `Soloud.wavLoad`/`streamLoad` to new `wavLoadBytes`/`streamLoadFile`, and provides safe empty returns for desktop file dialogs.

### 4. Memory Safety and Crash Black Box
- **Anti-LMK Memory Guardrail**: The `[RAM] Available: x GB` printed in the Mindustry log is `Runtime.maxMemory()` (the JVM maximum heap limit), not the phone's remaining memory. `HeapSafety` automatically lowers an excessively high `-Xmx` according to the device's total memory and current remaining memory, and explicitly limits `-XX:MaxDirectMemorySize` (128–256 MB), reducing the risk of the JVM heap plus native texture video memory triggering the system low-memory killer (LMK) to directly SIGKILL the process.
- **Software Canvas Safe Overlay**: The `GameActivity` window disables hardware acceleration to avoid conflicts between the Android RenderThread and the embedded GLES context on some models (such as MIUI `libMiGL`); game rendering is drawn on the native `SurfaceView` layer. The overlay follows `OverlayRenderPolicy` to disable scroll overscroll glow, shadows, and magnifier layers, avoiding UI thread crashes caused by the software canvas not supporting `Canvas.drawRenderNode`.
- **Dual-Side Crash Recording**: Inside the JVM, `VmlExitDiagnostics` intercepts `System.exit` call stacks and uncaught exceptions and registers a shutdown hook. Diagnostic information is **written directly and synchronously to disk and transmitted via Socket IPC** (not relying on the stdout pipe, which is lost when the process exits); the launcher combines Android `ApplicationExitInfo` to distinguish low-memory kills, native signal crashes (including Tombstones), Java exceptions, and normal exit code 0, and also collects `crash_*.txt` generated by Mindustry itself; normal exits do not show false-positive red cards.