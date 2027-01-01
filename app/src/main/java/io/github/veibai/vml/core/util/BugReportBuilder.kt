package io.github.veibai.vml.core.util

import java.io.BufferedOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Packs user-selected log files plus written description and device info into a zip archive
 * that can be sent to the developer via share sheet (QQ/mail) or attached to a GitHub issue.
 */
object BugReportBuilder {

    const val DEVELOPER_EMAIL = "2178622688@qq.com"
    const val GITHUB_ISSUES_NEW_URL = "https://github.com/Veibai217/VeiMind-Launcher/issues/new"

    // Cap individual log file payload to 4 MB per file (tail) to keep zip size reasonable
    const val MAX_BYTES_PER_FILE = 4L * 1024L * 1024L

    /**
     * Sanitizes a log entry label into a safe zip entry file name without path traversal.
     */
    fun safeEntryName(label: String, index: Int): String {
        val cleaned = label
            .replace('\\', '_')
            .replace('/', '_')
            .replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]"), "_")
            .trim('_')
            .replace("..", "_")
            .take(80)
            .ifBlank { "log" }
        val prefix = String.format(Locale.US, "%02d_", index + 1)
        return prefix + cleaned
    }

    fun buildSummaryText(userDescription: String, deviceInfo: String, fileNames: List<String>): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return buildString {
            appendLine("=== VeiMind Launcher Bug Report ===")
            appendLine("Generated at: $stamp")
            appendLine()
            appendLine("=== User Description (用户问题描述) ===")
            appendLine(userDescription.trim().ifBlank { "(No description provided)" })
            appendLine()
            appendLine("=== Device & Launcher Info ===")
            appendLine(deviceInfo)
            appendLine()
            appendLine("=== Attached Log Files ===")
            fileNames.forEachIndexed { i, n -> appendLine("${i + 1}. $n") }
        }
    }

    /**
     * Writes report zip to [outZip]. Returns map of entry names written.
     * [files] is list of Pair(displayLabel, logFile).
     */
    fun buildReportZip(
        outZip: File,
        userDescription: String,
        deviceInfo: String,
        files: List<Pair<String, File>>
    ): List<String> {
        outZip.parentFile?.mkdirs()
        if (outZip.exists()) outZip.delete()

        val entryNames = ArrayList<String>()
        val usedNames = HashSet<String>()

        ZipOutputStream(BufferedOutputStream(outZip.outputStream())).use { zos ->
            files.forEachIndexed { idx, (label, file) ->
                if (!file.isFile) return@forEachIndexed
                var name = safeEntryName(label, idx)
                var counter = 2
                while (!usedNames.add(name)) {
                    name = "${idx + 1}_${counter}_$label".take(80)
                    counter++
                }
                zos.putNextEntry(ZipEntry(name))
                runCatching {
                    val length = file.length()
                    val skip = (length - MAX_BYTES_PER_FILE).coerceAtLeast(0L)
                    file.inputStream().use { ins ->
                        var remainingSkip = skip
                        while (remainingSkip > 0L) {
                            val skipped = ins.skip(remainingSkip)
                            if (skipped <= 0L) break
                            remainingSkip -= skipped
                        }
                        ins.copyTo(zos)
                    }
                }.onFailure {
                    zos.write("\n[Read error: ${it.message}]\n".toByteArray())
                }
                zos.closeEntry()
                entryNames.add(name)
            }

            val summaryText = buildSummaryText(
                userDescription,
                deviceInfo,
                files.filter { it.second.exists() }.map { it.first }
            )
            val summaryName = "00-report-description.txt"
            zos.putNextEntry(ZipEntry(summaryName))
            zos.write(summaryText.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return entryNames
    }

    /** Percent-encoding compatible with URI query parameters (UTF-8). */
    fun encodeQueryValue(raw: String): String =
        java.net.URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    fun buildIssueUrl(userDescription: String): String {
        val title = "VeiMind Bug Report"
        val shortBody = buildString {
            appendLine("### 问题描述 / Description")
            appendLine(userDescription.trim().take(1200).ifBlank { "(see attached zip report)" })
            appendLine()
            appendLine("### 日志附件 / Logs")
            appendLine("请将生成的 `veimind-report-*.zip` 拖入下方附件区上传。")
        }
        return "$GITHUB_ISSUES_NEW_URL?title=${encodeQueryValue(title)}&body=${encodeQueryValue(shortBody)}"
    }
}
