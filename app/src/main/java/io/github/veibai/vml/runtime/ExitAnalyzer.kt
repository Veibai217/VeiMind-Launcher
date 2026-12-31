package io.github.veibai.vml.runtime

import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Pure, deterministic classification of how the isolated :game process ended.
 * Mirrors android.app.ApplicationExitInfo constants so local JVM unit tests can verify
 * rules without Android framework runtime.
 */
object ExitAnalyzer {

    const val REASON_UNKNOWN = 0
    const val REASON_EXIT_SELF = 1
    const val REASON_SIGNALED = 2
    const val REASON_LOW_MEMORY = 3
    const val REASON_CRASH = 4
    const val REASON_CRASH_NATIVE = 5
    const val REASON_ANR = 6
    const val REASON_USER_REQUESTED = 10
    const val REASON_USER_STOPPED = 11
    const val REASON_OTHER = 13
    const val REASON_FREEZER = 14

    enum class Kind {
        NORMAL_EXIT,
        JAVA_EXCEPTION,
        LOW_MEMORY_KILL,
        NATIVE_SIGNAL,
        ANR,
        OTHER_ABNORMAL
    }

    data class OsExitRecord(
        val reason: Int,
        val status: Int, // exit code or signal number when terminated by signal
        val description: String = "",
        val rssMb: Long = 0L,
        val traceText: String = ""
    )

    data class Classification(
        val kind: Kind,
        val isNormalExit: Boolean,
        val headline: String,
        val details: String
    ) {
        fun fullReport(): String = buildString {
            appendLine("=== VeiMind Exit Analysis (退出根因分析) ===")
            appendLine(headline)
            if (details.isNotBlank()) {
                appendLine(details.trim())
            }
        }
    }

    fun signalName(sig: Int): String = when (sig) {
        4 -> "SIGILL (非法指令)"
        5 -> "SIGTRAP"
        6 -> "SIGABRT (进程主动 abort/断言失败)"
        7 -> "SIGBUS (总线错误/文件映射越界)"
        8 -> "SIGFPE"
        9 -> "SIGKILL (被强制杀死)"
        11 -> "SIGSEGV (段错误/内存访问越界)"
        15 -> "SIGTERM"
        else -> "signal $sig"
    }

