package io.github.veibai.vml.core.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

class HttpStatusException(val statusCode: Int, message: String) : IOException("HTTP $statusCode: $message")

data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long, // -1 when unknown
    val bytesPerSecond: Long
) {
    val fraction: Float
        get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Zero-dependency HTTP client built on HttpURLConnection with manual redirect resolution,
 * gzip decompression and resumable file downloads (.part + HTTP Range).
 */
object Http {
    const val USER_AGENT = "VeiMind-Launcher (+https://github.com/Veibai217/)"
    private const val MAX_TEXT_BYTES = 32L * 1024L * 1024L

    fun openFollowingRedirects(
        startUrl: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 35_000
    ): HttpURLConnection {
        var current = startUrl
        var lastConn: HttpURLConnection? = null
        repeat(12) {
            val url = URL(current)
            val conn = url.openConnection() as HttpURLConnection
            lastConn = conn
            conn.instanceFollowRedirects = false
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept-Encoding", "gzip")
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (url.protocol.equals("https", ignoreCase = true)) {
                // HttpURLConnection uses system trust manager by default (bionic supports modern TLS).
            }

            val code = try {
                conn.responseCode
            } catch (e: IOException) {
                conn.disconnect()
                throw e
            }

            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IOException("Redirect without Location header from $current")
                current = URL(url, location).toString()
            } else {
                return conn
            }
        }
        lastConn?.disconnect()
        throw IOException("Too many HTTP redirects for $startUrl")
    }

    suspend fun fetchText(
        urls: List<String>,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 15_000
    ): String = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        for (u in urls.distinct()) {
            try {
                return@withContext fetchTextSingle(u, headers, timeoutMs)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                lastError = t
            }
        }
        throw lastError ?: IOException("No URLs provided for fetchText")
    }

    private fun fetchTextSingle(url: String, headers: Map<String, String>, timeoutMs: Int): String {
        val conn = openFollowingRedirects(url, headers, connectTimeoutMs = timeoutMs, readTimeoutMs = timeoutMs)
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val enc = conn.contentEncoding.orEmpty()
            val raw = if (enc.contains("gzip", ignoreCase = true)) GZIPInputStream(stream) else stream
            val bytes = raw.use { readUpTo(it, MAX_TEXT_BYTES) }
            if (code !in 200..299) {
                throw HttpStatusException(code, String(bytes, Charsets.UTF_8).take(300))
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    fun readUpTo(input: InputStream, maxBytes: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            total += r
            if (total > maxBytes) throw IOException("Response exceeds maximum allowed size")
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }

    suspend fun fetchBytes(urls: List<String>, maxBytes: Long = 8L * 1024L * 1024L): ByteArray =
        withContext(Dispatchers.IO) {
            var last: Throwable? = null
            for (u in urls.distinct()) {
                var conn: HttpURLConnection? = null
                try {
                    conn = openFollowingRedirects(u, connectTimeoutMs = timeoutMsOrDefault(), readTimeoutMs = timeoutMsOrDefault())
                    val code = conn.responseCode
                    if (code !in 200..299) throw HttpStatusException(code, "Failed downloading bytes")
                    val stream = conn.inputStream
                    val bytes = if (conn.contentEncoding.orEmpty().contains("gzip", true)) {
                        GZIPInputStream(stream).use { readUpTo(it, maxBytes) }
                    } else {
                        stream.use { readUpTo(it, maxBytes) }
                    }
                    return@withContext bytes
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    last = t
                } finally {
                    conn?.disconnect()
                }
            }
            throw last ?: IOException("Unable to download bytes")
        }

    private fun timeoutMsOrDefault() = 15_000

    /**
     * Downloads [candidateUrls] to [finalFile] via a `.part` staging file and HTTP Range resume.
     * Automatically falls back to next candidate mirror on network failure.
     */
    suspend fun downloadWithMirrors(
        candidateUrls: List<String>,
        finalFile: File,
        isCancelled: () -> Boolean = { false },
        onProgress: suspend (DownloadProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        finalFile.parentFile?.mkdirs()
        val partFile = File(finalFile.parentFile, finalFile.name + ".part")
        var lastError: Throwable? = null

        for (candidate in candidateUrls.distinct()) {
            try {
                coroutineContext[kotlinx.coroutines.Job]?.let { job ->
                    if (!job.isActive || isCancelled()) throw kotlinx.coroutines.CancellationException("Cancelled")
                }
                downloadSingleCandidate(candidate, partFile, finalFile, isCancelled, onProgress)
                return@withContext finalFile
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                lastError = t
            }
        }
        throw lastError ?: IOException("All download mirrors failed")
    }

    private suspend fun downloadSingleCandidate(
        url: String,
        partFile: File,
        finalFile: File,
        isCancelled: () -> Boolean,
        onProgress: suspend (DownloadProgress) -> Unit
    ) {
        var existing = if (partFile.exists()) partFile.length() else 0L
        val headers = HashMap<String, String>()
        headers["Accept-Encoding"] = "identity" // raw byte ranges for resume correctness
        if (existing > 0) headers["Range"] = "bytes=$existing-"

        var conn = openFollowingRedirects(url, headers, connectTimeoutMs = 15_000, readTimeoutMs = 40_000)
        var code = conn.responseCode

        if (code == 416 && existing > 0) {
            // Stale/oversized part file; restart from scratch.
            conn.disconnect()
            partFile.delete()
            existing = 0L
            conn = openFollowingRedirects(url, headers - "Range", connectTimeoutMs = 15_000, readTimeoutMs = 40_000)
            code = conn.responseCode
        }

        try {
            if (code !in 200..299) {
                val errBody = conn.errorStream?.use { it.readBytes().take(400).toByteArray() } ?: byteArrayOf()
                throw HttpStatusException(code, String(errBody, Charsets.UTF_8))
            }

            val append = code == 206 && existing > 0
            if (!append) existing = 0L
            if (!append && partFile.exists()) partFile.delete()

            val contentLength = conn.contentLengthLong
            val total = if (append) {
                val contentRange = conn.getHeaderField("Content-Range")
                val totalFromHeader = contentRange?.substringAfterLast('/')?.trim()?.toLongOrNull()
                when {
                    totalFromHeader != null && totalFromHeader > 0 -> totalFromHeader
                    contentLength > 0 -> existing + contentLength
                    else -> -1L
                }
            } else {
                contentLength
            }

            val startTime = System.currentTimeMillis()
            val startBytes = existing
            var lastReportTime = startTime
            var lastReportBytes = existing

            val raw = if (!append && conn.contentEncoding.orEmpty().contains("gzip", true)) {
                GZIPInputStream(conn.inputStream)
            } else {
                conn.inputStream
            }

            FileOutputStream(partFile, append).use { fos ->
                val buf = ByteArray(64 * 1024)
                var downloaded = existing
                while (true) {
                    val jobActive = coroutineContext[kotlinx.coroutines.Job]?.isActive ?: true
                    if (isCancelled() || !jobActive) {
                        throw kotlinx.coroutines.CancellationException("Download cancelled")
                    }
                    val r = raw.read(buf)
                    if (r < 0) break
                    fos.write(buf, 0, r)
                    downloaded += r

                    val now = System.currentTimeMillis()
                    if (now - lastReportTime >= 120L) {
                        val dtSec = ((now - lastReportTime).coerceAtLeast(1L)) / 1000.0
                        val speed = ((downloaded - lastReportBytes) / dtSec).toLong()
                        lastReportTime = now
                        lastReportBytes = downloaded
                        onProgress(DownloadProgress(downloaded, total, speed.coerceAtLeast(0L)))
                    }
                }
                fos.flush()
                fos.fd.sync()
                val dt = ((System.currentTimeMillis() - startTime).coerceAtLeast(1L)) / 1000.0
                onProgress(DownloadProgress(downloaded, total, ((downloaded - startBytes) / dt).toLong()))
            }
            raw.close()

            if (total > 0 && partFile.length() != total && total != partFile.length()) {
                // Some proxies strip content-length; verify only when content-length was explicit and non-chunked
                if (conn.getHeaderField("Content-Range") != null && partFile.length() < total) {
                    throw IOException("Download incomplete: ${partFile.length()} / $total bytes")
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
        } finally {
            conn.disconnect()
        }
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ins ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val r = ins.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Lightweight network probe returning RTT in ms, or -1 if unreachable. */
    suspend fun probeRtt(url: String, timeoutMs: Int = 3500): Long = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        try {
            conn = openFollowingRedirects(url, connectTimeoutMs = timeoutMs, readTimeoutMs = timeoutMs)
            val code = conn.responseCode
            // Consume a tiny bit of body so handshake completes
            try { conn.inputStream.read() } catch (_: Throwable) {}
            if (code in 200..499) System.currentTimeMillis() - start else -1L
        } catch (t: Throwable) {
            -1L
        } finally {
            conn?.disconnect()
        }
    }
}
