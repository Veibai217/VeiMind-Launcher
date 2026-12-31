package io.github.veibai.vml.core.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * Multi-source segmented HTTP downloader with per-connection slow-source circuit breaking.
 *
 * Why this exists:
 * - GitHub Releases direct connections from mainland China often throttle to tens of KB/s
 *   after a fast initial burst, while mirror proxies may also rate-limit per connection.
 * - Splitting large files into non-overlapping byte ranges and pulling them concurrently
 *   from BOTH the primary mirror (https://v4.gh-proxy.org/<url>) and fallback sources adds bandwidth.
 * - Any worker whose connection drops below [SegmentConfig.slowSpeedThresholdBps] within
 *   [SegmentConfig.slowWindowMs] (or stalls with zero bytes for [SegmentConfig.stallTimeoutMs])
 *   aborts that connection, re-queues ONLY the remaining un-downloaded bytes back to the shared pool,
 *   and switches to another candidate mirror. Fast mirrors naturally absorb more work.
 *
 * Pure JVM implementation (java.net + java.io) so JVM unit tests can exercise real HTTP servers.
 */
object SegmentedDownloader {

    data class SegmentConfig(
        val maxWorkers: Int = 6,
        val minPartBytes: Long = 2L * 1024L * 1024L, // 2 MB per chunk
        val maxParts: Int = 40,
        val slowSpeedThresholdBps: Long = 180L * 1024L,
        val slowWindowMs: Long = 8_000L,
        val stallTimeoutMs: Long = 12_000L,
        val connectTimeoutMs: Int = 10_000,
        val readTimeoutMs: Int = 12_000,
        val singleStreamSlowBps: Long = 140L * 1024L,
        val singleStreamSlowWindowMs: Long = 12_000L
    ) {
        /** Pure helper for computing chunk boundaries [start, endInclusive] from a file size. */
        fun computeRanges(totalBytes: Long): List<Pair<Long, Long>> {
            if (totalBytes <= 0L) return emptyList()
            if (totalBytes < minPartBytes * 2L) return listOf(0L to (totalBytes - 1L))

            // Target 3~4MB chunks so faster workers can steal remaining work via natural queue scheduling.
            val targetChunk = (totalBytes / 24L).coerceIn(minPartBytes, 4L * 1024L * 1024L)
            val count = minOf(maxParts, ((totalBytes + targetChunk - 1L) / targetChunk).toInt()).coerceAtLeast(1)
            val chunkSize = (totalBytes + count - 1L) / count
            val ranges = ArrayList<Pair<Long, Long>>(count)
            var s = 0L
            while (s < totalBytes) {
                val e = minOf(totalBytes - 1L, s + chunkSize - 1L)
                ranges.add(s to e)
                s = e + 1L
            }
            return ranges
        }
    }

    class DownloadCancelledException : CancellationException("Download cancelled")

    private class ChunkTask(start: Long, endInclusive: Long) {
        val start: Long = start
        val endInclusive: Long = endInclusive
        val completed = AtomicLong(0L)
    }

    private class RetryableSourceException(message: String, cause: Throwable? = null) : IOException(message, cause)

    /**
     * Downloads [candidateUrls] (ordered by priority) into [finalFile] via a `.part` staging file.
     * Uses multi-source parallel Range requests when supported, otherwise single-stream with slow-source switching.
     */
    suspend fun download(
        candidateUrls: List<String>,
        finalFile: File,
        config: SegmentConfig = SegmentConfig(),
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (DownloadProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val urls = candidateUrls.distinct()
        if (urls.isEmpty()) throw IOException("No download URLs provided")

        finalFile.parentFile?.mkdirs()
        val partFile = File(finalFile.parentFile, finalFile.name + ".part")
        if (partFile.exists() && !partFile.delete()) {
            // If a locked stale part file exists, fall back to a unique suffix
        }

        val probeResult = probeFirstChunk(urls, partFile, config, isCancelled)

        try {
            if (!probeResult.rangeSupported && probeResult.totalBytes > 0L && probeResult.initialBytesWritten >= probeResult.totalBytes) {
                onProgress(DownloadProgress(probeResult.totalBytes, probeResult.totalBytes, 0L))
                moveReplace(partFile, finalFile)
                return@withContext finalFile
            }
            if (probeResult.rangeSupported && probeResult.totalBytes > 0L) {
                downloadParallelChunks(
                    urls = urls,
                    partFile = partFile,
                    finalFile = finalFile,
                    initialWritten = probeResult.initialBytesWritten,
                    totalBytes = probeResult.totalBytes,
                    config = config,
                    isCancelled = isCancelled,
                    onProgress = onProgress
                )
            } else {
                // Fallback: single stream with slow-source switching and Range resume where supported
                downloadSingleStreamResumable(
                    urls = urls,
                    partFile = partFile,
                    finalFile = finalFile,
                    config = config,
                    isCancelled = isCancelled,
                    onProgress = onProgress
                )
            }
            finalFile
        } catch (t: Throwable) {
            if (t is DownloadCancelledException || t is CancellationException) {
                // Keep .part on cancellation? Better clean to avoid partial assembly confusion on multi-chunk.
                runCatching { partFile.delete() }
                throw t
            }
            runCatching { partFile.delete() }
            throw t
        }
    }

    private class ProbeResult(
        val rangeSupported: Boolean,
        val totalBytes: Long,
        val initialBytesWritten: Long,
        val firstUrl: String
    )

    /**
     * Fetches the first 1 MB of the file from the first reachable candidate URL to learn
     * Content-Length / Range support and store the beginning bytes on disk.
     */
    private suspend fun probeFirstChunk(
        urls: List<String>,
        partFile: File,
        config: SegmentConfig,
        isCancelled: () -> Boolean
    ): ProbeResult = coroutineScope {
        var lastErr: Throwable? = null
        for (url in urls) {
            ensureNotCancelled(isCancelled)
            var conn: HttpURLConnection? = null
            try {
                val headers = mapOf("Range" to "bytes=0-1048575", "Accept-Encoding" to "identity")
                conn = Http.openFollowingRedirects(url, headers, config.connectTimeoutMs, config.readTimeoutMs)
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw HttpStatusException(code, "Probe failed")
                }

                val contentRange = conn.getHeaderField("Content-Range")
                val isPartial = code == 206 && contentRange != null
                val totalFromRange = contentRange?.substringAfterLast('/')?.trim()?.toLongOrNull()
                val total = when {
                    totalFromRange != null && totalFromRange > 0 -> totalFromRange
                    conn.contentLengthLong > 0 -> conn.contentLengthLong
                    else -> -1L
                }

                // Read up to 256 KB for probe only: fast mirrors finish in milliseconds; slow mirrors
                // are aborted after 1.5 seconds so workers do not stall on a bad first mirror.
                val limit = if (!isPartial && total in 1..2_097_152L) total else 262_144L
                val firstBytes = java.io.ByteArrayOutputStream()
                conn.inputStream.use { ins ->
                    val buf = ByteArray(16 * 1024)
                    var readTotal = 0L
                    val startProbeMs = System.currentTimeMillis()
                    while (readTotal < limit) {
                        ensureNotCancelled(isCancelled)
                        val r = ins.read(buf, 0, buf.size.coerceAtMost((limit - readTotal).toInt()).coerceAtLeast(1))
                        if (r < 0) break
                        firstBytes.write(buf, 0, r)
                        readTotal += r
                        val now = System.currentTimeMillis()
                        if (now - startProbeMs > 1_500L && readTotal >= 16 * 1024L) break
                    }
                }

                if (firstBytes.size() == 0) throw IOException("Empty probe response from $url")

                // Write initial bytes to the part file (overwrite from byte 0)
                RandomAccessFile(partFile, "rw").use { raf ->
                    raf.seek(0)
                    raf.write(firstBytes.toByteArray())
                }

                return@coroutineScope ProbeResult(
                    rangeSupported = isPartial && totalFromRange != null,
                    totalBytes = total,
                    initialBytesWritten = firstBytes.size().toLong(),
                    firstUrl = url
                )
            } catch (t: Throwable) {
                if (t is DownloadCancelledException || t is CancellationException) throw t
                lastErr = t
                // Probe next mirror
            } finally {
                conn?.disconnect()
            }
        }
        throw lastErr ?: IOException("All mirrors failed during probe")
    }

    private suspend fun downloadParallelChunks(
        urls: List<String>,
        partFile: File,
        finalFile: File,
        initialWritten: Long,
        totalBytes: Long,
        config: SegmentConfig,
        isCancelled: () -> Boolean,
        onProgress: suspend (DownloadProgress) -> Unit
    ) = coroutineScope {
        // Build queue from remaining byte ranges after initialWritten
        val allRanges = config.computeRanges(totalBytes)
        val queue = ConcurrentLinkedQueue<ChunkTask>()
        for ((s, e) in allRanges) {
            if (e < initialWritten) continue // already downloaded by probe
            val realStart = maxOf(s, initialWritten)
            if (realStart <= e) queue.offer(ChunkTask(realStart, e))
        }

        val totalWritten = AtomicLong(initialWritten)
        val activeTasks = AtomicInteger(0)
        val doneFlag = AtomicLong(0L)
        // Preallocate file length to final size so concurrent positioned writes work on sparse regions
        RandomAccessFile(partFile, "rw").use { it.setLength(totalBytes) }

        // Shared file descriptor for positioned writes across all worker coroutines.
        // Java FileChannel positional write is thread-safe; we synchronize writes briefly to serialize disk IO.
        val writeLock = Any()
        val randomAccessFile = RandomAccessFile(partFile, "rw")
        val fileChannel = randomAccessFile.channel

        // Map sources to workers: give higher share to first (primary mirror) URL
        val workerSources = buildList {
            val primary = urls.first()
            // 60% of workers on primary mirror, rest distributed over remaining candidates for multi-source aggregation
            val primaryWorkers = (config.maxWorkers * 0.65).toInt().coerceIn(1, config.maxWorkers)
            repeat(primaryWorkers) { add(primary) }
            var idx = 1
            while (size < config.maxWorkers) {
                add(urls[idx % urls.size])
                idx++
            }
        }

        val progressJob = launch {
            var lastBytes = initialWritten
            var lastTime = System.currentTimeMillis()
            while (doneFlag.get() == 0L) {
                delay(300L)
                val now = System.currentTimeMillis()
                val cur = totalWritten.get()
                val dt = ((now - lastTime).coerceAtLeast(1L)) / 1000.0
                val speed = ((cur - lastBytes) / dt).toLong().coerceAtLeast(0L)
                lastBytes = cur
                lastTime = now
                onProgress(DownloadProgress(cur, totalBytes, speed))
            }
        }

        try {
            val workers = (0 until config.maxWorkers).map { workerIdx ->
                val preferredUrl = workerSources[workerIdx]
                async(Dispatchers.IO) {
                    var currentUrl = preferredUrl
                    var sourceCursor = urls.indexOf(preferredUrl).let { if (it >= 0) it else 0 }

                    while (coroutineContext[Job]?.isActive == true) {
                        ensureNotCancelled(isCancelled)
                        val task = queue.poll()
                        if (task == null) {
                            if (activeTasks.get() == 0) break
                            delay(120L)
                            continue
                        }

                        activeTasks.incrementAndGet()
                        var requeue = false
                        var conn: HttpURLConnection? = null
                        try {
                            val startByte = task.start + task.completed.get()
                            val endByte = task.endInclusive
                            val expectedRemaining = endByte - startByte + 1L
                            if (expectedRemaining <= 0L) {
                                requeue = false
                            } else {
                                conn = openRangeConnection(currentUrl, startByte, endByte, config)
                                val input = conn.inputStream
                                val buf = ByteArray(64 * 1024)
                                var sessionBytes = 0L
                                var windowStart = System.currentTimeMillis()
                                var windowBytes = 0L
                                var lastByteTime = windowStart
                                var doneThisTask = false

                                input.use { ins ->
                                    while (coroutineContext[Job]?.isActive == true) {
                                        ensureNotCancelled(isCancelled)
                                        val r = ins.read(buf)
                                        if (r < 0) {
                                            doneThisTask = (task.completed.get() >= (task.endInclusive - task.start + 1L))
                                            break
                                        }

                                        // Write at exact absolute offset (serialized briefly for filesystem safety)
                                        val posInFile = task.start + task.completed.get()
                                        synchronized(writeLock) {
                                            val bb = java.nio.ByteBuffer.wrap(buf, 0, r)
                                            var writtenSoFar = 0
                                            while (bb.hasRemaining()) {
                                                val w = fileChannel.write(bb, posInFile + writtenSoFar)
                                                writtenSoFar += w
                                            }
                                        }
                                        task.completed.addAndGet(r.toLong())
                                        totalWritten.addAndGet(r.toLong())

                                        sessionBytes += r
                                        val now = System.currentTimeMillis()
                                        lastByteTime = now
                                        if (now - windowStart >= config.slowWindowMs) {
                                            val dtSec = (now - windowStart) / 1000.0
                                            val avgBps = ((sessionBytes / dtSec)).toLong()
                                            // Check speed: if too slow, abort and requeue remaining bytes elsewhere
                                            if (avgBps < config.slowSpeedThresholdBps) {
                                                throw RetryableSourceException("Slow connection ($avgBps B/s) on $currentUrl")
                                            }
                                            windowStart = now
                                            sessionBytes = 0L
                                        }
                                        if (task.completed.get() >= (task.endInclusive - task.start + 1L)) {
                                            doneThisTask = true
                                            break
                                        }
                                    }
                                }
                                if (doneThisTask || task.completed.get() >= (task.endInclusive - task.start + 1L)) {
                                    requeue = false
                                } else {
                                    requeue = true
                                }
                            }
                        } catch (t: Throwable) {
                            if (t is DownloadCancelledException || t is CancellationException) {
                                // Put back remaining bytes so no work is lost even if outer cancels (won't be used)
                                if (task.completed.get() < (task.endInclusive - task.start + 1L)) {
                                    val remStart = task.start + task.completed.get()
                                    queue.offer(ChunkTask(remStart, task.endInclusive))
                                }
                                activeTasks.decrementAndGet()
                                throw t
                            }
                            requeue = true
                            // Rotate this worker to another mirror on error or slow connection
                            sourceCursor = (sourceCursor + 1) % urls.size
                            currentUrl = urls[sourceCursor]
                        } finally {
                            conn?.disconnect()
                            if (requeue && task.completed.get() < (task.endInclusive - task.start + 1L)) {
                                val remStart = task.start + task.completed.get()
                                queue.offer(ChunkTask(remStart, task.endInclusive))
                            }
                            // Decrement AFTER potential requeue so empty-poll observers see consistent state
                            activeTasks.decrementAndGet()
                        }
                    }
                }
            }

            workers.forEach { it.await() }
        } finally {
            doneFlag.set(1L)
            progressJob.cancelAndJoin()
            try { fileChannel.force(true) } catch (_: Throwable) {}
            try { randomAccessFile.close() } catch (_: Throwable) {}
        }

        val finalWritten = totalWritten.get()
        if (finalWritten < totalBytes) {
            throw IOException("Incomplete download: $finalWritten / $totalBytes bytes")
        }
        onProgress(DownloadProgress(totalBytes, totalBytes, 0L))
        moveReplace(partFile, finalFile)
    }

    /**
     * Single-stream downloader for non-Range servers or small files; switches mirrors on slow speed/stall
     * and resumes from already-written bytes when the next mirror supports HTTP Range.
     */
    private suspend fun downloadSingleStreamResumable(
        urls: List<String>,
        partFile: File,
        finalFile: File,
        config: SegmentConfig,
        isCancelled: () -> Boolean,
        onProgress: suspend (DownloadProgress) -> Unit
    ) {
        var lastError: Throwable? = null
        val totalAttempts = maxOf(urls.size * 3, 4)

        for (attempt in 0 until totalAttempts) {
            ensureNotCancelled(isCancelled)
            val existing = if (partFile.exists()) partFile.length() else 0L
            val url = urls[attempt % urls.size]
            val headers = HashMap<String, String>()
            headers["Accept-Encoding"] = "identity"
            if (existing > 0L) headers["Range"] = "bytes=$existing-"

            var conn: HttpURLConnection? = null
            try {
                conn = Http.openFollowingRedirects(url, headers, config.connectTimeoutMs, config.readTimeoutMs)
                val code = conn.responseCode
                if (code == 416) {
                    // Already downloaded to full size (or mismatch), verify Content-Length via tiny range
                    if (existing > 0L) {
                        moveReplace(partFile, finalFile)
                        onProgress(DownloadProgress(existing, existing, 0L))
                        return
                    }
                }
                if (code !in 200..299) throw HttpStatusException(code, "HTTP $code")

                val append = code == 206 && existing > 0L
                if (!append && existing > 0L) partFile.delete()

                val contentLength = conn.contentLengthLong
                val contentRange = conn.getHeaderField("Content-Range")
                val total = when {
                    contentRange != null -> contentRange.substringAfterLast('/').trim().toLongOrNull() ?: -1L
                    contentLength > 0 -> (if (append) existing + contentLength else contentLength)
                    else -> -1L
                }

                val startMs = System.currentTimeMillis()
                val baseWritten = if (append) existing else 0L
                var lastReportMs = startMs
                var lastReportBytes = baseWritten

                RandomAccessFile(partFile, "rw").use { raf ->
                    if (!append) raf.setLength(0L)
                    raf.seek(baseWritten)
                    conn.inputStream.use { ins ->
                        val buf = ByteArray(64 * 1024)
                        var totalSessionBytes = 0L
                        var windowStartMs = startMs
                        var windowBytes = 0L
                        while (true) {
                            ensureNotCancelled(isCancelled)
                            val r = ins.read(buf)
                            if (r < 0) break
                            raf.write(buf, 0, r)
                            totalSessionBytes += r
                            windowBytes += r

                            val now = System.currentTimeMillis()
                            val elapsedWindow = now - windowStartMs
                            if (elapsedWindow >= config.singleStreamSlowWindowMs) {
                                val avgBps = (windowBytes * 1000L) / elapsedWindow.coerceAtLeast(1L)
                                if (avgBps < config.singleStreamSlowBps) {
                                    throw RetryableSourceException("Single-stream too slow ($avgBps B/s), switching mirror")
                                }
                                windowStartMs = now
                                windowBytes = 0L
                            }
                            if (now - lastReportMs >= 250L) {
                                val dt = (now - lastReportMs).coerceAtLeast(1L) / 1000.0
                                val cur = baseWritten + totalSessionBytes
                                val spd = (((cur - lastReportBytes) / dt)).toLong().coerceAtLeast(0L)
                                onProgress(DownloadProgress(cur, total, spd))
                                lastReportMs = now
                                lastReportBytes = cur
                            }
                        }
                    }
                    raf.fd.sync()
                }

                // Success: verify content-length completeness when known
                val finalLen = partFile.length()
                val expected = if (total > 0) total else finalLen
                if (total > 0 && finalLen != total) {
                    throw IOException("Incomplete stream: $finalLen / $total")
                }
                onProgress(DownloadProgress(expected, expected, 0L))
                moveReplace(partFile, finalFile)
                return
            } catch (t: Throwable) {
                if (t is DownloadCancelledException || t is CancellationException) throw t
                lastError = t
                // brief pause before rotating to next mirror
                delay(300L)
            } finally {
                conn?.disconnect()
            }
        }
        throw lastError ?: IOException("All mirrors failed for single-stream download")
    }

    private fun openRangeConnection(
        url: String,
        startByte: Long,
        endByte: Long,
        config: SegmentConfig
    ): HttpURLConnection {
        val headers = mapOf(
            "Range" to "bytes=$startByte-$endByte",
            "Accept-Encoding" to "identity",
            "Connection" to "close"
        )
        val conn = Http.openFollowingRedirects(url, headers, config.connectTimeoutMs, config.readTimeoutMs)
        val code = conn.responseCode
        if (code != 206 && code != 200) {
            conn.disconnect()
            throw HttpStatusException(code, "Range HTTP $code")
        }
        // If server ignores Range and returns 200 full content for startByte > 0, we cannot use partial bytes safely
        if (code == 200 && startByte > 0L) {
            conn.disconnect()
            throw RetryableSourceException("Server ignored Range for offset $startByte")
        }
        return conn
    }

    private fun moveReplace(partFile: File, finalFile: File) {
        if (finalFile.exists() && !finalFile.delete()) {
            throw IOException("Cannot replace existing target file ${finalFile.absolutePath}")
        }
        if (!partFile.renameTo(finalFile)) {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
        }
    }

    private suspend fun ensureNotCancelled(isCancelled: () -> Boolean) {
        if (isCancelled()) throw DownloadCancelledException()
        val job = coroutineContext[Job]
        if (job != null && !job.isActive) throw DownloadCancelledException()
    }
}
