<div align="center">

# VeiMind Launcher

**在 Android 设备上直接运行 Mindustry 桌面版（Java `.jar`）的开源启动器**

**语言 / Language:** [简体中文](README.md) | [English](README.en.md)

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20Material%203-757575?logo=jetpackcompose&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?logo=kotlin&logoColor=white)
![License](https://img.shields.io/badge/License-GPL--3.0-blue)

**作者 Author:** [Veibai](https://github.com/Veibai217/) · **工程与文档协作:** WorkBuddy AI (Kimi)

</div>

---

> **免责声明**：VeiMind Launcher 是独立开发的第三方开源启动器，与 Anuke 及 Mindustry 官方团队无隶属或背书关系。Mindustry 版权归其原作者所有。本应用**不内置、不分发 Mindustry 游戏本体**，游戏 `.jar` 由用户通过应用内版本页从官方 [Anuken/Mindustry Releases](https://github.com/Anuken/Mindustry/releases) 自行下载，Java 运行时从公开的 OpenJDK Android 构建仓库按需下载。

---

## 目录

- [项目简介](#项目简介)
- [核心功能](#核心功能)
- [游戏内操作说明](#游戏内操作说明)
- [整体架构](#整体架构)
- [核心实现原理](#核心实现原理)
- [安装与快速开始](#安装与快速开始)
- [从源码构建](#从源码构建)
- [GitHub Actions 与自动更新](#github-actions-与自动更新)
- [问题反馈与日志诊断](#问题反馈与日志诊断)
- [许可证与第三方组件](#许可证与第三方组件)

---

## 项目简介

**VeiMind Launcher**（中文名 **VeiMind 启动器**，包名 `io.github.veibai.vml`）是一款面向 Android 横屏设备的 Mindustry **桌面 Java 版（`.jar`）**启动器。

Android 官方原生 APK 使用的是专为移动端编译的原生库与触控界面，而桌面 `Mindustry.jar` 打包的是面向 glibc Linux / Windows / macOS 的原生动态库（如 `libsdl-arc64.so`），无法被 Android 的 bionic 动态链接器直接加载；同时桌面 Java 模组使用 `.class` 字节码，而 Android ART 只能加载 `classes.dex`。

本项目通过**内嵌 bionic OpenJDK 运行时 + ART/HotSpot 双虚拟机隔离 + 自研 SDL2 视频驱动（`vml`）**，在不修改 Mindustry 游戏本体、无需 Root 的前提下运行桌面版 JAR，并提供多版本数据隔离、模组管理、中文输入法桥接与个性化定制。

- **界面与体验**：全横屏沉浸式（适配刘海/挖孔屏），Jetpack Compose + Material 3，侧边滑动抽屉导航，内置完整悠哉字体（不做子集裁剪）与锚形白底矢量图标；开启 R8 代码压缩与 `shrinkResources` 资源缩减。
- **支持架构**：`arm64-v8a`、`armeabi-v7a`、`x86_64`。
- **运行环境**：自动下载并安装安卓 bionic OpenJDK 17 / 21 / 25（基于 `MojoLauncher/android-openjdk-build-17-25`），无需手动配置 Java。

---

## 核心功能

| 模块 | 功能说明 |
| --- | --- |
| **开始页与引导** | 功能介绍、GitHub 项目与作者主页入口（[Veibai217](https://github.com/Veibai217/)）、运行环境一键安装引导、权限状态实时检测与去授权跳转（通知、安装未知应用、文件访问、电池优化豁免；其中“所有文件访问”为非必需权限）。 |
| **游戏启动** | 按实例选择已安装 JAR 启动；独立实例内存（RAM）档位、音效开关、触屏布局模式（`-testMobile`）、自定义 JVM 参数与游戏参数；未安装运行环境时提供直达安装入口。 |
| **运行环境管理** | 一键安装 / 修复 OpenJDK 17、21、25（bionic 构建，自动合并通用库与当前 CPU ABI 子包，仅解压本机架构以节省空间）；显示内置桥接库与 ABI 状态、可用存储空间；支持导入本地 `.zip` / `.tar.xz` / `.tar.gz` 运行时包离线安装；内置镜像模式与网络 RTT 检测。 |
| **版本下载** | 拉取官方 `Anuken/Mindustry` Releases；模糊搜索（支持 `1609` 匹配 `v160.9`）、正式版/测试版/已下载筛选、网格/紧凑列表切换与分页；查看版本更新日志；导入本地 `.jar`。内置 API → 磁盘缓存 → Atom Feed → 标签列表四层回退，缓解 GitHub API 匿名限流。 |
| **模组下载** | 拉取官方 `Anuken/MindustryMods` `mods.json` 索引；多字段模糊搜索（名称、作者、仓库、简介、标签）、类型与标签筛选、目标版本构建号兼容性过滤及分页；下载目标可选**指定实例的 `mods` 目录**或**手机其他任意位置（SAF 系统文件选择器）**；下载进度由顶部“灵动岛”胶囊实时呈现。 |
| **多版本与数据管理** | 按实例隔离管理**模组、存档、地图、蓝图**及玩家资料（昵称/UUID）：批量导入、原文件导出或多选 ZIP 打包导出、删除；模组启停直接写入游戏原生 `settings.bin` 的 `mod-<name>-enabled` 键；支持更换 JAR、重命名、删除实例；数据目录支持**按实例隔离 / 全局共享 / 自定义路径**三种策略；整实例 ZIP 备份与恢复（带 Zip Slip 防护）。 |
| **游戏内悬浮 HUD** | 游戏加载完成后自动折叠为极小的「菜单」悬浮胶囊，不遮挡画面；点按展开实时日志与控制卡片（自动过滤终端颜色码），支持自由拖动、拖到屏幕中下方收起、软键盘弹出、优雅退出与强制结束。 |
| **个性化设置** | 分板块设置（外观、字体与语言、图标、游戏与运行时、网络与更新、关于与存储）：导入图片更换应用内图标、5 种 `activity-alias` 桌面图标配色切换、固定桌面快捷方式；主题种子色与自定义 HEX 配色、深色/浅色模式、Material You 动态取色；导入 `.ttf` 字体或恢复悠哉字体；**UI 整体缩放（0.70x ~ 1.35x）**与独立字体缩放；简中/繁中/English 多语言切换。 |
| **双通知系统** | **非下载通知**：不使用 Toast，从右上角滑出卡片，点击可放大查看详情（展开时暂停倒计时），底部 2 秒进度条走满后自动收回。**下载通知**：顶部“灵动岛”深色胶囊（进度环、百分比、实时速率、多任务 `+N` 角标），点击展开任务列表（取消、失败重试），配合前台 Service 保活。 |
| **日志诊断与自动更新** | 汇总启动器日志、`vm_stdout.log`、`last_log.txt`、`hs_err` 与崩溃报告，支持关键词过滤、复制与导出 `.txt`；设置页支持 GitHub Releases 自动检测更新并下载安装 APK。 |

---

## 游戏内操作说明

### 触控与键鼠映射

| 操作 | 映射效果 |
| --- | --- |
| 单指点按 / 拖动 | 鼠标左键按下、移动与抬起 |
| 双指轻点 | 鼠标右键点击（先释放已按住的左键，避免按键粘连） |
| 双指滑动 | 鼠标滚轮滚动 |
| 蓝牙 / 外接鼠标 | 左、中、右键，滚轮与悬停移动 |
| 外接物理键盘 / 软键盘 | SDL 扫描码按键事件与 UTF-8 `SDL_TEXTINPUT` 文本输入（支持中文输入法） |
| Android 返回键（Back） | 展开 / 收起游戏内菜单与日志卡片 |

### 悬浮胶囊与日志卡片

- **收起态（「菜单」小胶囊）**：
  - 圆点状态：绿色 = 游戏运行中；蓝色呼吸闪烁 = 正在启动 JVM/加载资源；红色 = 发生异常。
  - **点一下**展开日志与控制卡片；**按住拖动**可移动位置，松手自动吸附到屏幕左/右边缘（避让挖孔区域）并记住位置。
- **展开态（日志与控制卡片）**：
  - 按住顶部标题栏（`⋮⋮`）拖动卡片；点击卡片外部不会关闭卡片，触摸直接传给游戏，可边玩边看日志。
  - **拖到屏幕中下方隐藏**：将卡片拖入屏幕下方区域（边框高亮并出现“松手收起为悬浮按钮”提示）后松手即收回为悬浮胶囊；快速向下甩动、点击「收起 / 返回游戏」或按返回键也可收起。
  - 底部按钮支持切换跟随滚动、复制全部日志、弹出/收起软键盘、优雅退出（建议优先使用）与强制结束（带确认面板）；启动失败或异常退出时卡片自动展开并显示「复制诊断报告」。

---

## 整体架构

```mermaid
flowchart TB
    subgraph MAIN["启动器主进程 (ART)"]
        UI["Compose Material 3 页面<br/>主页 / 启动 / 版本 / 模组 / 管理 / 环境 / 日志 / 设置"]
        VM["LauncherViewModel 与仓库层<br/>InstanceRepository / VersionRepository / ModRepository"]
        DM["DownloadManager + 前台 Service<br/>多源分块并发 · 慢源熔断 · 断点续传 · 灵动岛状态流"]
        NM["UiNotifier 右上角卡片宿主<br/>非下载通知 2s 进度条"]
    end

    subgraph GAMEPROC["隔离 :game 进程（游戏崩溃不波及主进程）"]
        subgraph ART_SIDE["ART 侧（Android 窗口与输入管理）"]
            GA["GameActivity + GameSurfaceView<br/>SurfaceView / 手势 / 键鼠 / 中文 IME"]
            RUNNER["libvmlrunner.so<br/>ANativeWindow* 绑定 · stdout/stderr 管道捕获"]
        end
        SHM["POSIX mmap 共享内存页 + AF_UNIX socketpair<br/>仅传原生指针地址与二进制消息"]
        subgraph VM_SIDE["内嵌 HotSpot OpenJDK（bionic）"]
            BOOT["GameBootstrap + veimind-bridge.jar<br/>预载 bionic .so + SharedLibraryLoader.setLoaded"]
            SDL["libsdl-arc.so<br/>纯 C SDL 视频驱动 'vml' (EGL/GLES3) + JNI"]
            ARC["bionic libarc.so / libarc-freetype.so<br/>Buffers / Pixmap / SoLoud OpenSL ES / FreeType"]
            GAME["官方未修改的 Mindustry.jar<br/>DesktopLauncher.main (加载 .class Java 模组)"]
        end
    end

    JRE["OpenJDK 17/21/25 bionic 运行时包"]
    GH["GitHub Releases / MindustryMods<br/>直连 · https://v4.gh-proxy.org/ 镜像"]

    UI --> VM --> DM
    VM --> GA
    GA --> RUNNER
    RUNNER <-->|"原生地址与字节流"| SHM
    SHM <--> SDL
    BOOT --> SDL
    BOOT --> ARC
    BOOT --> GAME
    GAME --> SDL
    SDL -->|"eglSwapBuffers"| GA
    DM -.-> GH
    JRE --> VM_SIDE
```

**主要技术栈**：Kotlin 2.0.21 · AGP 8.7.3 · Gradle 8.11.1 · Jetpack Compose BOM `2024.12.01` · Material 3 · JDK 17 · `compileSdk`/`targetSdk` 35 · `minSdk` 26 · NDK `27.0.12077973` · `org.tukaani:xz:1.9` · SDL2 `2.32.8` · OpenJDK 17/21/25（bionic）。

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

### 4. 运行环境安装与下载加速
- **一键 JRE 安装**：支持 OpenJDK 17 / 21 / 25（`MojoLauncher/android-openjdk-build-17-25` Releases 的 `universal.tar.xz` + `bin-<abi>.tar.xz` 包结构），按设备 ABI 仅解压对应子包。使用纯 Java `org.tukaani:xz` 与自研安全 TAR 解压器（支持 PAX 扩展头与 GNU 长文件名、校验和、防路径穿越、大小上限，不执行外部 `tar`/`xz` 命令）；临时目录解压并校验 `libjvm.so`/`lib/modules` 后原子替换（失败自动回滚），支持本地压缩包离线导入。
- **多源并发分块下载**：`SegmentedDownloader` 按 Range 区间多线程（默认 6 线程）并发定位写入并支持断点续传；内置慢源熔断（均速过低或持续停滞超时自动断开，将剩余区间重新分发给其他候选源），不支持 Range 的服务器降级单流换源。
- **GitHub 镜像规则**：`auto` 自动模式文件下载优先使用镜像前缀 `https://v4.gh-proxy.org/`（直接拼在完整原始 URL 前），直连作为候选回退；`api.github.com` 请求优先直连；支持手动指定 `gh-proxy` 或自定义镜像前缀，以及 `raw.githubusercontent.com` 的 jsDelivr 回退。

### 5. 内存安全与崩溃黑匣子
- **防 LMK 内存护栏**：Mindustry 日志中的 `[RAM] Available: x GB` 打印的是 `Runtime.maxMemory()`（JVM 最大堆上限）而非手机剩余内存。`HeapSafety` 按设备总内存与当前剩余内存自动压低过高的 `-Xmx` 并显式限制 `-XX:MaxDirectMemorySize`（128–256MB），降低 JVM 堆与原生纹理显存叠加触发系统低内存杀手（LMK）直接 SIGKILL 进程的风险。
- **软件画布安全悬浮层**：`GameActivity` 窗口关闭硬件加速以避免 Android RenderThread 与内嵌 GLES 上下文在部分机型（如 MIUI `libMiGL`）发生冲突，游戏画面绘制在原生 `SurfaceView` 层。悬浮层遵循 `OverlayRenderPolicy` 禁用滚动 overscroll 发光、阴影与放大镜图层，避免软件画布不支持 `Canvas.drawRenderNode` 而导致界面线程崩溃。
- **双端崩溃记录**：JVM 内 `VmlExitDiagnostics` 拦截 `System.exit` 调用栈、未捕获异常并注册关机钩子，诊断信息**直接同步写入磁盘并通过 Socket IPC 直传**（不依赖随进程退出丢失的 stdout 管道）；启动器结合 Android `ApplicationExitInfo` 区分低内存强杀、原生信号崩溃（含 Tombstone）、Java 异常与正常退出码 0，并收录 Mindustry 自身生成的 `crash_*.txt`；正常退出不会弹出误报红卡。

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

# 构建正式版（R8 代码压缩 + shrinkResources 资源缩减 + 自动签名配置）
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

## GitHub Actions 与自动更新

仓库内置 [`.github/workflows/build.yml`](.github/workflows/build.yml)，支持 `workflow_dispatch` 手动触发、推送到 `main`/`master` 分支或打 `Official-*` / `Beta-*` 标签时自动执行单元测试并构建 APK；推送标签时会自动将 Release 与 Beta 版 APK 附加到对应的 GitHub Release 中。

如需在云端使用自有证书签名正式版，请在仓库 **Settings → Secrets and variables → Actions** 中添加以下 Secret：

| Secret 名称 | 说明 |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | 对 `.jks` 文件执行 `base64` 编码后的完整字符串 |
| `SIGNING_STORE_PASSWORD` | 密钥库密码 |
| `SIGNING_KEY_ALIAS` | 密钥别名 |
| `SIGNING_KEY_PASSWORD` | 密钥密码 |

**应用内自动更新**：启动器默认检测仓库 **`Veibai217/VeiMind-Launcher`** 的 Releases（可在「设置 → 自动检测更新」中修改为任意 `owner/repo`）。更新逻辑按 `Official-YYYYMMDD` 日期码（或语义化版本号）比较新旧，从 Release 资产中选择非 `debug` 的正式版 `.apk` 下载，并通过 FileProvider 调用系统安装器（首次会引导开启“安装未知应用”权限）。建议仓库命名为 `VeiMind-Launcher` 以使默认自动更新开箱即用。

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
