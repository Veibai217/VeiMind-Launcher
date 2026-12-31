package io.github.veibai.vml.core.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * In-memory ring buffer of launcher-level events for the Logs & Diagnostics page.
 * Thread-safe and observable via StateFlow.
 */
object LauncherLogBuffer {
    private const val MAX_LINES = 600
    private val lines = ArrayDeque<String>()
    private val lock = Any()
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT)

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    fun log(level: String, tag: String, message: String) {
        val entry = "${fmt.format(Date())} $level/$tag: $message"
        synchronized(lock) {
            lines.addLast(entry)
            while (lines.size > MAX_LINES) lines.removeFirst()
            _logs.value = lines.toList()
        }
    }

    fun i(tag: String, message: String) = log("I", tag, message)
    fun w(tag: String, message: String) = log("W", tag, message)
    fun e(tag: String, message: String) = log("E", tag, message)

    fun snapshotText(): String = _logs.value.joinToString("\n")

    fun clear() {
        synchronized(lock) {
            lines.clear()
            _logs.value = emptyList()
        }
    }
}