    /** Extracts the most meaningful exception summary line from a Mindustry crash report or stack trace. */
    fun firstExceptionLine(text: String): String? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
        for (line in lines) {
            if ((line.contains("Exception") || line.contains("Error") || line.contains("Throwable")) &&
                !line.startsWith("at ") && !line.startsWith("...") &&
                (line.contains(':') || line.contains("java.") || line.contains("mindustry.") || line.contains("arc."))) {
                return line.take(180)
            }
        }
        return lines.firstOrNull { !it.startsWith("=") }?.take(180)
    }

    fun classify(
        osExit: OsExitRecord?,
        jvmExitCode: Int?,
        jvmExitText: String?,
        hasShutdownHook: Boolean,
        mindustryCrashText: String?,
        uncaughtText: String? = null,
        requestedHeapMb: Int? = null,
        effectiveHeapMb: Int? = null,
        availRamMb: Long = 0L,
        artCrashText: String? = null
    ): Classification {
        val cleanCrash = mindustryCrashText?.takeIf { it.isNotBlank() }
        val cleanArtCrash = artCrashText?.takeIf { it.isNotBlank() }
        val cleanUncaught = uncaughtText?.takeIf { it.isNotBlank() } ?: cleanArtCrash

        // 1. Confirmed orderly exit with status 0 and no crash report -> normal exit (do not alert as crash).
        val osSaysCleanExit = osExit != null &&
            ((osExit.reason == REASON_EXIT_SELF && osExit.status == 0) ||
                osExit.reason == REASON_USER_REQUESTED || osExit.reason == REASON_USER_STOPPED)
        if ((jvmExitCode == 0 || osSaysCleanExit) && cleanCrash == null && cleanUncaught == null) {
            val codeStr = jvmExitCode?.toString() ?: osExit?.status?.toString() ?: "0"
            return Classification(
                kind = Kind.NORMAL_EXIT,
                isNormalExit = true,
                headline = "游戏进程已正常退出（exit code = $codeStr），非崩溃。",
                details = jvmExitText.orEmpty()
            )
        }

        // 2. Java exception evidence (Mindustry's own crash report file, uncaught handler dump, or non-zero System.exit).
        val nonZeroJvmExit = jvmExitCode != null && jvmExitCode != 0
        if (cleanCrash != null || cleanUncaught != null || nonZeroJvmExit) {
            val primaryTrace = cleanCrash ?: cleanUncaught ?: jvmExitText.orEmpty()
            val excLine = firstExceptionLine(primaryTrace)
            val headline = when {
                cleanArtCrash != null && excLine != null ->
                    "启动器悬浮界面（Android 界面线程）发生异常导致进程退出：$excLine"
                excLine != null && (excLine.contains("Exception") || excLine.contains("Error")) ->
                    "Java 异常导致游戏退出：$excLine"
                nonZeroJvmExit ->
                    "游戏内部调用了 System.exit($jvmExitCode) 主动结束进程（调用栈见下方，常见于崩溃处理器、模组重载或错误弹窗）。"
                else -> "游戏内部捕获到 Java 异常并结束进程（异常栈见下方）。"
            }
            val details = buildString {
                if (nonZeroJvmExit || (!jvmExitText.isNullOrBlank() && cleanCrash != null)) {
                    appendLine("--- System.exit caller trace ---")
                    appendLine(jvmExitText!!.take(8_000))
                    appendLine()
                }
                if (cleanCrash != null) {
                    appendLine("--- Mindustry crash report ---")
                    appendLine(cleanCrash.take(24_000))
                    appendLine()
                }
                if (cleanUncaught != null && cleanCrash == null) {
                    appendLine("--- Uncaught thread exception ---")
                    appendLine(cleanUncaught.take(16_000))
                    appendLine()
                }
                if (osExit != null) appendLine(osSummaryLine(osExit))
            }
            return Classification(
                kind = Kind.JAVA_EXCEPTION,
                isNormalExit = false,
                headline = headline,
                details = details
            )
        }

        // 3. Process died WITHOUT orderly JVM exit records (SIGKILL / native signal / ANR / external kill).
        if (osExit != null) {
            val isLmk = osExit.reason == REASON_LOW_MEMORY ||
                (osExit.reason == REASON_SIGNALED && osExit.status == 9)
            if (isLmk) {
                val heapInfo = buildString {
                    val eff = effectiveHeapMb
                    val req = requestedHeapMb
                    if (eff != null && req != null && req > eff) {
                        append("实例申请内存 ${req}MB（本次已安全限制为 ${eff}MB）")
                    } else if (eff != null) {
                        append("本次 JVM 最大堆 (-Xmx) = ${eff}MB")
                    } else if (req != null) {
                        append("实例设置内存 (-Xmx) = ${req}MB")
                    }
                }
                val headline = "被系统低内存回收机制（LMK / cgroup OOM）以 SIGKILL 强制杀掉进程，因此没有任何 Java 报错栈。"
                val details = buildString {
                    appendLine("判定依据：系统退出记录 reason=${osExit.reason}（低内存回收或 SIGKILL 信号），进程退出信号 status=${osExit.status}" +
                        (if (osExit.rssMb > 0) "，被杀前内存占用 RSS 约 ${osExit.rssMb} MB" else "") + "。")
                    appendLine("$heapInfo；当前手机系统剩余可用内存约 ${availRamMb}MB。")
                    appendLine("注意：Mindustry 日志中的 \"[RAM] Available: 3.2 GB\" 显示的是 JVM 最大堆上限 (-Xmx)，不是手机剩余内存。")
                    appendLine("处理建议：将实例「内存」设置为 1024~1536 MB（1G~1.5G）后重试，避免 2G/3G/4G 堆加上原生纹理显存耗尽物理内存。")
                    if (osExit.description.isNotBlank()) appendLine("系统描述：${osExit.description}")
                    if (osExit.traceText.isNotBlank()) appendLine(osExit.traceText.take(16_000))
                }
                return Classification(Kind.LOW_MEMORY_KILL, false, headline, details)
            }

            when (osExit.reason) {
                REASON_CRASH_NATIVE, REASON_SIGNALED -> {
                    val sigName = if (osExit.status > 0) signalName(osExit.status) else "未知信号"
                    val headline = "原生层崩溃 / 信号终止（非 Java 层异常）：signal=${osExit.status} $sigName"
                    val details = buildString {
                        appendLine(osSummaryLine(osExit))
                        if (osExit.description.isNotBlank()) appendLine("系统描述：${osExit.description}")
                        if (osExit.traceText.isNotBlank()) {
                            appendLine("--- Android Tombstone / 原生崩溃调用栈 (ApplicationExitInfo) ---")
                            appendLine(osExit.traceText.take(24_000))
                        } else {
                            appendLine("系统未提供 tombstone 文本；请结合 LogHound/logcat 中 tag=DEBUG / libc 的崩溃记录排查。")
                        }
                    }
                    return Classification(Kind.NATIVE_SIGNAL, false, headline, details)
                }
                REASON_ANR -> {
                    return Classification(
                        Kind.ANR,
                        false,
                        "Android 主线程无响应（ANR）被系统终止（ART 界面线程卡住，而非 JVM 内部退出）。",
                        osSummaryLine(osExit) + "\n" + osExit.traceText.take(20_000)
                    )
                }
                REASON_CRASH -> {
                    return Classification(
                        Kind.JAVA_EXCEPTION,
                        false,
                        "Android 运行时（ART）Java 层崩溃退出。",
                        osSummaryLine(osExit) + "\n" + osExit.traceText.take(20_000)
                    )
                }
            }
        }

        // 4. Fallback when system exit info is unavailable (already evicted or API < 30).
        val fallbackHeadline = when {
            hasShutdownHook -> "JVM 执行了正常关闭流程后退出（未收到非零退出码，可能是主动退出或窗口关闭）。"
            nonZeroJvmExit -> "JVM 以退出码 $jvmExitCode 退出。"
            else -> "游戏进程消失，且未产生 JVM 正常退出记录（疑似被外部杀死、原生崩溃或内存回收）。"
        }
        return Classification(
            kind = if (hasShutdownHook) Kind.NORMAL_EXIT else Kind.OTHER_ABNORMAL,
            isNormalExit = hasShutdownHook,
            headline = fallbackHeadline,
            details = listOfNotNull(
                jvmExitText?.takeIf { it.isNotBlank() }?.take(12_000),
                osExit?.let { osSummaryLine(it) }
            ).joinToString("\n")
        )
    }

    private fun osSummaryLine(os: OsExitRecord): String =
        "Android ApplicationExitInfo: reason=${os.reason}, status=${os.status}, rss=${os.rssMb}MB, timestamp desc=${os.description}"

    /**
     * Finds Mindustry's own crash report files written by CrashHandler (e.g.
     * `<dataDir>/.local/share/Mindustry/crash_12_31_2026_23_30_00.txt`) or crash-report-*.txt.
     * Only returns files modified after [sinceMs] (minus a small clock skew allowance).
     */
    fun findLatestMindustryCrashFile(dataDir: File, sinceMs: Long): File? {
        val dirs = listOf(
            File(dataDir, ".local/share/Mindustry"),
            File(dataDir, ".local/share/Mindustry/crashes"),
            File(dataDir, "crashes"),
            dataDir
        )
        val minMtime = sinceMs - 20_000L
        var best: File? = null
        for (dir in dirs) {
            val files = dir.listFiles() ?: continue
            for (f in files) {
                if (!f.isFile || !f.name.endsWith(".txt", ignoreCase = true)) continue
                val n = f.name.lowercase()
                if (n.startsWith("vml-")) continue
                val matches = n.startsWith("crash_") || n.startsWith("crash-report") || n.startsWith("crash-")
                if (matches && f.lastModified() >= minMtime) {
                    if (best == null || f.lastModified() > best!!.lastModified()) best = f
                }
            }
        }
        return best
    }

    fun readFileCapped(file: File?, maxChars: Int): String {
        if (file == null || !file.isFile) return ""
        return runCatching {
            val bytes = file.readBytes()
            val s = String(bytes, StandardCharsets.UTF_8)
            if (s.length > maxChars) {
                val head = maxChars * 2 / 3
                val tail = maxChars / 3
                s.substring(0, head) + "\n...(中间省略)...\n" + s.substring(s.length - tail)
            } else s
        }.getOrDefault("")
    }
}
