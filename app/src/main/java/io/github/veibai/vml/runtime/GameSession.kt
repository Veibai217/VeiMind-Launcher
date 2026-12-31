package io.github.veibai.vml.runtime

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.view.Surface
import androidx.core.content.getSystemService
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.VersionUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Owns the lifecycle of one embedded-JVM Mindustry session inside the isolated :game process.
 *
 * Communicates with GameActivity on Android's main thread via a Handler for all UI,
 * IME, clipboard and Intent operations. Logs and status flows use StateFlow so Compose
 * HUD overlays update reactively.
 */
class GameSession(private val activity: GameActivity) {

    companion object {
        const val EXTRA_INSTANCE_ID = "instance_id"
        const val EXTRA_INSTANCE_NAME = "instance_name"
        const val EXTRA_JAR_PATH = "jar_path"
        const val EXTRA_BRIDGE_JAR = "bridge_jar"
        const val EXTRA_DATA_DIR = "data_dir"
        const val EXTRA_TMP_DIR = "tmp_dir"
        const val EXTRA_JRE_HOME = "jre_home"
        const val EXTRA_LIBJVM_PATH = "libjvm_path"
        const val EXTRA_NATIVE_DIR = "native_dir"
        const val EXTRA_MIN_HEAP_MB = "min_heap_mb"
        const val EXTRA_MAX_HEAP_MB = "max_heap_mb"
        const val EXTRA_JVM_ARGS = "jvm_args"
        const val EXTRA_GAME_ARGS = "game_args"
        const val EXTRA_DISABLE_AUDIO = "disable_audio"
        const val EXTRA_USE_MOBILE_UI = "use_mobile_ui"

        private const val LOG_FLUSH_INTERVAL_MS = 180L
        private const val MAX_RAW_LOG_CHARS = 160_000
        private const val MAX_RAW_LOG_KEEP = 120_000
        private const val MAX_CLEAN_LOG_CHARS = 120_000
        private const val MAX_CLEAN_LOG_KEEP = 90_000

        private const val LOADED_SIGNAL_DELAY_MS = 1200L
        private const val DESKTOP_MAIN_FALLBACK_DELAY_MS = 7500L
        private const val ABSOLUTE_BOOT_TIMEOUT_MS = 28_000L

        /** Splits command-line argument strings preserving quoted segments ("..." or '...'). */
        fun splitArgsPreservingQuotes(raw: String?): List<String> =
            io.github.veibai.vml.core.util.CommandLine.splitArgsPreservingQuotes(raw)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val appContext = activity.applicationContext
    private val startTimeMs = System.currentTimeMillis()
    private val clockFormat = SimpleDateFormat("HH:mm:ss", Locale.ROOT)

    private val _logs = MutableStateFlow("")
    val logs: StateFlow<String> = _logs.asStateFlow()

    private val _statusText = MutableStateFlow(activity.getString(R.string.game_hud_booting))
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _booting = MutableStateFlow(true)
    val booting: StateFlow<Boolean> = _booting.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    @Volatile private var lastJvmExitCode: Int? = null

    private val _crashReport = MutableStateFlow<String?>(null)
    val crashReport: StateFlow<String?> = _crashReport.asStateFlow()

    private val _cardOpen = MutableStateFlow(true)
    val cardOpen: StateFlow<Boolean> = _cardOpen.asStateFlow()

    private val _tailLogs = MutableStateFlow("")
    val tailLogs: StateFlow<String> = _tailLogs.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    fun setCardOpen(open: Boolean) { _cardOpen.value = open }

    fun toggleCard() { _cardOpen.value = !_cardOpen.value }

    private var sessionCreated = false
    private var jvmLaunchTriggered = false
    private var surfaceReady = false
    private var currentSurface: Surface? = null
    var surfacePixelWidth: Int = 1280
        private set
    var surfacePixelHeight: Int = 720
        private set

    private val logBuffer = StringBuilder() // Raw logs preserved for diagnostic files
    private val cleanLogBuffer = StringBuilder() // ANSI-stripped logs for UI display & copy
    private val recentCleanLines = ArrayDeque<String>()
    private val logLock = Any()

    @Volatile private var destroyed = false
    private var logFlushScheduled = false
    private var lastLogFlushMs = 0L

    // Boot completion scheduling (all touched on Android main thread only)
    private var bootFinishGeneration = 0
    private var scheduledBootFinishAtMs = Long.MAX_VALUE

    private val logFlushRunnable = Runnable {
        if (destroyed) return@Runnable
        synchronized(logLock) {
            logFlushScheduled = false
            lastLogFlushMs = System.currentTimeMillis()
            _logs.value = cleanLogBuffer.toString()
            _tailLogs.value = recentCleanLines.joinToString("\n")
        }
    }

    private fun scheduleLogFlush() {
        if (destroyed) return
        synchronized(logLock) {
            if (logFlushScheduled) return
            logFlushScheduled = true
            val elapsed = System.currentTimeMillis() - lastLogFlushMs
            val delay = if (elapsed >= LOG_FLUSH_INTERVAL_MS) 0L else LOG_FLUSH_INTERVAL_MS - elapsed
            mainHandler.postDelayed(logFlushRunnable, delay)
        }
    }

    private fun ingestLogText(raw: String) {
        val cleaned = LogTextSanitizer.clean(raw)
        synchronized(logLock) {
            logBuffer.append(raw)
            if (logBuffer.length > MAX_RAW_LOG_CHARS) {
                logBuffer.delete(0, logBuffer.length - MAX_RAW_LOG_KEEP)
            }
            cleanLogBuffer.append(cleaned)
            if (cleanLogBuffer.length > MAX_CLEAN_LOG_CHARS) {
                cleanLogBuffer.delete(0, cleanLogBuffer.length - MAX_CLEAN_LOG_KEEP)
            }
            for (line in cleaned.split('\n')) {
                val trimmedLine = line.trimEnd('\r')
                if (trimmedLine.isNotBlank()) {
                    recentCleanLines.addLast(trimmedLine)
                    while (recentCleanLines.size > 4) recentCleanLines.removeFirst()
                }
            }
        }
        scheduleLogFlush()
        val looksLoaded = raw.contains("Total time to load", ignoreCase = true) ||
            raw.contains("community servers", ignoreCase = true)
        if (looksLoaded) {
            mainHandler.post { onLoadCompleteSignalDetected() }
        }
    }

    private val listener = object : GameVmListener {
        override fun onLog(line: String) {
            ingestLogText(line)
        }

        override fun onEvent(type: String, message: String) {
            mainHandler.post { handleBridgeEvent(type, message) }
        }
    }

    fun initBridgeAndSurfaceReadyWait(): String? {
        if (!NativeVmBridge.isNativeLibraryLoaded) {
            val err = "libvmlrunner.so failed to load: ${NativeVmBridge.nativeLibraryLoadError}"
            _lastError.value = err
            return err
        }

        val dataDir = activity.intent.getStringExtra(EXTRA_DATA_DIR).orEmpty()
        File(dataDir).mkdirs()
        // Remove stale per-session exit diagnostics from previous runs so analysis never reads old files
        listOf(
            "crashes/vml-jvm-exit.txt", "crashes/vml-shutdown-hook.txt", "crashes/vml-exit-analysis.txt",
            "crashes/vml-uncaught-latest.txt", "crashes/vml-bootstrap-crash.txt", "crashes/vml-mindustry-crash-latest.txt",
            "crashes/vml-art-crash.txt"
        ).forEach { runCatching { File(dataDir, it).delete() } }
        RunningGameTracker.clearLastReport()
        RunningGameTracker.markRunning(appContext, activity.intent.getStringExtra(EXTRA_INSTANCE_ID).orEmpty(), Process.myPid(), dataDir)
        appendLogLocal("[VeiMind] Launch session created at ${clockFormat.format(Date())}, dataDir=$dataDir")

        NativeVmBridge.nativeSetListener(listener)
        val arr = NativeVmBridge.nativeCreateSession(dataDir)
        if (arr == null || arr.size < 3) {
            val err = "nativeCreateSession failed (mmap or socketpair error)"
            _lastError.value = err
            return err
        }
        sessionCreated = true

        // Fallback start timer: start JVM even if surface callback was delayed
        mainHandler.postDelayed({ startJvmIfReady() }, 1600L)
        return null
    }

    fun onSurfaceAvailable(surface: Surface?, width: Int, height: Int) {
        currentSurface = surface
        if (width > 0 && height > 0) {
            surfacePixelWidth = width
            surfacePixelHeight = height
        }
        surfaceReady = surface != null
        if (sessionCreated) {
            runCatching { NativeVmBridge.nativeSetSurface(surface, surfacePixelWidth, surfacePixelHeight) }
                .onFailure { appendLogLocal("[VeiMind] nativeSetSurface error: ${it.message}") }
        }
        if (surface != null) startJvmIfReady()
    }

    private fun startJvmIfReady() {
        if (jvmLaunchTriggered || !sessionCreated || !surfaceReady) return
        jvmLaunchTriggered = true
        _running.value = true
        _booting.value = true

        val i = activity.intent
        val jreHome = i.getStringExtra(EXTRA_JRE_HOME).orEmpty()
        val libJvm = i.getStringExtra(EXTRA_LIBJVM_PATH).orEmpty()
        val jarPath = i.getStringExtra(EXTRA_JAR_PATH).orEmpty()
        val bridgeJar = i.getStringExtra(EXTRA_BRIDGE_JAR).orEmpty()
        val dataDir = i.getStringExtra(EXTRA_DATA_DIR).orEmpty()
        val tmpDir = i.getStringExtra(EXTRA_TMP_DIR) ?: File(dataDir, "tmp").absolutePath
        val nativeDir = i.getStringExtra(EXTRA_NATIVE_DIR).orEmpty()
        val minHeap = i.getIntExtra(EXTRA_MIN_HEAP_MB, 384)
        val maxHeap = i.getIntExtra(EXTRA_MAX_HEAP_MB, 1024)
        val customJvmArgs = i.getStringExtra(EXTRA_JVM_ARGS).orEmpty()
        val customGameArgs = i.getStringExtra(EXTRA_GAME_ARGS).orEmpty()
        val disableAudio = i.getBooleanExtra(EXTRA_DISABLE_AUDIO, false)
        val useMobileUi = i.getBooleanExtra(EXTRA_USE_MOBILE_UI, false)

        val checks = listOf(
            File(libJvm).isFile to "libjvm.so",
            File(jarPath).isFile to "Mindustry.jar",
            File(bridgeJar).isFile to "veimind-bridge.jar",
            File(nativeDir, "libsdl-arc.so").isFile to "libsdl-arc.so",
            File(nativeDir, "libarc.so").isFile to "libarc.so",
            File(nativeDir, "libarc-freetype.so").isFile to "libarc-freetype.so"
        )
        val missing = checks.filterNot { it.first }.map { it.second }
        if (missing.isNotEmpty()) {
            val msg = "Missing required files: " + missing.joinToString(", ") +
                "\n请前往启动器「运行环境」安装/修复运行环境。"
            _lastError.value = msg
            appendLogLocal("[VeiMind] $msg")
            _booting.value = false
            writeSessionFile(1, "missing_files")
            return
        }

        val memInfo = ActivityManager.MemoryInfo()
        runCatching { appContext.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memInfo) }
        val availMemMb = memInfo.availMem / (1024L * 1024L)
        val totalMemMb = memInfo.totalMem / (1024L * 1024L)
        val heapPlan = HeapSafety.plan(
            requestedMaxMb = maxHeap,
            requestedMinMb = minHeap,
            availMemMb = availMemMb,
            totalMemMb = totalMemMb
        )
        if (heapPlan.wasCapped) {
            appendLogLocal("[VeiMind] RAM safety guard: requested -Xmx${heapPlan.requestedMaxMb}m reduced to -Xmx${heapPlan.maxHeapMb}m (device availMem=${availMemMb}MB, totalMem=${totalMemMb}MB) to prevent system low-memory kill.")
        }
        appendLogLocal("[VeiMind] Heap plan: Xms=${heapPlan.minHeapMb}m, Xmx=${heapPlan.maxHeapMb}m, MaxDirectMemorySize=${heapPlan.maxDirectMb}m")

        val sysLocale = java.util.Locale.getDefault()
        val config = arrayOf(
            jreHome, libJvm, "$bridgeJar:$jarPath", dataDir, tmpDir, nativeDir,
            heapPlan.minHeapMb.toString(), heapPlan.maxHeapMb.toString(),
            sysLocale.language.ifBlank { "en" }, sysLocale.country.ifBlank { "US" }
        )

        val extraJvm = ArrayList(io.github.veibai.vml.core.util.CommandLine.sanitizeJvmArgsForJli(splitArgsPreservingQuotes(customJvmArgs)))
        extraJvm.add("-XX:MaxDirectMemorySize=${heapPlan.maxDirectMb}m")
        extraJvm.add("-Djava.security.manager=allow")
        if (disableAudio) extraJvm.add("-Dveimind.disableAudio=true")

        val gameArgs = ArrayList(splitArgsPreservingQuotes(customGameArgs))
        if (gameArgs.none { it == "-width" }) {
            gameArgs.add("-width"); gameArgs.add(surfacePixelWidth.toString())
        }
        if (gameArgs.none { it == "-height" }) {
            gameArgs.add("-height"); gameArgs.add(surfacePixelHeight.toString())
        }
        if (useMobileUi && !gameArgs.contains("-testMobile")) {
            gameArgs.add("-testMobile")
        }

        appendLogLocal("[VeiMind] Starting JVM from $jreHome")
        appendLogLocal("[VeiMind] Classpath: $bridgeJar:$jarPath")
        _statusText.value = "正在加载 OpenJDK 虚拟机…"

        val ok = runCatching { NativeVmBridge.nativeStartJvm(config, extraJvm.toTypedArray(), gameArgs.toTypedArray()) }
            .onFailure {
                _lastError.value = "nativeStartJvm threw: ${it.message}"
            }.getOrDefault(false)
        if (!ok) {
            _lastError.value = _lastError.value ?: "nativeStartJvm returned false"
            _booting.value = false
            _cardOpen.value = true
            appendLogLocal("[VeiMind] Failed to start native JVM thread")
        } else {
            // Absolute safety net: never leave a blocking boot card up forever.
            val gen = bootFinishGeneration
            mainHandler.postDelayed({
                if (gen == bootFinishGeneration && _booting.value && _lastError.value == null && _running.value) {
                    finishBootingNow()
                }
            }, ABSOLUTE_BOOT_TIMEOUT_MS)
        }
    }

