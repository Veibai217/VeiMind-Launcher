package io.github.veibai.vml.runtime

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.File

/**
 * Cross-process running-game marker stored on disk (SharedPreferences is not reliable across
 * isolated processes on modern Android). Liveness is verified via Linux `/proc/<pid>`.
 *
 * On process disappearance it cross-checks three sources of truth:
 *  1) Android ApplicationExitInfo (LMK/OOM vs native signal + tombstone trace vs normal exit 0).
 *  2) In-JVM VmlExitDiagnostics direct-to-disk files (System.exit caller trace, uncaught exception).
 *  3) Mindustry's own CrashHandler files (.local/share/Mindustry/crash_*.txt).
 */
object RunningGameTracker {
    private fun file(context: Context) = File(context.filesDir, "running_game.json")

    data class UncleanExit(
        val instanceId: String,
        val dataDir: String,
        val pid: Int,
        val startedAt: Long,
        val endedAtApprox: Long
    )

    @Volatile private var lastReport: UncleanExit? = null

    fun markRunning(context: Context, instanceId: String, pid: Int = android.os.Process.myPid(), dataDir: String = "") {
        runCatching {
            file(context).writeText(
                JSONObject()
                    .put("instanceId", instanceId)
                    .put("pid", pid)
                    .put("dataDir", dataDir)
                    .put("since", System.currentTimeMillis())
                    .toString()
            )
        }
    }

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    fun currentRunningInstanceId(context: Context): String? {
        val f = file(context)
        if (!f.isFile) return null
        return runCatching {
            val obj = JSONObject(f.readText())
            val pid = obj.optInt("pid", -1)
            val id = obj.optString("instanceId", "")
            if (pid <= 0 || !isPidAlive(pid)) {
                f.delete()
                null
            } else {
                id.ifBlank { null }
            }
        }.getOrNull()
    }

    fun checkAndConsumeUncleanExit(context: Context): UncleanExit? {
        lastReport?.let { return it }
        val f = file(context)
        if (!f.isFile) return null
        return runCatching {
            val obj = JSONObject(f.readText())
            val pid = obj.optInt("pid", -1)
            val since = obj.optLong("since", 0L)
            if (pid <= 0 || isPidAlive(pid)) return null

            f.delete()
            val now = System.currentTimeMillis()
            if (since > 0L && now - since > 2L * 24L * 3600L * 1000L) return null

            val dataDirPath = obj.optString("dataDir", "")
            val result = analyzeAndPersist(context, pid, since, now, dataDirPath)
            if (result?.isNormalExit == true) {
                lastReport = null
                return null
            }

            UncleanExit(
                instanceId = obj.optString("instanceId", ""),
                dataDir = dataDirPath,
                pid = pid,
                startedAt = since,
                endedAtApprox = now
            ).also { lastReport = it }
        }.getOrNull()
    }

    fun peekUncleanExit(context: Context): UncleanExit? {
        if (lastReport != null) return lastReport
        return checkAndConsumeUncleanExit(context)
    }

    fun clearLastReport() { lastReport = null }

    private fun queryOsExit(context: Context, pid: Int, sinceMs: Long, nowMs: Long): ExitAnalyzer.OsExitRecord? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val am = context.getSystemService(ActivityManager::class.java) ?: return null
            val records = am.getHistoricalProcessExitReasons(context.packageName, 0, 40)
            val match = records.filter { info ->
                val timeOk = info.timestamp >= sinceMs - 15_000L && info.timestamp <= nowMs + 120_000L
                val pidOk = info.pid == pid
                val procOk = info.processName == context.packageName + ":game"
                (pidOk && timeOk) || (procOk && info.timestamp >= nowMs - 120_000L)
            }.maxByOrNull { info -> if (info.pid == pid) info.timestamp + 10_000_000L else info.timestamp }

