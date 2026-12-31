package io.github.veibai.vml.download

import android.content.Context
import io.github.veibai.vml.core.net.DownloadProgress
import io.github.veibai.vml.core.net.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Coroutine-based concurrent download manager.
 *
 * - Maximum 3 parallel HTTP transfers (additional tasks stay QUEUED).
 * - Downloads stream into `.part` files with HTTP Range resume + mirror fallback.
 * - Exposes live task StateFlow consumed by the Dynamic Island host UI.
 * - Keeps a foreground service alive while downloads run so Android does not kill them.
 */
class DownloadManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val transferPermits = Semaphore(3)
    private val counter = AtomicLong(1)

    private val specs = ConcurrentHashMap<String, DownloadSpec>()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val taskMap = LinkedHashMap<String, DownloadTask>()

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val lock = Any()

    fun enqueue(
        urls: List<String>,
        fileName: String,
        title: String,
        subtitle: String,
        kind: DownloadKind,
        destinationFile: File? = null,
        onPostProcess: suspend (File) -> Unit = {},
        onMainComplete: ((File) -> Unit)? = null
    ): String {
        val id = "dl_${System.currentTimeMillis()}_${counter.getAndIncrement()}"

        // Deduplicate identical active transfers to the same primary URL
        val primaryUrl = urls.firstOrNull().orEmpty()
        if (primaryUrl.isNotEmpty()) {
            val existing = specs.values.firstOrNull { spec ->
                spec.urls.firstOrNull() == primaryUrl && taskMap[spec.id]?.isActive == true
            }
            if (existing != null) return existing.id
        }

        val stagingDir = File(appContext.cacheDir, "downloads/$id").apply { mkdirs() }
        val targetFile = destinationFile ?: File(stagingDir, sanitizeName(fileName))

        val spec = DownloadSpec(
            id = id,
            kind = kind,
            title = title,
            subtitle = subtitle,
            urls = urls,
            finalFile = targetFile,
            keepDownloadedFile = destinationFile != null,
            onPostProcess = onPostProcess,
            onMainComplete = onMainComplete
        )
        specs[id] = spec
        putTask(DownloadTask(id = id, kind = kind, title = title, subtitle = subtitle, status = DownloadStatus.QUEUED))

        val job = scope.launch { runTask(spec) }
        jobs[id] = job
        ensureServiceRunning()
        return id
    }

    private suspend fun runTask(spec: DownloadSpec) {
        val job = kotlinx.coroutines.currentCoroutineContext()[Job]
        try {
            transferPermits.withPermit {
                if (job?.isActive == false) throw CancellationException("Cancelled before start")
                updateTask(spec.id) {
                    it.copy(status = DownloadStatus.RUNNING, errorMessage = null)
                }
                Http.downloadWithMirrors(
                    candidateUrls = spec.urls,
                    finalFile = spec.finalFile,
                    isCancelled = { job?.isActive != true }
                ) { prog: DownloadProgress ->
                    updateTask(spec.id) { old ->
                        old.copy(
                            status = DownloadStatus.RUNNING,
                            downloadedBytes = prog.downloadedBytes,
                            totalBytes = prog.totalBytes,
                            bytesPerSecond = prog.bytesPerSecond,
                            fraction = prog.fraction
                        )
                    }
                }
            }

            if (job?.isActive == false) throw CancellationException("Cancelled before post-process")

            updateTask(spec.id) { it.copy(status = DownloadStatus.POST_PROCESSING, fraction = 1f) }
            spec.onPostProcess(spec.finalFile)

            // Clean temporary staging file after post-process copied it to its real home
            if (!spec.keepDownloadedFile) {
                spec.finalFile.parentFile?.let { dir ->
                    runCatching { dir.deleteRecursively() }
                }
            }

            updateTask(spec.id) {
                it.copy(status = DownloadStatus.COMPLETED, fraction = 1f, stageText = "", finishedAt = System.currentTimeMillis())
            }

            spec.onMainComplete?.let { callback ->
                withContext(Dispatchers.Main.immediate) {
                    runCatching { callback(spec.finalFile) }
                }
            }
        } catch (ce: CancellationException) {
            updateTask(spec.id) { it.copy(status = DownloadStatus.CANCELLED, finishedAt = System.currentTimeMillis()) }
            throw ce
        } catch (t: Throwable) {
            updateTask(spec.id) {
                it.copy(
                    status = DownloadStatus.FAILED,
                    errorMessage = t.message ?: t.toString(),
                    finishedAt = System.currentTimeMillis()
                )
            }
        } finally {
            jobs.remove(spec.id)
            maybeStopService()
        }
    }

    fun updateStage(id: String, text: String) {
        updateTask(id) { it.copy(stageText = text) }
    }

    fun cancel(id: String) {
        jobs[id]?.cancel()
        updateTask(id) { old ->
            if (old.isActive) old.copy(status = DownloadStatus.CANCELLED, finishedAt = System.currentTimeMillis()) else old
        }
        maybeStopService()
    }

    fun retry(id: String) {
        val oldSpec = specs[id] ?: return
        val current = taskMap[id] ?: return
        if (current.isActive) return
        val freshJob = scope.launch { runTask(oldSpec) }
        jobs[id] = freshJob
        putTask(current.copy(status = DownloadStatus.QUEUED, errorMessage = null, finishedAt = 0L, fraction = 0f))
        ensureServiceRunning()
        maybeStopService()
    }

    fun dismissTask(id: String) {
        val t = taskMap[id]
        if (t != null && !t.isActive) {
            synchronized(lock) {
                taskMap.remove(id)
                _tasks.value = taskMap.values.toList().reversed()
            }
            specs.remove(id)
        }
    }

    fun dismissFinished() {
        synchronized(lock) {
            val toRemove = taskMap.values.filter { !it.isActive }.map { it.id }
            toRemove.forEach { specs.remove(it); taskMap.remove(it) }
            _tasks.value = taskMap.values.toList().reversed()
        }
    }

    private fun updateTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        synchronized(lock) {
            val cur = taskMap[id] ?: return
            taskMap[id] = transform(cur)
            _tasks.value = taskMap.values.toList().reversed()
        }
    }

    private fun putTask(task: DownloadTask) {
        synchronized(lock) {
            taskMap[task.id] = task
            _tasks.value = taskMap.values.toList().reversed()
        }
    }

    private fun ensureServiceRunning() {
        runCatching { DownloadService.start(appContext) }
    }

    private fun maybeStopService() {
        val hasActive = synchronized(lock) { taskMap.values.any { it.isActive } }
        if (!hasActive) runCatching { DownloadService.stop(appContext) }
    }

    private fun sanitizeName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "download.bin" }

    companion object {
        @Volatile private var instance: DownloadManager? = null
        fun get(context: Context): DownloadManager =
            instance ?: synchronized(this) {
                instance ?: DownloadManager(context.applicationContext).also { instance = it }
            }
    }
}
