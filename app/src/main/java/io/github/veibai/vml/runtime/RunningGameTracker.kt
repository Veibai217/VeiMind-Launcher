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

    fun markRunning(context: Context, instanceId: String, pid: Int = android.os.Process.myPid()) {
        runCatching {
            file(context).writeText(
                JSONObject().put("instanceId", instanceId).put("pid", pid).put("since", System.currentTimeMillis()).toString()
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
            if (pid <= 0 || !File("/proc/$pid").exists()) {
                f.delete()
                null
            } else {
                id.ifBlank { null }
            }
        }.getOrNull()
    }
}
