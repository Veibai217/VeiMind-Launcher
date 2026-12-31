package io.github.veibai.vml.core.util

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Zip helpers with Zip-Slip protection, uncompressed-size quotas and progress support.
 */
object ZipUtils {

    const val MAX_UNCOMPRESSED_TOTAL: Long = 4L * 1024L * 1024L * 1024L

    fun extractZip(
        input: InputStream,
        targetDir: File,
        maxTotalBytes: Long = MAX_UNCOMPRESSED_TOTAL,
        entryFilter: ((String) -> Boolean)? = null,
        onProgress: ((Long) -> Unit)? = null
    ): Long {
        targetDir.mkdirs()
        val rootCanonical = targetDir.canonicalFile
        var total = 0L
        ZipInputStream(input.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val normalized = entry.name.replace('\\', '/')
                val parts = normalized.trimStart('/').split('/')
                val safe = !normalized.startsWith('/') && parts.none { it == ".." }
                val outFile = if (safe) File(rootCanonical, normalized.trimStart('/')).canonicalFile else null
                val inside = outFile != null &&
                    (outFile.path == rootCanonical.path || outFile.path.startsWith(rootCanonical.path + File.separator))

                if (!inside || !(entryFilter?.invoke(normalized) ?: true)) {
                    zis.closeEntry()
                    continue
                }
                if (entry.isDirectory || normalized.endsWith('/')) {
                    outFile!!.mkdirs()
                } else {
                    outFile!!.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        total += copyStream(zis, fos, maxTotalBytes - total, onProgress)
                    }
                    if (isExecutablePath(normalized)) outFile.setExecutable(true, true)
                }
                zis.closeEntry()
            }
        }
        return total
    }

    fun copyStream(
        input: InputStream,
        out: OutputStream,
        maxBytes: Long = Long.MAX_VALUE,
        onProgress: ((Long) -> Unit)? = null
    ): Long {
        val buf = ByteArray(64 * 1024)
        var total = 0L
        var lastReport = 0L
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            total += r
            if (total > maxBytes) throw IOException("Archive entry or total exceeds size limit")
            out.write(buf, 0, r)
            if (total - lastReport >= 128 * 1024) {
                lastReport = total
                onProgress?.invoke(total)
            }
        }
        out.flush()
        onProgress?.invoke(total)
        return total
    }

    /**
     * Creates a ZIP archive from a directory tree (or selected relative file paths).
     */
    fun zipPaths(rootDir: File, relativePaths: List<String>, output: OutputStream) {
        val rootCanonical = rootDir.canonicalFile
        ZipOutputStream(output.buffered()).use { zos ->
            for (rel in relativePaths) {
                val clean = rel.replace('\\', '/').trim('/')
                if (clean.isEmpty()) continue
                val f = File(rootCanonical, clean).canonicalFile
                if (!f.path.startsWith(rootCanonical.path + File.separator) && f.path != rootCanonical.path) continue
                addToZip(zos, f, clean)
            }
        }
    }

    private fun addToZip(zos: ZipOutputStream, file: File, entryName: String) {
        if (file.isDirectory) {
            zos.putNextEntry(ZipEntry(if (entryName.endsWith('/')) entryName else "$entryName/"))
            zos.closeEntry()
            val children = file.listFiles()?.sortedBy { it.name }.orEmpty()
            for (child in children) {
                addToZip(zos, child, "$entryName/${child.name}")
            }
        } else if (file.isFile) {
            zos.putNextEntry(ZipEntry(entryName))
            FileInputStream(file).use { it.copyTo(zos) }
            zos.closeEntry()
        }
    }

    fun isExecutablePath(path: String): Boolean {
        val lower = path.lowercase()
        return (lower.contains("/bin/") && !lower.endsWith(".so") && !lower.endsWith(".jar")) ||
            lower.contains("/lib/") && lower.endsWith(".so")
    }

    /** Recursively locates a file relative to root, or returns null. */
    fun findFileContaining(root: File, relativeSuffix: String, maxDepth: Int = 4): File? {
        val direct = File(root, relativeSuffix)
        if (direct.isFile) return direct
        val children = root.listFiles() ?: return null
        for (child in children) {
            if (child.isDirectory) {
                val found = findFileContaining(child, relativeSuffix, maxDepth - 1)
                if (found != null) return found
            }
        }
        return null
    }
}
