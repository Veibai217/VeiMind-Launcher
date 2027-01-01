<div align="center">

# VeiMind Launcher

**面向 Android 的 Mindustry Jar 启动器**

**语言 / Language:** [简体中文](README.md) | [English](README.en.md)

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20Material%203-757575?logo=jetpackcompose&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--3.0-blue)

**作者:** Veibai · **共同协作:** Kimi Ai

</div>

---

> **免责声明**：VeiMind Launcher 是独立开发的第三方开源启动器，与 Anuke 及 Mindustry 官方团队无隶属或背书关系。Mindustry 版权归其原作者所有。本应用**不内置、不分发 Mindustry 游戏本体**，游戏 `.jar` 由用户通过应用内版本页从官方 [Anuken/Mindustry Releases](https://github.com/Anuken/Mindustry/releases) 自行下载，Java 运行时从公开的 OpenJDK Android 构建仓库按需下载。

---

## 安装与快速开始

### 系统要求
- Android **8.0（API 26）及以上**，推荐 64 位 `arm64-v8a` 设备。
- 建议预留 **1 GB 以上**可用存储空间（用于存放 Java 运行时与游戏实例数据）。
- 首次安装运行环境与下载游戏时需要联网。

### 快速上手三步
1. **安装运行时**：打开「运行环境」页，安装 OpenJDK **21**（也可选 17 或 25），等待自动下载与解压完成。
2. **下载游戏版本**：打开「版本下载」页，下载需要的官方版本（例如 `v160.9` 或 `v146` 等），或导入本地 `.jar`。
3. **启动游戏**：进入「启动」页选择实例（建议实例内存选 **1G ~ 1.5G**；手机端不建议设置 3G/4G 堆内存以免触发系统低内存强杀），点击「启动」。如需触屏 UI 布局可勾选实例的触屏布局选项。

> **权限说明**：游戏数据默认存放在应用私有目录，**不依赖“所有文件访问”权限**。从手机公共目录导入导出或备份、安装更新 APK、显示系统通知时按需授权即可，应用内会提供对应入口引导。

---

## 从源码构建

### 环境要求
| 依赖 | 版本要求 |
| --- | --- |
| JDK | **17**（用于 Gradle/AGP 构建；内嵌运行的 JRE 由应用单独下载） |
| Android SDK | Platform **35**、Build-Tools **35.0.0** |
| NDK / CMake | NDK **27.0.12077973**、CMake **3.22.1**（仅修改原生代码后重编 `.so` 时需要） |
| Gradle | Wrapper **8.11.1**（仓库已内置 `./gradlew`） |

### 1. 克隆仓库
```bash
git clone https://github.com/Veibai217/VeiMind-Launcher.git
cd VeiMind-Launcher
```

### 2. 配置正式版签名（可选）
仓库**不包含任何私钥与密码**。如需构建自有证书签名的 Release 包，请在项目根目录创建 `keystore.properties`（模板见 [`keystore.properties.example`](keystore.properties.example)，PKCS12 格式）：

```properties
storeFile=keystore-local/your-release.jks
storePassword=你的库密码
keyAlias=你的别名
keyPassword=你的密钥密码
```

`keystore.properties`、`*.jks`、`keystore-local/` 与 `local.properties` 均已在 `.gitignore` 中忽略。解析器同时兼容标准 Java `key=value` 与 `key "value"` 空格格式。未提供 `keystore.properties` 时，Release 构建自动回退为 debug 签名，方便任何人克隆后直接构建。

### 3. 运行测试与打包
```bash
# 运行 JVM 单元测试
./gradlew :app:testReleaseUnitTest

# 构建正式版
./gradlew :app:assembleRelease

# 构建 Debug 测试版
./gradlew :app:assembleDebug
```
产物路径：`app/build/outputs/apk/release/app-release.apk` 与 `app/build/outputs/apk/debug/app-debug.apk`。

### 4. 修改原生桥接或桥接 Java 代码后的重编
仓库已预置编译好的桥接 `.so`（`app/src/main/jniLibs/`）与 `veimind-bridge.jar`（`app/src/main/assets/bridge/`），常规应用层修改可直接运行 Gradle 命令。若修改了 `bridge-native/` 下的源码：

```bash
# 1) 重新编译原生库 libsdl-arc.so 与 libvmlrunner.so（自动拉取 SDL 2.32.8 源码并编译多 ABI）
export ANDROID_HOME=/path/to/Android/Sdk
./bridge-native/build_native.sh arm64-v8a armeabi-v7a x86_64

# 2) 重新编译 veimind-bridge.jar（传入一份 Mindustry.jar 与 JDK 17 路径供 javac 编译）
./bridge-native/build_bridge_jar.sh /path/to/Mindustry.jar /path/to/jdk17
```

### 5. 版本号规则（Gradle 自动化）
版本号按 `Asia/Shanghai` 时区的构建日期在 `app/build.gradle` 自动生成：

| 构建类型 | versionName | 示例 | versionCode |
| --- | --- | --- | --- |
| Release | `Official-YYYYmmdd` | `Official-20270101` | `YYYYmmdd`（如 `20270101`） |
| Debug | `Beta-YYYYmmdd` | `Beta-20270101` | `YYYYmmdd` |

可通过 `-PbuildDate=20270101` 指定日期以实现可复现构建。

---

## 问题反馈与日志诊断

遇到启动失败、闪退、黑屏、模组未加载或触控异常时，欢迎在 [GitHub Issues](https://github.com/Veibai217/VeiMind-Launcher/issues) 提交反馈，并附上从应用内「日志诊断」页复制或导出的诊断材料：

1. **关键日志文件**
   - `vm_stdout.log`：内嵌 JVM 的标准输出与错误流，包含 `GameBootstrap`、SDL/EGL、原生库加载和 Java 异常信息。
   - `last_log.txt`：Mindustry 自身的游戏日志（位于实例数据目录或 `.local/share/Mindustry/`）。
   - `crashes/` 及相关诊断文件：
     - `vml-exit-analysis.txt`：自动退出根因分析（区分 LMK 低内存强杀、原生信号崩溃与 Tombstone、Java 异常或正常退出）。
     - `crash_*.txt`：Mindustry 自身 `CrashHandler` 写出的完整 Java 异常报告（也可能位于 `.local/share/Mindustry/` 下）。
     - `vml-jvm-exit.txt` / `vml-art-crash.txt` / `hs_err_pid*.log`：JVM 退出拦截栈、界面层异常栈或 HotSpot 原生崩溃日志。
2. **基本环境信息**
   - 游戏实例版本（如 `v146`、`v160.9`）与所选 OpenJDK 版本（17/21/25）。
   - 设备型号、Android 系统版本、CPU 架构（如 `arm64-v8a`）、实例内存设置。
   - 问题发生阶段（环境下载 / JVM 启动 / 资源加载 / 进入主菜单后）与复现步骤。

---

## 许可证与第三方组件

本项目以 **GNU General Public License v3.0（GPL-3.0）** 开源，许可证全文见根目录 [`LICENSE`](LICENSE)。由于项目深度桥接并运行同样采用 GPL-3.0 的 Mindustry 桌面端，采用 GPL-3.0 可保持与上游许可证体系兼容一致。

主要第三方开源组件（完整声明见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) 与 [`bridge-native/README.md`](bridge-native/README.md)）：

- **Mindustry** (GPL-3.0) — Anuken 与社区贡献者（不随 APK 分发，由用户从官方 Releases 下载）
- **Arc** (Apache-2.0) — Anuken（`arc.backend.sdl` 补丁类与官方 bionic `libarc.so` / `libarc-freetype.so`）
- **SDL2** (Zlib License) — Sam Lantinga 与 SDL 贡献者（静态链接进 `libsdl-arc.so`）
- **SoLoud** (Zlib License) — Jari Komppa 等（由 Arc `libarc.so` 内嵌提供音频）
- **FreeType** (FTL / GPLv2 双许可) — FreeType 团队（`libarc-freetype.so`）
- **OpenJDK** (GPL-2.0 with Classpath Exception) — OpenJDK 社区（运行时按需联网下载，不打包进 APK）
- **xz-java (`org.tukaani:xz`)** (0BSD / Public Domain) — Lasse Collin 等
- **Jetpack Compose / AndroidX / Kotlin** (Apache-2.0) — Google / JetBrains

---

## 核心实现原理

### 1. 双虚拟机隔离与画面桥接
- **JVM 启动方式**：在隔离的 `:game` 进程内，ART 与内嵌 HotSpot 是两个独立的 `JavaVM`。启动器通过 OpenJDK 官方启动器接口 `libjli.so` 的 **`JLI_Launch`**（在 8MB 原生栈线程上调用，Java 栈参数 `-Xss2m`）启动内嵌 JVM；保留 ART `libsigchain` 信号链（仅将 `SIGQUIT` 恢复默认避免被 ART 抢走路由、忽略 `SIGPIPE`），不预载 `libjsig.so`，以 `RTLD_LAZY | RTLD_GLOBAL` 预载核心运行时库。无需 Root，也不执行外部二进制程序。
- **纯 C 视频驱动 `vml`**：SDL 默认 Android 后端依赖 `SDLActivity` Java 类，在内嵌 HotSpot 的 `JNIEnv` 下无法工作。项目实现了静态链入 `libsdl-arc.so` 的纯 C SDL2 视频驱动 `"vml"`（注册于驱动表首位）：ART 侧将 Android `Surface` 转为 `ANativeWindow*` 原生指针写入共享内存页，HotSpot 侧据此建立 EGL 上下文并以 GLES3 直接绘制到 `SurfaceView`，**完全不跨虚拟机传递 `jobject` / `JNIEnv`**。
- **输入与生命周期通道**：触摸、鼠标滚轮、物理按键与 IME 文本通过 `AF_UNIX socketpair` 二进制协议送入 SDL 线程安全队列 `SDL_PushEvent`；socket 写入统一带 `MSG_NOSIGNAL`；剪贴板通过共享内存 seqlock 传递；应用进入后台时发送 SDL 失焦事件，回到前台时重建 EGLSurface。
- **绕过桌面原生库解压**：`GameBootstrap` 在调用 `DesktopLauncher.main` 前，先用绝对路径 `System.load()` 预载 bionic 版 `libsdl-arc.so`、`libarc.so`、`libarc-freetype.so`（后两者取自 Arc 对应提交的官方 bionic 预编译库），并调用 `SharedLibraryLoader.setLoaded(...)` 标记已加载，使 Arc 不再从 JAR 中解压 glibc `.so`。232 个 GL 调用中的 15 个 `*EXT` 别名映射到 GLES3 核心函数，配合类路径前置的 `SdlApplication`/`SdlGraphics` 使 Arc 着色器预处理器输出合法的 **GLSL ES `#version 300 es`** 代码。
- **HotSpot 内存兼容**：`AndroidManifest.xml` 关闭 Scudo 堆指针顶字节标记（`android:allowNativeHeapPointerTagging="false"` 与 `android:memtagMode="off"`），避免 HotSpot 与 JNI 原生指针运算被 bionic 分配器判定为指针标记截断而 abort。

### 2. 数据隔离与模组机制
- **目录重定向**：同时设置 `-Dmindustry.data.dir`、环境变量 `MINDUSTRY_DATA_DIR`、`XDG_DATA_HOME` 以及 `user.home`、`user.dir`、`java.io.tmpdir`，并在 JVM 启动前 `chdir()` 到实例目录。由于 `DesktopLauncher.main` 第一行初始化文件日志早于 `ClientLauncher.setup()` 应用 `mindustry.data.dir`，预置 `XDG_DATA_HOME` 能连最早期 `last_log.txt` 也隔离到实例目录内。
- **真实 POSIX 路径**：运行时数据目录全部使用应用可写的真实文件路径（默认 `filesDir/instances/<id>/data`），绝不把 SAF `content://` URI 传给 JVM 的 `java.io.File`；外部位置导入导出与备份统一在启动器 Java 层通过 SAF 字节流完成。自定义目录写入探针不可写时自动回退隔离目录并通过右上角卡片提示。
- **桌面 `.class` Java 模组加载**：桥接 `SdlApplication` 返回 `isDesktop()=false, isMobile()=true, isAndroid()=false`，使 Mindustry 的 `Vars.android=false`，`Mods` 按桌面规则查找 `.class` 并通过 HotSpot `URLClassLoader` 加载（而非要求 `classes.dex`）；模组下载也优先选择非 `dexed` 的标准 `.jar`。
- **模组启停**：游戏通过 `Core.settings.getBool("mod-" + name + "-enabled", true)` 判断模组是否启用。启动器实现了与 Arc `Settings` 二进制格式一致的 `settings.bin` 读写器（支持 zlib 压缩头检测、原子替换与 `.bak` 备份），无需启动游戏即可直接开关模组。

### 3. 跨版本 Arc 兼容
`veimind-bridge.jar` 中的 `arc.backend.sdl.*` 补丁类位于实例 `Mindustry.jar` 之前以保证视频驱动一致，同时针对 v135 ~ v160.9 之间不同 Arc 版本的差异做了兼容处理：
- `arc.util.NativeUtils`（旧版 Arc 未包含）改为反射按需调用。
- `SdlGraphics` 补齐旧版 `arc.Graphics` 抽象方法（`setWindowedMode` / `setBorderless` / `setResizable` / `supportsDisplayModeChange`），方法签名不引用新版才有的 `Monitor`/`DisplayMode` 类型。
- `SeqCompat` 通过缓存反射调用 `Seq.add` 兼容 `void` 与流式返回签名；输入法组合状态存放在 `SdlInput` 内部 `WeakHashMap` 而非依赖旧版没有的 `TextField.imeData` 字段。
- `libsdl-arc.so` 提供旧版 `Soloud.wavLoad`/`streamLoad` 到新版 `wavLoadBytes`/`streamLoadFile` 的 JNI 转发符号，并为桌面文件对话框提供安全空返回。

### 4. 内存安全与崩溃黑匣子
- **防 LMK 内存护栏**：Mindustry 日志中的 `[RAM] Available: x GB` 打印的是 `Runtime.maxMemory()`（JVM 最大堆上限）而非手机剩余内存。`HeapSafety` 按设备总内存与当前剩余内存自动压低过高的 `-Xmx` 并显式限制 `-XX:MaxDirectMemorySize`（128–256MB），降低 JVM 堆与原生纹理显存叠加触发系统低内存杀手（LMK）直接 SIGKILL 进程的风险。
- **软件画布安全悬浮层**：`GameActivity` 窗口关闭硬件加速以避免 Android RenderThread 与内嵌 GLES 上下文在部分机型（如 MIUI `libMiGL`）发生冲突，游戏画面绘制在原生 `SurfaceView` 层。悬浮层遵循 `OverlayRenderPolicy` 禁用滚动 overscroll 发光、阴影与放大镜图层，避免软件画布不支持 `Canvas.drawRenderNode` 而导致界面线程崩溃。
- **双端崩溃记录**：JVM 内 `VmlExitDiagnostics` 拦截 `System.exit` 调用栈、未捕获异常并注册关机钩子，诊断信息**直接同步写入磁盘并通过 Socket IPC 直传**（不依赖随进程退出丢失的 stdout 管道）；启动器结合 Android `ApplicationExitInfo` 区分低内存强杀、原生信号崩溃（含 Tombstone）、Java 异常与正常退出码 0，并收录 Mindustry 自身生成的 `crash_*.txt`；正常退出不会弹出误报红卡。