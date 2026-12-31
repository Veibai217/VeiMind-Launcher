package io.github.veibai.vml

import io.github.veibai.vml.core.net.Http
import io.github.veibai.vml.core.net.MirrorManager
import io.github.veibai.vml.core.net.SegmentedDownloader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class SegmentedDownloaderTests {

    @get:Rule
    val temp = TemporaryFolder()

    private fun makeData(size: Int): ByteArray {
        val bytes = ByteArray(size)
        var seed = 0x1234ABCDL
        for (i in bytes.indices) {
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            bytes[i] = ((seed ushr 32) and 0xFF).toByte()
        }
        return bytes
    }

    /**
     * Minimal multi-threaded HTTP/1.1 test server on ServerSocket (works on JVM without com.sun.net.httpserver).
     */
    private class MiniHttpServer(
        private val data: ByteArray,
        private val supportRange: Boolean,
        private val throttleBps: Long = 0L
    ) {
        private val running = AtomicBoolean(true)
        val hits = AtomicLong(0L)
        private val serverSocket = ServerSocket(0).apply { reuseAddress = true }
        val port: Int get() = serverSocket.localPort
        val url: String get() = "http://127.0.0.1:$port/file"
        private val acceptThread: Thread

        init {
            acceptThread = thread(isDaemon = true) {
                while (running.get()) {
                    try {
                        val client = serverSocket.accept()
                        thread(isDaemon = true) { handle(client) }
                    } catch (_: Throwable) {
                        if (!running.get()) break
                    }
                }
            }
        }

        private fun handle(client: Socket) {
            try {
                client.soTimeout = 20_000
                val input = client.getInputStream()
                val headerBuf = StringBuilder()
                while (!headerBuf.endsWith("\r\n\r\n") && headerBuf.length < 8192) {
                    val b = input.read()
                    if (b < 0) break
                    headerBuf.append(b.toChar())
                }
                val headersText = headerBuf.toString()
                if (!headersText.startsWith("GET")) {
                    client.close()
                    return
                }
                hits.incrementAndGet()

                val rangeLine = headersText.lineSequence().firstOrNull { it.lowercase().startsWith("range:") }
                var start = 0L
                var end = data.size - 1L
                var code = 200
                if (supportRange && rangeLine != null) {
                    val value = rangeLine.substringAfter(":").trim().removePrefix("bytes=")
                    val parts = value.split("-")
                    start = parts[0].toLong()
                    if (parts.size > 1 && parts[1].isNotBlank()) end = parts[1].toLong()
                    end = minOf(end, data.size - 1L)
                    if (start >= data.size) {
                        client.getOutputStream().write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        client.close()
                        return
                    }
                    code = 206
                }
                val len = (end - start + 1).coerceAtLeast(0L)
                val sb = StringBuilder()
                sb.append("HTTP/1.1 $code ").append(if (code == 206) "Partial Content" else "OK").append("\r\n")
                if (code == 206) sb.append("Content-Range: bytes $start-$end/${data.size}\r\n")
                sb.append("Content-Length: $len\r\n")
                sb.append("Accept-Ranges: ").append(if (supportRange) "bytes" else "none").append("\r\n")
                sb.append("Connection: close\r\n\r\n")

                val out = client.getOutputStream()
                out.write(sb.toString().toByteArray())
                var pos = start.toInt()
                val limit = end.toInt()
                while (pos <= limit) {
                    val chunk = minOf(16 * 1024, limit - pos + 1)
                    out.write(data, pos, chunk)
                    out.flush()
                    pos += chunk
                    if (throttleBps > 0) {
                        val sleepMs = (chunk.toLong() * 1000L / throttleBps).coerceAtLeast(1L)
                        Thread.sleep(sleepMs)
                    }
                }
                out.flush()
                client.close()
            } catch (_: Throwable) {
                try { client.close() } catch (_: Throwable) {}
            }
        }

        fun close() {
            running.set(false)
            try { serverSocket.close() } catch (_: Throwable) {}
        }
    }

    @Test
    fun mirrorManager_prioritizesMirrorForFilesAndDirectForApi() {
        val jar = "https://github.com/Anuken/Mindustry/releases/download/v160.9/Mindustry.jar"
        val autoJar = MirrorManager.buildCandidateUrls(jar, "auto")
        assertEquals("https://v4.gh-proxy.org/" + jar, autoJar.first())
        assertTrue(autoJar.contains(jar))

        val api = "https://api.github.com/repos/Anuken/Mindustry/releases"
        val autoApi = MirrorManager.buildCandidateUrls(api, "auto")
        assertEquals(api, autoApi.first())

        val custom = MirrorManager.buildCandidateUrls(jar, "custom", "https://my-mirror.example.com")
        assertEquals("https://my-mirror.example.com/" + jar, custom.first())
        assertEquals("https://v4.gh-proxy.org/" + jar, custom[1])

        val direct = MirrorManager.buildCandidateUrls(jar, "direct")
        assertEquals(listOf(jar), direct)
    }

    @Test
    fun segmentDownloader_multiSourceWritesExactFile() = runBlocking {
        val data = makeData(8 * 1024 * 1024 + 12345)
        val s1 = MiniHttpServer(data, supportRange = true)
        val s2 = MiniHttpServer(data, supportRange = true)
        try {
            val out = File(temp.root, "parallel_test.jar")
            Http.downloadWithMirrors(listOf(s1.url, s2.url), out) { }
            assertTrue("Both sources should serve requests concurrently", s1.hits.get() > 0 && s2.hits.get() > 0)
            assertEquals(data.size.toLong(), out.length())
            assertArrayEquals(data, out.readBytes())
        } finally {
            s1.close()
            s2.close()
        }
    }

    @Test
    fun segmentDownloader_slowMirrorCircuitBreakAndRequeueRemaining() = runBlocking {
        val data = makeData(5 * 1024 * 1024)
        // Slow server: ~50 KB/s, way below 200 KB/s threshold
        val slowServer = MiniHttpServer(data, supportRange = true, throttleBps = 50 * 1024)
        val fastServer = MiniHttpServer(data, supportRange = true, throttleBps = 0)
        try {
            val cfg = SegmentedDownloader.SegmentConfig(
                maxWorkers = 4,
                minPartBytes = 256L * 1024L,
                maxParts = 16,
                slowSpeedThresholdBps = 200L * 1024L,
                slowWindowMs = 1_500L,
                stallTimeoutMs = 4_000L,
                connectTimeoutMs = 5_000,
                readTimeoutMs = 6_000
            )
            val out = File(temp.root, "circuit_break_test.bin")
            val t0 = System.currentTimeMillis()
            SegmentedDownloader.download(
                candidateUrls = listOf(slowServer.url, fastServer.url),
                finalFile = out,
                config = cfg,
                onProgress = {}
            )
            val elapsedMs = System.currentTimeMillis() - t0
            assertArrayEquals(data, out.readBytes())
            assertTrue("Fast mirror should serve requests after slow mirror circuit breaks, fastHits=${fastServer.hits.get()}", fastServer.hits.get() > 0)
            assertTrue("Download took too long ($elapsedMs ms); slow mirror was not circuit-broken effectively", elapsedMs < 30_000L)
        } finally {
            slowServer.close()
            fastServer.close()
        }
    }

    @Test
    fun segmentDownloader_nonRangeSmallFileCompletesInSingleRequest() = runBlocking {
        val data = makeData(500 * 1024)
        val server = MiniHttpServer(data, supportRange = false)
        try {
            val out = File(temp.root, "small_nonrange.bin")
            SegmentedDownloader.download(listOf(server.url), out, onProgress = {})
            assertArrayEquals(data, out.readBytes())
            assertEquals(1L, server.hits.get())
        } finally {
            server.close()
        }
    }
}