    private fun onLoadCompleteSignalDetected() {
        if (_booting.value && _lastError.value == null) {
            scheduleFinishBooting(LOADED_SIGNAL_DELAY_MS)
        }
    }

    private fun scheduleFinishBooting(delayMs: Long) {
        if (!_booting.value || _lastError.value != null) return
        val now = System.currentTimeMillis()
        if (scheduledBootFinishAtMs <= now + delayMs) return // Already scheduled sooner
        scheduledBootFinishAtMs = now + delayMs
        val gen = ++bootFinishGeneration
        mainHandler.postDelayed({
            if (gen == bootFinishGeneration && _booting.value && _lastError.value == null) {
                finishBootingNow()
            }
        }, delayMs)
    }

    private fun cancelScheduledBootFinish() {
        bootFinishGeneration++
        scheduledBootFinishAtMs = Long.MAX_VALUE
    }

    private fun finishBootingNow() {
        if (!_booting.value) return
        cancelScheduledBootFinish()
        _booting.value = false
        if (_lastError.value == null && _crashReport.value == null) {
            // Automatically fold into the tiny floating bubble once the game is up.
            _cardOpen.value = false
            appendLogLocal("[VeiMind] Game entered main UI; overlay folded to floating bubble.")
        }
    }

    private fun handleBridgeEvent(type: String, message: String) {
        appendLogLocal("[Bridge:$type] $message")
        when (type) {
            "jvm_starting" -> _statusText.value = "正在加载 OpenJDK 运行时…"
            "jvm_created" -> _statusText.value = "JVM 已创建，正在加载原生桥接库…"
            "game_starting" -> {
                _statusText.value = "正在进入 Mindustry 主程序…"
                scheduleFinishBooting(DESKTOP_MAIN_FALLBACK_DELAY_MS)
            }
            "status" -> {
                when {
                    message.startsWith("[VML-JVM-CRASH]") -> {
                        val body = message.removePrefix("[VML-JVM-CRASH]").trim()
                        cancelScheduledBootFinish()
                        appendLogLocal("[VeiMind] Java exception reported by in-JVM recorder:\n$body")
                        val excLine = ExitAnalyzer.firstExceptionLine(body) ?: "Java runtime exception"
                        _lastError.value = "Java 异常：$excLine"
                        _crashReport.value = body
                        _booting.value = false
                        _cardOpen.value = true
                    }
                    message.startsWith("[VML-JVM-EXIT]") -> {
                        val body = message.removePrefix("[VML-JVM-EXIT]").trim()
                        appendLogLocal("[VeiMind] System.exit intercepted by recorder:\n$body")
                        val code = Regex("""code=(\d+)""").find(body)?.groupValues?.get(1)?.toIntOrNull()
                        lastJvmExitCode = code
                        if (code != null && code != 0) {
                            cancelScheduledBootFinish()
                            _lastError.value = "游戏请求退出（exit code = $code），正在收集退出原因与调用栈…"
                            _booting.value = false
                        }
                    }
                    else -> {
                        _statusText.value = message
                        if (message.contains("主程序") || message.contains("DesktopLauncher", ignoreCase = true)) {
                            scheduleFinishBooting(DESKTOP_MAIN_FALLBACK_DELAY_MS)
                        }
                    }
                }
            }
            "openUrl" -> {
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(message)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { appendLogLocal("[VeiMind] Cannot open URL: $message") }
            }
            "openFolder" -> {
                _statusText.value = "数据目录: $message"
                runCatching {
                    val cm = appContext.getSystemService<ClipboardManager>()
                    cm?.setPrimaryClip(ClipData.newPlainText("Mindustry folder", message))
                }
            }
            "imeShow" -> activity.showSoftKeyboard()
            "imeHide" -> activity.hideSoftKeyboard()
            "setClipboard" -> {
                runCatching {
                    appContext.getSystemService<ClipboardManager>()?.setPrimaryClip(ClipData.newPlainText("Mindustry", message))
                }
            }
            "error" -> {
                cancelScheduledBootFinish()
                _lastError.value = message
                _booting.value = false
                _cardOpen.value = true
            }
            "crashDetail" -> {
                cancelScheduledBootFinish()
                _crashReport.value = message
                _booting.value = false
                _cardOpen.value = true
            }
            "exiting" -> {
                appendLogLocal("[VeiMind] Graceful exit initiated by game…")
            }
            "exit" -> {
                val code = message.toIntOrNull() ?: 0
                onSessionFinished(code)
            }
        }
    }

