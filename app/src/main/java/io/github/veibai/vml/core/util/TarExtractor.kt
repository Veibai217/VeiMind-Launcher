package io.github.veibai.vml.core.util

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/**
 * Streaming TAR extractor supporting ustar, POSIX PAX ('x') extended headers and
 * GNU long names ('L') / base-256 numeric fields.
 *
 * Pure Java/Kotlin IO (uses java.nio.file.Files for symlinks on API 26+), so we never
 * execute external binaries such as `tar` or `xz` (blocked by Android 10+ SELinux).
 *
 * Security: verifies header checksum, blocks path traversal (Zip/Tar Slip) and enforces
 * maximum total uncompressed bytes to prevent disk exhaustion.
 */
object TarExtractor {

    const val DEFAULT_MAX_TOTAL_BYTES: Long = 4L * 1024L * 1024L * 1024L

    data class ExtractStats(
        var filesWritten: Int = 0,
        var dirsCreated: Int = 0,
        var symlinksCreated: Int = 0,
        var bytesWritten: Long = 0L,
        var skippedEntries: Int = 0
    )

    fun extract(
        input: InputStream,
        targetDir: File,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
        entryFilter: ((String) -> Boolean)? = null,
        onProgress: ((ExtractStats) -> Unit)? = null
    ): ExtractStats {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("Cannot create target directory: ${targetDir.absolutePath}")
        }
        val rootCanonical = targetDir.canonicalFile
        val stats = ExtractStats()

        var pendingLongName: String? = null
        var pendingPaxPath: String? = null
        var pendingPaxSize: Long? = null
        var lastProgressBytes = 0L

        while (true) {
            val header = ByteArray(512)
            if (!readFully(input, header, 0, 512)) {
                break // clean EOF
            }
            if (isZeroBlock(header)) {
                break // end-of-archive marker
            }
            if (!verifyChecksum(header)) {
                throw IOException("Invalid tar header checksum at entry #${stats.filesWritten}")
            }

            val type = header[156].toInt().toChar()
            var size = parseTarNumber(header, 124, 12)
            if (size < 0) throw IOException("Negative tar entry size")

            // Extract header fields before advancing stream (needed for PAX/L payload parsing)
            val rawName = parseString(header, 0, 100)
            val prefix = parseString(header, 345, 155)
            var entryName = if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            val linkName = parseString(header, 157, 100)

            // Consume header payload now for metadata entries or defer by reading entry
            when (type) {
                'x', 'X' -> {
                    val payload = readEntryBytes(input, size)
                    skipPadding(input, size)
                    val pax = parsePaxRecords(payload)
                    pax["path"]?.let { pendingPaxPath = it }
                    pax["size"]?.let { pendingPaxSize = it.toLongOrNull() }
                    continue
                }
                'g' -> {
                    // Global PAX headers: skip payload (we only care per-entry overrides here)
                    skipBytes(input, size)
                    skipPadding(input, size)
                    continue
                }
                'L' -> {
                    val payload = readEntryBytes(input, size)
                    skipPadding(input, size)
                    pendingLongName = String(payload, StandardCharsets.UTF_8).trimEnd('\u0000', '\n')
                    continue
                }
            }

            pendingLongName?.let { entryName = it; pendingLongName = null }
            pendingPaxPath?.let { entryName = it; pendingPaxPath = null }
            pendingPaxSize?.let { size = it; pendingPaxSize = null }

            val normalized = entryName.replace('\\', '/').trimEnd('/')
            val safeFile = resolveInside(rootCanonical, normalized)
            val shouldExtract = entryFilter?.invoke(normalized) ?: true

            when (type) {
                '5' -> {
                    if (safeFile != null && shouldExtract) {
                        safeFile.mkdirs()
                        stats.dirsCreated++
                    }
                    skipBytes(input, size)
                    skipPadding(input, size)
                }
                '0', '\u0000', ' ' -> {
                    if (safeFile != null && shouldExtract && normalized.isNotEmpty()) {
                        safeFile.parentFile?.mkdirs()
                        FileOutputStream(safeFile).use { out ->
                            stats.bytesWritten += copyBounded(input, size, out, maxTotalBytes - stats.bytesWritten)
                            stats.filesWritten++
                        }
                        // Apply executable bit for unix executables/libraries in JRE (bin/java, libjvm.so etc.)
                        val mode = parseTarNumber(header, 100, 8)
                        if (mode and 0x49L != 0L) {
                            safeFile.setExecutable(true, true)
                            safeFile.setReadable(true, true)
                        }
                    } else {
                        stats.skippedEntries++
                        skipBytes(input, size)
                    }
                    skipPadding(input, size)
                }
                '2' -> {
                    // Symlink: create after parent exists. Do not follow attacker-controlled link targets.
                    if (safeFile != null && shouldExtract && linkName.isNotBlank() && !linkName.contains("..")) {
                        safeFile.parentFile?.mkdirs()
                        runCatching {
                            if (safeFile.exists()) safeFile.delete()
                            Files.createSymbolicLink(safeFile.toPath(), java.nio.file.Paths.get(linkName))
                            stats.symlinksCreated++
                        }.onFailure { stats.skippedEntries++ }
                    } else {
                        stats.skippedEntries++
                    }
                    skipBytes(input, size)
                    skipPadding(input, size)
                }
                '1' -> {
                    // Hardlink: copy from already extracted target inside root if available
                    val linkTarget = linkName.takeIf { it.isNotBlank() }?.let { resolveInside(rootCanonical, it) }
                    if (safeFile != null && linkTarget != null && linkTarget.isFile && shouldExtract) {
                        safeFile.parentFile?.mkdirs()
                        linkTarget.copyTo(safeFile, overwrite = true)
                        stats.filesWritten++
                        stats.bytesWritten += linkTarget.length()
                    } else {
                        stats.skippedEntries++
                    }
                    skipBytes(input, size)
                    skipPadding(input, size)
                }
                else -> {
                    // Unknown metadata type: skip safely
                    stats.skippedEntries++
                    skipBytes(input, size)
                    skipPadding(input, size)
                }
            }

            if (stats.bytesWritten - lastProgressBytes >= 512 * 1024) {
                lastProgressBytes = stats.bytesWritten
                onProgress?.invoke(stats)
            }
        }

