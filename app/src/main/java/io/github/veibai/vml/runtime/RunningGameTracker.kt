package io.github.veibai.vml.runtime

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Cross-process running-game marker stored on disk (SharedPreferences is not reliable across
 * isolated processes on modern Android). Liveness is verified via Linux `/proc/<pid>`.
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

    /** Returns the instanceId currently running, or null if no game process is alive. */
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

    /**
     * One-shot check for a game process that vanished without clearing its marker.
     * Also caches the latest result so LogsScreen can render a crash summary card.
     */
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
            UncleanExit(
                instanceId = obj.optString("instanceId", ""),
                dataDir = obj.optString("dataDir", ""),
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

    /**
     * Reads HotSpot hs_err_pid*.log summary and/or vm_stdout.log tail for an uncleanly killed game.
     */
    fun buildCrashReportFromDisk(dataDirPath: String): String {
        val sb = StringBuilder()
        if (dataDirPath.isBlank()) return "No data directory recorded for the crashed session."
        val dataDir = File(dataDirPath)
        sb.appendLine("Data directory: ${dataDir.absolutePath}")

        val prebuiltSummary = File(dataDir, "crashes/vml-native-crash-latest.txt")
        if (prebuiltSummary.isFile && System.currentTimeMillis() - prebuiltSummary.lastModified() < 24L * 3600_000L) {
            sb.appendLine("=== HotSpot Native Crash Summary ===")
            sb.appendLine(prebuiltSummary.readText().take(16_000))
        } else {
            val hsErr = dataDir.listFiles { f -> f.isFile && f.name.startsWith("hs_err_pid") && f.name.endsWith(".log") }
                ?.maxByOrNull { it.lastModified() }
            if (hsErr != null) {
                sb.appendLine("=== HotSpot Error File: ${hsErr.name} ===")
                sb.appendLine(hsErr.readLines().take(70).joinToString("\n").take(12_000))
            }
        }

        val vmLog = File(dataDir, "vm_stdout.log")
        if (vmLog.isFile) {
            sb.appendLine("\n=== vm_stdout.log (last lines) ===")
            val lines = runCatching { vmLog.readLines() }.getOrDefault(emptyList())
            sb.appendLine(lines.takeLast(120).joinToString("\n").takeLast(18_000))
        }

        val lastLogCandidates = listOf(File(dataDir, "last_log.txt"), File(dataDir, ".local/share/Mindustry/last_log.txt")).filter { it.isFile }
        val lastLog = lastLogCandidates.maxByOrNull { it.lastModified() } ?: File(dataDir, "last_log.txt")
        if (lastLog.isFile && lastLog.lastModified() > System.currentTimeMillis() - 3600_000L) {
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