    private fun onSessionFinished(exitCode: Int) {
        _running.value = false
        _booting.value = false
        val hasError = exitCode != 0 || _lastError.value != null || _crashReport.value != null
        writeSessionFile(exitCode, if (hasError) "game_exited_with_error" else null)
        RunningGameTracker.clear(appContext)

        if (!hasError) {
            appendLogLocal("[VeiMind] Session ended cleanly (exitCode=0)")
            mainHandler.postDelayed({
                activity.finish()
                mainHandler.postDelayed({ Process.killProcess(Process.myPid()) }, 400)
            }, 400)
        } else {
            cancelScheduledBootFinish()
            appendLogLocal("[VeiMind] Session ended abnormally with exitCode=$exitCode. Diagnostic report saved.")
            _lastError.value = (_lastError.value ?: "Mindustry 异常退出 (exit code = $exitCode)") +
                "\n已生成完整诊断报告（见下方复制按钮），请发送给开发者排查。"
            _cardOpen.value = true
        }
    }

    fun requestGracefulQuit() {
        if (sessionCreated) {
            runCatching { NativeVmBridge.nativeRequestQuit() }
            appendLogLocal("[VeiMind] Sent graceful quit request to game")
        } else {
            forceStopProcess()
        }
    }

    fun forceStopProcess() {
        writeSessionFile(-9, "force_stopped_by_user")
        RunningGameTracker.clear(appContext)
        runCatching { NativeVmBridge.nativeSetListener(null) }
        runCatching { NativeVmBridge.nativeDestroySession() }
        activity.finishAndRemoveTask()
        mainHandler.postDelayed({ Process.killProcess(Process.myPid()) }, 150)
    }