        onProgress?.invoke(stats)
        return stats
    }

    private fun resolveInside(root: File, entryName: String): File? {
        if (entryName.isEmpty()) return root
        val trimmed = entryName.trimStart('/')
        if (trimmed.isEmpty() || trimmed.contains('\u0000')) return null
        val parts = trimmed.split('/')
        if (parts.any { it == ".." }) return null
        val f = File(root, trimmed)
        val canonical = try { f.canonicalFile } catch (e: IOException) { return null }
        val rootPath = root.canonicalPath
        return if (canonical.path == rootPath || canonical.path.startsWith(rootPath + File.separator)) canonical else null
    }

    private fun readFully(input: InputStream, buf: ByteArray, off: Int, len: Int): Boolean {
        var total = 0
        while (total < len) {
            val r = input.read(buf, off + total, len - total)
            if (r < 0) {
                if (total == 0) return false
                throw IOException("Unexpected end of tar archive")
            }
            total += r
        }
        return true
    }

    private fun skipBytes(input: InputStream, n: Long) {
        var remaining = n
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                val b = input.read()
                if (b < 0) throw IOException("EOF while skipping tar entry bytes")
                remaining--
            }
        }
    }

    private fun skipPadding(input: InputStream, size: Long) {
        val pad = (512L - (size % 512L)) % 512L
        if (pad > 0) skipBytes(input, pad)
    }

    private fun readEntryBytes(input: InputStream, size: Long): ByteArray {
        if (size > 16 * 1024 * 1024) throw IOException("Metadata entry too large: $size bytes")
        val out = ByteArray(size.toInt())
        if (!readFully(input, out, 0, out.size)) throw IOException("Truncated tar metadata entry")
        return out
    }

    private fun copyBounded(input: InputStream, size: Long, out: OutputStream, budget: Long): Long {
        if (size > budget) throw IOException("Archive exceeds maximum uncompressed size limit")
        val buf = ByteArray(64 * 1024)
        var remaining = size
        var written = 0L
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val r = input.read(buf, 0, toRead)
            if (r < 0) throw IOException("EOF inside tar file entry")
            out.write(buf, 0, r)
            remaining -= r
            written += r
        }
        return written
    }

    private fun isZeroBlock(block: ByteArray): Boolean {
        for (b in block) if (b != 0.toByte()) return false
        return true
    }

    private fun verifyChecksum(header: ByteArray): Boolean {
        val storedStr = String(header, 148, 8, StandardCharsets.US_ASCII).trim { it == '\u0000' || it == ' ' }
        val stored = storedStr.toLongOrNull(8) ?: return false
        var sum = 0L
        for (i in 0 until 512) {
            sum += if (i in 148..155) 0x20 else (header[i].toInt() and 0xFF)
        }
        return sum == stored
    }

    private fun parseString(header: ByteArray, offset: Int, len: Int): String {
        var end = offset
        val limit = (offset + len).coerceAtMost(header.size)
        while (end < limit && header[end] != 0.toByte()) end++
        return String(header, offset, end - offset, StandardCharsets.UTF_8)
    }

    private fun parseTarNumber(header: ByteArray, offset: Int, len: Int): Long {
        if (header[offset].toInt() and 0x80 != 0) {
            // GNU base-256 positive encoding
            var value = 0L
            for (i in offset + 1 until offset + len) {
                value = (value shl 8) or (header[i].toInt() and 0xFF).toLong()
            }
            return value
        }
        val s = String(header, offset, len, StandardCharsets.US_ASCII)
            .trim { it == '\u0000' || it == ' ' }
        if (s.isEmpty()) return 0L
        return s.toLongOrNull(8) ?: 0L
    }

    private fun parsePaxRecords(bytes: ByteArray): Map<String, String> {
        val map = HashMap<String, String>()
        val text = String(bytes, StandardCharsets.UTF_8)
        var pos = 0
        while (pos < text.length) {
            val spaceIdx = text.indexOf(' ', pos)
            if (spaceIdx <= pos) break
            val recordLen = text.substring(pos, spaceIdx).toIntOrNull() ?: break
            if (recordLen <= 0 || pos + recordLen > text.length) break
            val record = text.substring(spaceIdx + 1, pos + recordLen).trimEnd('\n')
            val eq = record.indexOf('=')
            if (eq > 0) map[record.substring(0, eq)] = record.substring(eq + 1)
            pos += recordLen
        }
        return map
    }
}