            if (match != null) {
                val trace = runCatching {
                    match.traceInputStream?.use { input ->
                        val buf = ByteArray(4096)
                        val out = java.io.ByteArrayOutputStream()
                        while (out.size() < 32 * 1024) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }.orEmpty()
                }.getOrDefault("")
                ExitAnalyzer.OsExitRecord(
                    reason = match.reason,
                    status = match.status,
                    description = match.description.orEmpty(),
                    rssMb = if (match.rss > 0) match.rss / (1024L * 1024L) else match.pss / 1024L,
                    traceText = trace
                )
            } else null
        }.getOrNull()
    }

    private fun readFreshFile(dir: File, relative: String, sinceMs: Long, maxChars: Int): String {
        val f = File(dir, relative)
        if (!f.isFile || f.lastModified() < sinceMs - 20_000L) return ""
        return ExitAnalyzer.readFileCapped(f, maxChars)
    }

    private fun parseHeapFromVmLog(dataDir: File): Int? {
        val f = File(dataDir, "vm_stdout.log")
        if (!f.isFile) return null
        return runCatching {
            val text = f.readText().takeLast(80_000)
            Regex("""-Xmx(\d+)m""").findAll(text).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
        }.getOrNull()
    }

    private fun analysisFile(crashDir: File) = File(crashDir, "vml-exit-analysis.txt")

    private fun analyzeAndPersist(context: Context, pid: Int, sinceMs: Long, nowMs: Long, dataDirPath: String): ExitAnalyzer.Classification? {
        if (dataDirPath.isBlank()) return null
        return runCatching {
            val dataDir = File(dataDirPath)
            val crashDir = File(dataDir, "crashes").apply { mkdirs() }

            val jvmExitText = readFreshFile(dataDir, "crashes/vml-jvm-exit.txt", sinceMs, 40_000)
            val jvmExitCode = Regex("""System\.exit\((\d+)\)""").find(jvmExitText)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""code=(\d+)""").find(jvmExitText)?.groupValues?.get(1)?.toIntOrNull()
            val hookText = readFreshFile(dataDir, "crashes/vml-shutdown-hook.txt", sinceMs, 20_000)
            val hasShutdownHook = hookText.isNotBlank()
            val artCrashText = readFreshFile(dataDir, "crashes/vml-art-crash.txt", sinceMs, 32_000)
            val uncaughtText = readFreshFile(dataDir, "crashes/vml-uncaught-latest.txt", sinceMs, 32_000)
                .ifBlank { readFreshFile(dataDir, "crashes/vml-bootstrap-crash.txt", sinceMs, 32_000) }
            val mindCrashFile = ExitAnalyzer.findLatestMindustryCrashFile(dataDir, sinceMs)
            val mindCrashText = ExitAnalyzer.readFileCapped(mindCrashFile, 48_000)

            val osExit = queryOsExit(context, pid, sinceMs, nowMs)
            val heapMb = parseHeapFromVmLog(dataDir)
            val memInfo = ActivityManager.MemoryInfo()
            runCatching { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memInfo) }
            val availMb = memInfo.availMem / (1024L * 1024L)

            val result = ExitAnalyzer.classify(
                osExit = osExit,
                jvmExitCode = jvmExitCode,
                jvmExitText = jvmExitText,
                hasShutdownHook = hasShutdownHook,
                mindustryCrashText = mindCrashText,
                uncaughtText = uncaughtText,
                requestedHeapMb = heapMb,
                effectiveHeapMb = heapMb,
                availRamMb = availMb,
                artCrashText = artCrashText
            )

            val analysisBody = buildString {
                appendLine("KIND=${result.kind.name}")
                appendLine(result.fullReport())
                appendLine("Session startedAt=$sinceMs, detectedEndedAt=$nowMs, pid=$pid, JVM Xmx=${heapMb}MB, deviceAvailRam=${availMb}MB")
            }
            analysisFile(crashDir).writeText(analysisBody)
            result
        }.getOrNull()
    }

    /**
     * Reads a comprehensive diagnostic report. Root-cause analysis and Java crash stack traces
     * are placed FIRST so both the launcher notification card and Logs page show the cause immediately.
     */
    fun buildCrashReportFromDisk(dataDirPath: String): String {
        val sb = StringBuilder()
        if (dataDirPath.isBlank()) return "No data directory recorded for the crashed session."
        val dataDir = File(dataDirPath)
        val now = System.currentTimeMillis()

        val analysisFile = analysisFile(File(dataDir, "crashes"))
        if (analysisFile.isFile) {
            val raw = ExitAnalyzer.readFileCapped(analysisFile, 16_000).lines()
                .filterNot { it.startsWith("KIND=") }.joinToString("\n").trim()
            if (raw.isNotBlank()) sb.appendLine(raw + "\n")
        }

        sb.appendLine("Data directory: ${dataDir.absolutePath}")
        val effHeap = parseHeapFromVmLog(dataDir)
        if (effHeap != null) sb.appendLine("JVM Max Heap (-Xmx): $effHeap MB")

        val artCrashFile = File(dataDir, "crashes/vml-art-crash.txt")
        if (artCrashFile.isFile && now - artCrashFile.lastModified() < 24L * 3600_000L) {
            sb.appendLine("\n=== Android UI Thread Crash (vml-art-crash.txt) ===")
            sb.appendLine(ExitAnalyzer.readFileCapped(artCrashFile, 16_000))
        }

        val mindCrash = ExitAnalyzer.findLatestMindustryCrashFile(dataDir, now - 12L * 3600L * 1000L)
        if (mindCrash != null) {
            sb.appendLine("\n=== Mindustry Java Crash Report (${mindCrash.name}) ===")
            sb.appendLine(ExitAnalyzer.readFileCapped(mindCrash, 18_000))
        }

        val prebuiltSummary = File(dataDir, "crashes/vml-native-crash-latest.txt")
        if (prebuiltSummary.isFile && now - prebuiltSummary.lastModified() < 24L * 3600_000L) {
            sb.appendLine("=== HotSpot Native Crash Summary ===")
            sb.appendLine(prebuiltSummary.readText().take(16_000))
        } else {
            val hsErr = dataDir.listFiles { f -> f.isFile && f.name.startsWith("hs_err_pid") && f.name.endsWith(".log") }
                ?.maxByOrNull { it.lastModified() }
            if (hsErr != null && now - hsErr.lastModified() < 24L * 3600_000L) {
                sb.appendLine("=== HotSpot Error File: ${hsErr.name} ===")
                sb.appendLine(hsErr.readLines().take(70).joinToString("\n").take(12_000))
            }
        }

        val vmLog = File(dataDir, "vm_stdout.log")
        if (vmLog.isFile) {
            sb.appendLine("\n=== vm_stdout.log (last lines) ===")
            val lines = runCatching { vmLog.readLines() }.getOrDefault(emptyList())
            sb.appendLine(lines.takeLast(100).joinToString("\n").takeLast(16_000))
        }

        val lastLogCandidates = listOf(
            File(dataDir, "last_log.txt"),
            File(dataDir, ".local/share/Mindustry/last_log.txt")
        ).filter { it.isFile }
        val lastLog = lastLogCandidates.maxByOrNull { it.lastModified() }
        if (lastLog != null && lastLog.lastModified() > now - 3600_000L) {
            sb.appendLine("\n=== Mindustry last_log.txt (last lines) ===")
            val lines = runCatching { lastLog.readLines() }.getOrDefault(emptyList())
            sb.appendLine(lines.takeLast(60).joinToString("\n").takeLast(10_000))
        }

        if (sb.length < 120) {
            sb.appendLine("No log files found in $dataDirPath. Open the Logs page to inspect instance directories.")
        }
        return sb.toString()
    }

    private fun isPidAlive(pid: Int): Boolean {
        return try {
            val procDir = File("/proc/$pid")
            if (!procDir.exists()) return false
            val cmdlineFile = File(procDir, "cmdline")
            val cmd = if (cmdlineFile.canRead()) cmdlineFile.readText().trim('\u0000').trim() else ""
            if (cmd.isNotEmpty()) cmd.contains("veibai.vml") else true
        } catch (_: Throwable) {
            true
        }
    }
}