    fun onPauseLifecycle() {
        if (sessionCreated) runCatching { NativeVmBridge.nativeSetPaused(true) }
    }

    fun onResumeLifecycle() {
        if (sessionCreated) runCatching { NativeVmBridge.nativeSetPaused(false) }
    }

    fun onDestroySession() {
        destroyed = true
        if (sessionCreated) runCatching { NativeVmBridge.nativeDestroySession() }
        mainHandler.removeCallbacksAndMessages(null)
    }

    fun buildDiagnosticReport(instanceName: String): String = buildString {
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} Android ${Build.VERSION.RELEASE} (${Build.SUPPORTED_ABIS.joinToString()})")
        appendLine("App version: ${io.github.veibai.vml.BuildConfig.VERSION_NAME}")
        appendLine("Instance: $instanceName")
        appendLine("Status: ${_statusText.value}")
        _lastError.value?.let { appendLine("Error: $it") }
        _crashReport.value?.takeIf { it.isNotBlank() }?.let {
            appendLine("--- HotSpot Crash Report (hs_err / vm_stdout) ---")
            appendLine(it)
        }
        appendLine("--- Full session logs ---")
        val snap = synchronized(logLock) { cleanLogBuffer.toString() }
        append(snap)
    }

    /** Reads/writes a small file in dataDir for cross-process playtime & crash diagnostics. */
    private fun writeSessionFile(exitCode: Int, reason: String?) {
        try {
            val dataDir = activity.intent.getStringExtra(EXTRA_DATA_DIR).orEmpty()
            val instanceId = activity.intent.getStringExtra(EXTRA_INSTANCE_ID).orEmpty()
            if (dataDir.isBlank()) return
            val durationSec = ((System.currentTimeMillis() - startTimeMs) / 1000L).coerceAtLeast(1L)
            val obj = org.json.JSONObject()
                .put("instanceId", instanceId)
                .put("exitCode", exitCode)
                .put("startedAt", startTimeMs)
                .put("endedAt", System.currentTimeMillis())
                .put("durationSeconds", durationSec)
                .put("reason", reason ?: "")
            File(dataDir, "veimind-last-session.json").writeText(obj.toString())

            if (exitCode != 0 || reason != null) {
                val crashDir = File(dataDir, "crashes").apply { mkdirs() }
                val logSnap = synchronized(logLock) { logBuffer.toString().takeLast(90_000) }
                val diag = buildString {
                    appendLine("VeiMind Launcher Diagnostic Session Report")
                    appendLine("Time: ${clockFormat.format(Date())}")
                    appendLine("Instance: $instanceId")
                    appendLine("Exit code: $exitCode (reason: $reason)")
                    appendLine("Data dir: $dataDir")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}, ${Build.SUPPORTED_ABIS.joinToString()})")
                    _crashReport.value?.let {
                        appendLine("=== HotSpot Native Crash Summary (hs_err / tail) ===")
                        appendLine(it.take(20_000))
                    }
                    appendLine("=== Captured JVM / native session logs ===")
                    appendLine(logSnap)
                    val diskReport = RunningGameTracker.buildCrashReportFromDisk(dataDir)
                    if (diskReport.length > 200) {
                        appendLine("=== On-disk log files (vm_stdout.log / last_log.txt) ===")
                        appendLine(diskReport.take(40_000))
                    }
                }
                File(crashDir, "veimind-last-crash.txt").writeText(diag)
            }
        } catch (_: Throwable) {
        }
    }

    private fun appendLogLocal(text: String) {
        val stamp = clockFormat.format(Date())
        ingestLogText("$stamp $text\n")
    }
}
