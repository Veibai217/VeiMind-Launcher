<div align="center">

# VeiMind Launcher

**面向 Android 的 Mindustry 桌面 JAR 启动器 · 多版本隔离 · 模组工具 · 原生 SDL + GLES 画面桥接**

**语言切换 / Language Switch:** [简体中文](README.md) | [English](README.en.md)

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84?logo=android&logoColor=white)
![UI](https://img.shields.io/badge/UI-Jetpack%20Compose%20Material%203-757575?logo=jetpackcompose&logoColor=white)
![Language](https://img.shields.io/badge/Language-Kotlin%202.0-7F52FF?logo=kotlin&logoColor=white)
![Package](https://img.shields.io/badge/Package-io.github.veibai.vml-3B5BDB)
![License](https://img.shields.io/badge/License-GPL--3.0-blue)

**作者 / Author:** Veibai · **代码与架构署名 / Engineering Signature:** WorkBuddy AI (Kimi)

</div>

---

> **免责声明**：VeiMind Launcher 是独立开发的第三方开源启动器，与 Anuke 或 Mindustry 官方团队无隶属或背书关系。Mindustry 版权归其原作者所有。本应用**不内置、不捆绑 Mindustry 游戏本体**，用户通过应用内版本页从官方 `Anuken/Mindustry` Releases 下载对应 `.jar` 文件并自行运行。

---

## 目录

- [项目简介](#项目简介)
- [站在用户角度的三个灵魂拷问](#站在用户角度的三个灵魂拷问)
- [核心特性](#核心特性)
- [整体架构](#整体架构)
- [画面桥接与文件操作障碍的解决方案](#画面桥接与文件操作障碍的解决方案)
- [运行环境自动安装与镜像加速](#运行环境自动安装与镜像加速)
- [构建、版本号与签名](#构建版本号与签名)
- [测试反馈与日志获取指南](#测试反馈与日志获取指南)
- [开源协议选择](#开源协议选择)
- [第三方开源致谢](#第三方开源致谢)

---

## 项目简介

`VeiMind Launcher`（中文名 **VeiMind 启动器**，包名 **`io.github.veibai.vml`**）是一款遵循 **Material Design 3 (MD3)** 设计规范、采用 **Kotlin + Jetpack Compose** 编写的横屏沉浸式启动器。它面向希望在手机上直接体验 Mindustry 桌面（Java `.jar`）版本、自由切换不同构建版本并隔离管理模组与存档的玩家。

项目全量内置用户提供的 `悠哉.ttf`（`font.zip` 全量解压内置，不做子集裁剪）作为默认字体，使用 `anchor.svg` 转换后的 VectorDrawable 矢量图标搭配纯白底自适应图标，正式版通过 `minifyEnabled`（R8 代码压缩）与 `shrinkResources`（资源缩减）优化产物体积。

---

## 站在用户角度的三个灵魂拷问

在动工编写第一行代码前，我们站在一名真实玩家的角度回答了三个问题，所有工程决策都源于这三问：

### 1. 自己真正需要的是什么？
- **真的能打开并玩到 Mindustry Java 版，而不是点了按钮闪退或黑屏。** 手机端原生 `io.anuke.mindustry` APK 的渲染后端与桌面 `Mindustry.jar` 不同，简单 `exec java -jar` 在 Android 上根本不可行（Android 默认没有可执行桌面 JAR 的 JVM，且桌面 `.jar` 里打包的是 glibc Linux/Windows/macOS 原生库，无法被 bionic 动态链接器加载）。
- **下载东西不要太折腾。** 找 Java 运行时、配环境变量、找解压工具对普通玩家太痛苦，应该一键自动安装，国内网络自动走镜像加速。
- **界面要干净、好看、顺手。** 横屏全屏沉浸式，不要竖屏留白、不要满屏 Toast 乱飞。

### 2. 自己还会需要什么功能？
- **不同版本互不污染**：玩老版本模组包（如 146 整合包）和最新版（160.9）时，模组、存档、地图、配置必须隔离，不能互相覆盖导致存档损坏。
- **方便管理模组与存档**：启停模组（不用去文件管理器改文件名）、导入本地模组/存档、导出地图发给朋友、备份整个实例、恢复备份。
- **个性化的启动器**：想换自己喜欢的图标、配色、字体（甚至导入自己的 `.ttf`）、切换语言；希望模组下载还能直接存到手机任意目录，不一定非要塞进某个游戏版本目录。
- **出问题能快速定位**：能方便地查看、复制、导出日志发给开发者或群友排查。

### 3. 自己可能会遇到的痛点是什么？
- **“游戏启动了，但模组没生效 / 存档丢了”** —— 根源往往是数据目录不一致、路径重定向错误或 SAF `content://` 权限文件无法被 JVM 的 `java.io.File` 直接读写。
- **国内访问 GitHub 慢、API 触发 403 限流** —— 公开 API 匿名限额是每 IP 60 次/小时，共享网络下很容易触发。
- **后台下载被系统杀死** —— 下载 80MB 的 JAR 或 43MB 的 JRE 时切出去聊微信，回来发现下载没了。
- **游戏原生崩溃连累启动器一起闪退** —— 渲染/模组 native 崩溃如果发生在主进程，整个启动器会消失，连报错都看不到。
- **通知打扰与不明确** —— 普通消息一闪而过的 Toast 看不清，下载任务又希望有灵动岛一样的醒目悬浮状态。

这些痛点分别在下面的功能与技术方案中逐一给出了解决。

---

## 核心特性

| 模块 | 功能描述 |
| --- | --- |
| **设计与交互** | 全局强制横屏、沉浸式刘海/挖孔屏延展布局；全量 **Jetpack Compose Material 3**；左侧手势滑出式 `ModalNavigationDrawer` 控制页面切换；内置全量 `悠哉.ttf` 与锚形白底图标。 |
| **开始页** | 功能介绍、一键跳转 GitHub (`https://github.com/Veibai217/`)，运行环境一键安装引导、权限状态实时检测与去授权引导（通知、安装未知应用、所有文件访问、忽略电池优化），当前选中实例快捷启动。 |
| **游戏启动页** | 选择已安装 JAR 版本启动；独立实例 RAM 内存分配、音效开关、`testMobile` 触屏布局提示、自定义 JVM 与游戏参数；缺失运行环境时直接提供一键安装入口。 |
| **版本下载页** | 模糊搜索（支持 `1609` 匹配 `v160.9` 的紧凑数字匹配与子序列匹配）、正式版/测试版/已下载筛选、网格分页展示与翻页/跳页/每页条数切换、更新日志查看、导入本地 `.jar`。内置 API → 磁盘缓存 → Atom Feed → 官方标签列表四层回退，防 GitHub API 限流。 |
| **模组下载页** | 拉取官方 `Anuken/MindustryMods` `mods.json` 索引，模糊搜索（名称/作者/仓库/简介/标签多字段）、Java/脚本/纯内容/高人气/热门标签分类筛选、与目标版本构建号兼容性过滤、分页展示；下载目标可选**指定版本模组的 mods 目录**或**手机其他任意位置（SAF 系统文件保存器）**。下载进度由顶部“灵动岛”胶囊实时呈现。 |
| **多版本管理页** | 按实例管理**模组、存档、地图、蓝图**（及玩家资料）：批量导入、单选导出原文件或多选打包 ZIP 导出、删除；模组启停直接写入 `settings.bin` 的 `mod-<name>-enabled` 键（与游戏源码完全一致）；重命名、删除实例（可选是否保留数据）、更换 JAR；玩家昵称与 UUID 编辑；数据目录支持**按实例隔离 / 全局共享 / 自定义路径**三种策略；整包 ZIP 备份与恢复（带 Zip Slip 防护）。 |
| **运行环境页** | 自动安装 OpenJDK 17 / 21 / 25（安卓 bionic 构建）；显示内置 SDL/GL 桥接库与 ABI 状态、可用存储空间；镜像模式（自动判断 / 直连 / gh-proxy / 自定义前缀）与网络 RTT 实测检测。 |
| **日志诊断页** | 查看启动器实时日志与每个实例的 `last_log.txt`、`vm_stdout.log` 以及 `crashes/` 崩溃日志；支持关键词过滤、复制全部、导出 `.txt` 日志文件。 |
| **设置页** | 自定义图标（导入图片应用到应用内标识、5 种 `activity-alias` 配色预设真实切换桌面图标、固定桌面快捷方式）；主题种子色、自定义 HEX 配色、深色/浅色模式、Material You 动态取色；导入自定义字体或恢复默认悠哉字体、**UI 大小整体缩放（0.70x~1.35x 预设与滑块）**与独立字体缩放；中文简体/中文繁体/English/跟随系统切换；默认 RAM、Java 版本、镜像前缀；GitHub Releases 自动更新检查与 APK 下载安装。 |
| **两套通知系统** | **非下载通知**（严格不使用 Toast）：右上角滑出卡片，点击展开查看完整详情（展开时自动暂停倒计时方便阅读），卡片下方 2 秒进度条满后自动滑回。**下载通知**：顶部居中的深色“灵动岛”胶囊，显示进度环、百分比、速率、多任务 `+N` 角标，点击展开为任务列表（支持取消与失败重试），同时由前台 Service 保活防止系统杀后台。 |

---

## 整体架构

```mermaid
flowchart TB
    subgraph MAIN["Launcher 主进程 (ART)"]
        UI["Compose Material 3 页面<br/>主页 / 启动 / 版本 / 模组 / 管理 / 环境 / 日志 / 设置"]
        VM["LauncherViewModel + 仓库层<br/>InstanceRepository / VersionRepository / ModRepository"]
        DM["DownloadManager + 前台 Service<br/>镜像回退 · Range 断点续传 · 灵动岛状态流"]
        NM["UiNotifier + 右上角卡片 Host<br/>非下载通知 2s 进度条"]
    end

    subgraph GAMEPROC["隔离 :game 进程（崩溃不拖垮主进程）"]
        subgraph ART_SIDE["ART 侧（Android UI 与窗口管理）"]
            GA["GameActivity + GameSurfaceView<br/>SurfaceView / 手势 / 键鼠 / 中文 IME"]
            RUNNER["libvmlrunner.so (纯原生层)<br/>ANativeWindow* 获取 · stdout/stderr 日志捕获"]
        end
        SHM["POSIX mmap 共享页 + AF_UNIX socketpair<br/>不跨 JVM 传递任何 jobject / JNIEnv"]
        subgraph VM_SIDE["HotSpot OpenJDK 侧（bionic JVM）"]
            BOOT["GameBootstrap + veimind-bridge.jar<br/>预载 bionic .so + SharedLibraryLoader.setLoaded"]
            SDL["libsdl-arc.so<br/>自研纯 C 视频驱动 'vml' (EGL/GLES3) + jnigen JNI"]
            ARC["官方 bionic libarc.so / libarc-freetype.so<br/>stb_image / Buffers / SoLoud OpenSL ES / FreeType"]
            GAME["未修改的 Mindustry.jar<br/>DesktopLauncher.main (Java .class 模组)"]
        end
    end

    JRE["运行时环境包<br/>OpenJDK 21 bionic（镜像加速下载）"]
    GH["GitHub Releases / MindustryMods<br/>直连 · https://v4.gh-proxy.org/ · jsDelivr"]

    UI --> VM --> DM
    VM --> RUNNER
    GA --> RUNNER
    RUNNER <-->|"仅原生指针与字节流"| SHM
    SHM <--> SDL
    BOOT --> SDL
    BOOT --> ARC
    BOOT --> GAME
    GAME --> SDL
    SDL -->|"eglSwapBuffers"| GA
    DM -.-> GH
    JRE --> VM_SIDE
```

技术栈：

- **UI**：Kotlin 2.0.21 + Jetpack Compose BOM `2024.12.01` + Material 3（图标全部来自核心图标集或项目内 VectorDrawable，避免 `material-icons-extended` 带来的冗余）。
- **JVM 运行时**：OpenJDK 17 / 21 / 25 的 Android bionic 构建（Pojav / MojoLauncher 运行时格式），应用 `AndroidManifest.xml` 关闭 Scudo 堆指针标记（`android:allowNativeHeapPointerTagging="false"` 与 `android:memtagMode="off"`，兼容 HotSpot 与 JNI native 指针处理），并通过 OpenJDK 官方启动器接口 `libjli.so` 的 `JLI_Launch`（内部以 2MB 栈新线程调用 `JNI_CreateJavaVM`）内嵌于 `:game` 进程；启动前清理 ART 信号链、绝不加载 `libjsig.so`、以 `RTLD_LAZY | RTLD_GLOBAL` 预载核心库，无需 root、无需执行外部二进制文件（规避 Android 10+ 对应用私有目录 `execve` 的 SELinux 限制）。
- **原生桥**：NDK 27 + CMake 交叉编译（支持 `arm64-v8a`、`armeabi-v7a`、`x86_64`）。完整可复现源码与构建脚本位于 [`bridge-native/`](bridge-native/README.md)。

---

## 画面桥接与文件操作障碍的解决方案

通读 Mindustry 最新 v8 源码（`v160.9`，`archash=2f367c89...`）后，我们确认了一个重要事实：**新版桌面端已经从 LWJGL3 迁移到了 Arc 的 SDL2 后端**（`arc.backend.sdl.SdlApplication`），而官方发布的 `Mindustry.jar` 中只包含桌面系统的 `.so/.dll/.dylib`（如 `libsdl-arc64.so`、`libarcarm64.so` 均为 glibc ELF），不能直接 dlopen 到 Android bionic 中。

为此，本项目采用以下工程方案：

### 1. 双 JavaVM 安全隔离（不跨 VM 传 Java 对象）
ART（Android 应用层）与内嵌的 HotSpot（运行 Mindustry 的 JVM）在同一进程里属于两个独立的 `JavaVM`。SDL 自带的 Android 视频后端通过 JNI 调用 `org.libsdl.app.SDLActivity` 静态方法并获取 `android.view.Surface`，这在 HotSpot 的 `JNIEnv` 下会崩溃。

因此我们在 SDL2 内部实现了一个纯 C 的自研视频驱动 **`vml`**（注册在 `bootstrap[]` 首位）：
- ART 侧只负责把 Android `Surface` 转成原生 C 指针 `ANativeWindow*`，写入共享内存页。
- HotSpot 侧用 `ANativeWindow*` 指针调用 EGL (`eglCreateWindowSurface` / `eglMakeCurrent` / `eglSwapBuffers`)，将画面直接绘制到 Android `SurfaceView`。
- 触摸、鼠标滚轮、物理键盘、中文 IME 文本通过 socketpair 二进制协议送入 SDL 事件队列 (`SDL_PushEvent`)；应用退到后台时暂停并释放 EGLSurface，切回时自动无损重建 EGLSurface。
- OpenGL 采用 GLES3 原生函数（232 个 GL 调用中只有 15 个 `*EXT` 别名需要宏映射到 GLES3 核心函数），配合补丁版 `SdlApplication`/`SdlGraphics`（类路径前置覆盖）使 Arc 的 `Shader` 预处理器输出合法的 **GLSL ES `#version 300 es`** 代码。
- Socket 写入统一带 `MSG_NOSIGNAL`，防止对端关闭时内核发送 `SIGPIPE` 杀死游戏进程。

### 2. 原生库加载绕过 glibc 提取
`GameBootstrap` 在调用 `DesktopLauncher.main` **之前**，先通过绝对路径 `System.load(...)` 加载 Android bionic 版本的 `libsdl-arc.so`、`libarc.so`、`libarc-freetype.so`（后两者来自 Arc 对应提交的官方预编译库），随后调用 Arc 官方公开 API `SharedLibraryLoader.setLoaded("arc"/"arc-freetype"/"sdl-arc")`。这样 `SDL` 类的静态初始化块不会从 JAR 里解压 glibc 版 `.so` 导致 `UnsatisfiedLinkError`。所有类均由 `AppClassLoader` 加载，确保 JNI 符号绑定在同一类加载器下。

### 3. 文件操作障碍与“模组读取不到”治理
源码核对结论：`Vars.dataDirectory` 下的 `mods/`、`saves/`、`maps/`、`schematics/`、`settings.bin` 是游戏读取模组与存档的唯一数据源（`settings.getDataDirectory()`）。为此：

- 启动参数强制传入 `-Dmindustry.data.dir=<实例数据目录>` 与环境变量 `MINDUSTRY_DATA_DIR`，同时在 JVM 启动前设置 `XDG_DATA_HOME`、`user.home`、`java.io.tmpdir`、`user.dir` 并 `chdir()` 到实例目录。
  - 原因：源码中 `DesktopLauncher.main` 第一行 `loadFileLogger` 在 `ClientLauncher.setup()` 设置 `mindustry.data.dir` **之前**就执行了；预置 `XDG_DATA_HOME` 才能连最早期日志也隔离在实例目录内。
- 数据目录全部使用应用可写的 **POSIX 真实路径**（默认在应用私有目录 `filesDir/instances/<id>/data`，不需要任何存储权限），绝不在运行时把 `content://` URI 直接当路径传给 JVM；用户选择其他位置/备份时通过 SAF 在 Java 层完成字节流导入导出。
- 启动前主动探测目标目录可写性（写入探针文件）；自定义目录无权限时自动回退到隔离目录并在右上角卡片提示，绝不静默失败。
- **Java `.class` 模组支持**：HotSpot 不是 Android ART，桌面 Java 模组里是 `.class` 字节码而非 `classes.dex`。我们将 `SdlApplication` 的平台标志设为 `isDesktop()=false, isMobile()=true, isAndroid()=false`，使得 `Vars.android=false`——`Mods` 按桌面规则查找 `.class` 并通过 `URLClassLoader` 加载。下载模组时也**优先选非 `dexed` 的 `.jar`**（游戏内 Android 原版偏好 `dexed*.jar`，但桌面 JVM 需要 `.class`）。此逻辑已在真实 `Mindustry.jar` 上通过编译探针模组实测验证可加载。
- **模组启停**：`LoadedMod.shouldBeEnabled()` 读取 `Core.settings.getBool("mod-" + name + "-enabled", true)`（`name = meta.name.toLowerCase(Locale.ROOT).replace(" ", "-")`）。启动器内置与 Arc `Settings` 二进制格式一致的 `settings.bin` 读写器（支持 zlib 压缩头检测、原子写入与 `.bak` 备份），实测写入 `false` 后游戏完全跳过该模组加载。

---

## 运行环境自动安装与镜像加速

### 一键安装 Java 运行时
- 支持 **OpenJDK 17 / 21 / 25**（安卓 bionic 原生构建，来源 `MojoLauncher/android-openjdk-build-17-25` Releases，包内 `universal.tar.xz` + `bin-<arch>.tar.xz` 结构）。
- 安装时根据设备 `Build.SUPPORTED_ABIS` **只解压当前 CPU 架构对应的 `bin-*.tar.xz`**，节省约 30% 的解压量与磁盘空间。
- 使用纯 Java 的 `org.tukaani:xz` 与自研安全 TAR 解压器（支持 PAX `x` 扩展头、GNU 长文件名 `L`、校验和验证、防路径穿越、解压大小上限）解压，**不执行外部 `tar`/`xz` 命令**。
- 采用临时目录解压 + 校验 `lib/server/libjvm.so` 与 `lib/modules` + 原子目录替换（带失败回滚），中断下载或解压失败不会破坏已装好的运行时。
- 支持导入本地 `.zip` / `.tar.xz` / `.tar.gz` 运行时包（离线安装途径）。

### 国内网络自动判断与 GitHub 镜像
- **自动模式（默认）**：启动时并发测量 GitHub 直连 RTT、`gh-proxy` RTT 与国内站点 RTT：
  - GitHub 直连良好（<1.2s）：优先直连，失败自动切换镜像。
  - GitHub 直连慢或不可达且国内网络可达：自动判定为需加速，优先拼接镜像前缀。
- **镜像拼接规则**（严格按需求）：
  ```
  https://v4.gh-proxy.org/ + 原始完整下载链接
  例如：https://v4.gh-proxy.org/https://github.com/Anuken/Mindustry/releases/download/v160.9/Mindustry.jar
  ```
  自动镜像模式下还会附带 jsDelivr 对 `raw.githubusercontent.com` 原始文件的回退（与游戏内置模组图标回退一致）。支持手动指定强制 `gh-proxy` 或**自定义镜像前缀**（直接拼接在 URL 前）。

---

## 构建、版本号与签名

### 版本号命名规则（Gradle 自动化）
在 `app/build.gradle` 中自动按 `Asia/Shanghai` 当天日期生成：

| 构建变体 | versionName 格式 | 示例 | versionCode |
| --- | --- | --- | --- |
| Release（正式版） | `Official-YYYYmmdd` | `Official-20261231` | `YYYYmmdd`（如 `20261231`） |
| Debug（预发布/测试版） | `Beta-YYYYmmdd` | `Beta-20261231` | `YYYYmmdd` |

支持 `-PbuildDate=20261231` 指定日期以便 CI 复现构建。

### 环境要求
- JDK **17**
- Android SDK Platform **35**、Build-Tools **35.0.0**、NDK **27.0.12077973**（仅重编原生库时需要）、CMake **3.22.1**
- Gradle Wrapper **8.11.1**（仓库已包含 `./gradlew`）

### 签名配置（安全隔离）
正式版使用你提供的 `Veibai.jks`（PKCS12）签名。为了上传到 GitHub 时**绝不泄露私钥与密码**：
- `keystore.properties` 与 `*.jks` 均已加入 `.gitignore`。
- 项目根目录新建 `keystore.properties`（参考 `keystore.properties.example`）：

  ```properties
  storeFile=keystore-local/Veibai.jks
  storePassword=你的密码
  keyAlias=你的别名
  keyPassword=你的密钥密码
  ```
  解析器同时兼容 `key=value` 与 `keystone.prop` 的 `key "value"` 格式。若未提供 `keystore.properties`，Release 构建会回退到 debug 签名并打印提示，方便他人克隆仓库后直接构建。

### 构建命令
```bash
# 运行核心 JVM 单元测试（模糊搜索 / 分页 / settings.bin / TAR 解压 / 键码映射）
./gradlew :app:testDebugUnitTest

# 正式版（开启 R8 压缩与 shrinkResources，使用 keystore.properties 签名）
./gradlew :app:assembleRelease

# 预发布测试版
./gradlew :app:assembleDebug
```

产物位置：
- `app/build/outputs/apk/release/app-release.apk`
- `app/build/outputs/apk/debug/app-debug.apk`

### GitHub Actions CI
仓库已内置 `.github/workflows/build.yml`。上传仓库后，可在 GitHub **Settings → Secrets and variables → Actions** 添加以下 Secret 实现云端自动签名构建，打 `Official-*` / `Beta-*` tag 会自动上传 APK 到 GitHub Releases（供本启动器“自动检测更新”下载）：

- `SIGNING_KEYSTORE_BASE64`：`base64 Veibai.jks` 的输出
- `SIGNING_STORE_PASSWORD`
- `SIGNING_KEY_ALIAS`
- `SIGNING_KEY_PASSWORD`

> **自动更新仓库名**：设置页默认更新仓库为 `Veibai217/VeiMind-Launcher`，可在「设置 → 自动检测更新」中修改为你实际上传的 `owner/repo`。更新页面对比 `Official-YYYYMMDD` 日期码（或语义化版本号），识别 Releases 中首个非 `debug` 的 `.apk` 资产，经 FileProvider 调起系统安装器（首次安装会引导授予“安装未知应用”权限）。

---

## 测试反馈与日志获取指南

当前阶段由作者负责构建与代码，你负责在真机上测试并提供日志。为了能最快定位问题，请按以下步骤获取信息：

1. **应用内直接复制/导出（最方便）**
   - 打开「日志诊断」页面。
   - 左侧可以选「启动器实时日志」，或选择对应实例下的：
     - `vm_stdout.log`：内嵌 JVM 的标准输出与错误流（Java 异常、原生库加载日志、`GameBootstrap` 与 SDL/EGL 日志都在这里！）。
     - `last_log.txt`：Mindustry 自己的游戏日志。
     - `crashes/` 下的 `veimind-last-crash.txt`：异常退出时自动生成的设备信息 + 末尾 90KB 日志打包。
   - 点击「复制全部」粘贴到聊天框，或点「导出日志文件」保存后发送 `.txt` 文件。

2. **游戏内悬浮球与实时日志卡片**
   - **启动自动收起**：进入 Mindustry 加载主程序并出画面后，启动卡片会自动折叠成一个极小的半透明「菜单」悬浮胶囊（绿点=运行中、蓝点呼吸=启动中、红点=异常），不遮挡游戏画面，也不拦截悬浮球以外的任何触摸。
   - **展开与拖动**：点一下「菜单」胶囊即可展开日志卡片（实时日志已自动过滤 ANSI 颜色码，可开关「跟随」滚动、一键复制日志）；按住卡片顶部标题栏可自由拖动位置，卡片外的区域依然可以正常点击操作游戏。
   - **拖拽到屏幕中下方隐藏**：按住标题栏把卡片拖到屏幕下方约 1/4~1/3 区域（标题栏高亮并提示「松手收起为悬浮按钮」），松手即自动收起回「菜单」胶囊；向下快速甩动或点击「收起 / 返回游戏」、按返回键也可收起。悬浮胶囊本身也支持拖动，松手自动吸附到屏幕左/右边缘并记忆位置。
   - **游戏控制**：卡片底部可直接切换软键盘、「优雅退出」（优先使用）与「强制结束进程」（卡死时使用）；若启动失败或异常退出，卡片会自动展开并展示「复制诊断报告」按钮。
   - **内存安全护栏（防 LMK 强杀）**：游戏日志里的 `[RAM] Available: x GB` 打印的是 JVM 最大堆上限（`Runtime.maxMemory()`），**不是手机剩余内存**。手机端 JVM 堆过高（如 3G/4G）叠加原生纹理与驱动内存极易触发系统低内存回收（LMK）直接 SIGKILL 进程（无任何 Java 报错栈）。启动器内置 `HeapSafety` 护栏：按设备总内存与当前剩余内存自动压低超限 `-Xmx`（上限一般不超过 2G，10G+ 内存机型放宽至 3G），并显式限制 `-XX:MaxDirectMemorySize`（128–256MB），防止 NIO 直接缓冲无限膨胀。建议实例内存选择 **1G~1.5G**。
   - **崩溃黑匣子与退出根因分析**：JVM 内置 `VmlExitDiagnostics`（拦截 `System.exit` 记录调用栈、包装默认未捕获异常处理器、关机钩子），报告**直接同步写盘并通过 Socket IPC 发送**，不再依赖容易随进程退出丢失的 stdout 管道；同时启动器用 Android `ApplicationExitInfo` 查询真实死因（区分 LMK 低内存强杀、原生信号崩溃并附系统 Tombstone 调用栈、ANR、正常退出码 0），并自动收录 Mindustry 自身写到 `.local/share/Mindustry/crash_*.txt` 的崩溃报告。**正常退出（exit 0）不再误报「异常退出」红卡**；异常退出时弹窗第一屏与日志诊断页直接显示中文根因摘要与异常栈。
   - **多版本 Arc 兼容适配**：`veimind-bridge.jar` 内置的 `arc.backend.sdl.*` 类排在实例 `Mindustry.jar` 前面以保证 SDL 视频驱动可控，同时做了跨 Arc 版本兼容处理：`arc.util.NativeUtils` 采用反射按需调用（v135/v146 无此类也能启动）；`SdlGraphics` 补齐旧版 `arc.Graphics` 抽象方法（`setWindowedMode`/`setBorderless`/`setResizable`/`supportsDisplayModeChange`，签名不含新版才有的 `Monitor`/`DisplayMode` 类）；`SeqCompat` 反射调用兼容不同返回类型的 `Seq.add`；输入法组合状态存于 `SdlInput` 内部 `WeakHashMap` 而非依赖新版 `TextField.imeData` 字段；`libsdl-arc.so` 内提供旧版 `Soloud.wavLoad`/`streamLoad` 到新库 `wavLoadBytes`/`streamLoadFile` 的 JNI 转发及文件对话框安全空返回。已通过静态链接、接口抽象方法覆盖与 HotSpot `-Xverify:all` 验证 **v135 / v146 / v157 / v160.9** 零类/成员链接不匹配、JNI 原生符号 100% 匹配。
   - **软件画布安全悬浮层（兼容 MIUI 驱动隔离）**：为避免 `GameActivity` 的 Android 渲染线程与内嵌 HotSpot 的 EGL 上下文冲突（MIUI `libMiGL`），窗口保持软件绘制，游戏画面则走独立的原生 `SurfaceView` 层不受影响。悬浮层遵循 `OverlayRenderPolicy`：关闭所有滚动条橡皮筋回弹发光（`LocalOverscrollConfiguration = null`，避免其内部 `DrawGlowOverscrollModifier` 调用软件画布不支持的 `Canvas.drawRenderNode` 导致界面线程崩溃）、阴影高度全部置 0、不使用选择放大镜与独立 Dialog 窗口（改为行内确认面板）；并内置 ART 界面线程异常记录（`crashes/vml-art-crash.txt`），若发生界面层异常会在报告第一屏给出完整栈。

3. **请一并告诉我们的信息**
   - 你启动的版本号（例如 `v160.9`）与 Java 运行时版本（17/21/25）。
   - 手机型号、Android 版本、CPU 架构（如 arm64）。
   - 卡在哪一步（下载环境失败 / 卡在启动画面 / 黑屏 / 闪退回启动器 / 能进主菜单但读不到模组 / 触摸坐标偏移），以及大概等待了多少秒。

---

## 开源协议选择

本项目仓库当前附带 **GNU General Public License v3.0 (`GPL-3.0`)** 全文，**这也是我们最推荐你选择的协议**：

| 候选协议 | 适用性分析 | 推荐度 |
| --- | --- | --- |
| **GPL-3.0（推荐）** | Mindustry 本体采用 GPL-3.0；我们深度桥接 Mindustry 桌面运行时、加载 Arc 类并引用其内部数据格式与模块机制。选择 GPL-3.0 可彻底避免许可证兼容性争议，且同类优秀项目（PojavLauncher、ZalithLauncher、Xenon-Mobile 等）均采用 GPL-3.0。与你计划公开完整源码的目标完全一致。 | ★★★★★ |
| Apache-2.0 | 对 UI 原创部分友好，但整个项目深度绑定 GPL-3.0 的 Mindustry 运行生态，发布可执行衍生作品时仍需满足 GPL-3.0 条款，整体许可证边界模糊。 | ★★☆☆☆ |
| MIT | 限制最少，但与下游 GPL-3.0 组件组合分发时容易造成误解或合规风险。 | ★☆☆☆☆ |

> 若你最终决定使用其他协议，只需替换根目录 `LICENSE` 文件、同步修改两份 README 顶部的 License 徽章即可；**请务必在第一次公开发布前定下来**。

---

## 第三方开源致谢

详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)：

- **Mindustry** (GPL-3.0) — Anuken 与社区贡献者
- **Arc** (Apache-2.0) — Anuken（`arc.backend.sdl` 补丁类与官方 bionic `libarc` / `libarc-freetype`）
- **SDL2** (Zlib License) — Sam Lantinga 与 SDL 贡献者（静态链接进自研 `vml` 驱动所在的 `libsdl-arc.so`）
- **SoLoud** (Zlib License) — Jari Komppa 等（由 Arc `libarc` 内嵌用于音频）
- **FreeType** (FTL / GPLv2 双许可) — FreeType 团队（Arc `libarc-freetype`）
- **OpenJDK** (GPL-2.0 with Classpath Exception) — Oracle / OpenJDK 社区（作为独立运行时按需下载，不打入 APK）
- **xz-java (`org.tukaani:xz`)** (0BSD / Public Domain) — Lasse Collin 等
- **Jetpack Compose / AndroidX / Kotlin** (Apache-2.0) — Google / JetBrains

---

## 参与与署名

- 项目作者：**Veibai**（GitHub: [@Veibai217](https://github.com/Veibai217/)）
- 初始版本工程实现、原生画面桥接与文档署名：**WorkBuddy AI (Kimi)**

欢迎通过 Issues 提交问题与建议。提交 Issue 时附带「日志诊断」页导出的日志文件能大幅加快定位速度！
