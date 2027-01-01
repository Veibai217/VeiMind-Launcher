package io.github.veibai.vml.core.util

import java.io.File
import java.util.zip.ZipFile

/**
 * Compatibility guard between Mindustry game JARs and VeiMind's SDL2 display bridge.
 *
 * Verified empirically against official Mindustry release JARs via static bytecode linkage
 * analysis and HotSpot -Xverify:all:
 *  - v101 and below (e.g. v58) predate arc.backend.sdl and mindustry.desktop.DesktopLauncher
 *    (they use legacy libGDX / LWJGL3 desktop GL or older non-SDL backends) -> unsupported.
 *  - v102 ~ v134 bundle early Arc APIs that mismatch the SDL bridge's field/enum/constructor
 *    references (e.g. 205 mismatches at v102, still multiple at v126) -> unsupported.
 *  - v135 and above (verified on v135, v146, v157, v160.9): zero Java linkage mismatches vs the
 *    bridge and 100% Arc JNI symbol resolution -> supported.
 */
object GameCompatibility {

    const val MIN_SUPPORTED_BUILD = 135.0

    data class Verdict(
        val supported: Boolean,
        val reason: String = ""
    )

    /**
     * Returns whether an official release tag is known to be compatible for listing/download.
     * Non-numeric tags (e.g. bleeding-edge snapshots) are not blocked at list level and instead
     * get checked by [inspectJar] once downloaded.
     */
    fun isReleaseTagSupported(tagName: String): Boolean {
        val build = VersionUtil.extractBuildNumber(tagName) ?: return true
        return build >= MIN_SUPPORTED_BUILD
    }

    /**
     * Inspects a local game JAR file (reads zip central directory only, fast & thread-safe)
     * and verifies presence of the DesktopLauncher main entry and SDL2 backend.
     */
    fun inspectJar(jar: File): Verdict {
        if (!jar.isFile) {
            return Verdict(false, "找不到游戏文件 Mindustry.jar：${jar.absolutePath}")
        }
        return try {
            ZipFile(jar).use { zf ->
                val hasDesktopMain = zf.getEntry("mindustry/desktop/DesktopLauncher.class") != null
                val hasSdlBackend = zf.getEntry("arc/backend/sdl/SdlApplication.class") != null
                when {
                    !hasDesktopMain -> Verdict(
                        false,
                        "此游戏包不含桌面主入口类 mindustry.desktop.DesktopLauncher（属于 v101 及更早的旧版引擎结构）。本启动器的画面桥接仅支持 v135 及以上版本，请到「版本下载」页选择 v135 及以上版本。"
                    )
                    !hasSdlBackend -> Verdict(
                        false,
                        "此游戏版本不含 SDL2 渲染后端（缺少 arc.backend.sdl，属于使用旧版桌面 OpenGL 引擎的早期版本）。本启动器采用 SDL2 画面桥接，仅支持 v135 及以上版本，请到「版本下载」页下载新版。"
                    )
                    else -> Verdict(true)
                }
            }
        } catch (t: Throwable) {
            Verdict(false, "读取游戏 JAR 包失败（文件可能损坏）：${t.message ?: t.javaClass.simpleName}")
        }
    }

    /**
     * Combined pre-launch check for an installed instance (local JAR structure + known tag range).
     */
    fun checkInstanceForLaunch(jar: File, tagName: String): Verdict {
        val jarVerdict = inspectJar(jar)
        if (!jarVerdict.supported) return jarVerdict
        val tagBuild = VersionUtil.extractBuildNumber(tagName)
        if (tagBuild != null && tagBuild < MIN_SUPPORTED_BUILD) {
            return Verdict(
                false,
                "版本 $tagName 使用的早期 Arc 接口与当前桥接层不兼容（实测最低兼容版本为 v135）。请前往「版本下载」页下载 v135 或更新的版本。"
            )
        }
        return Verdict(true)
    }
}
