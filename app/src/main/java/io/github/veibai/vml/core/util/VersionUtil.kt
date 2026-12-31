package io.github.veibai.vml.core.util

import java.util.Locale

/**
 * Version helpers for Mindustry tags and VeiMind's Official-/Beta- version naming.
 */
object VersionUtil {

    /**
     * Extracts numeric Mindustry build (e.g. v160.9 -> 160.9, v146 -> 146.0).
     * Non-numeric tags such as bleeding-edge branch tags return null.
     */
    fun extractBuildNumber(tag: String): Double? {
        val m = Regex("""v?(\d+(?:\.\d+)?)""").find(tag.trim())
        return m?.groupValues?.get(1)?.toDoubleOrNull()
    }

    /**
     * Extracts the YYYYmmdd code from Official-20261231 / Beta-20261231 strings.
     */
    fun extractOfficialDateCode(versionName: String): Int? {
        val m = Regex("""(?:Official|Beta)-(\d{8})""").find(versionName)
        return m?.groupValues?.get(1)?.toIntOrNull()
    }

    /**
     * Semantic-ish numeric segment comparison for tags like 1.2.3 / v1.10 / Official-20261231.
     */
    fun compareVersions(a: String, b: String): Int {
        val da = extractOfficialDateCode(a)
        val db = extractOfficialDateCode(b)
        if (da != null && db != null && da != db) return da.compareTo(db)

        val cleanA = a.trim().removePrefix("v").removePrefix("Official-").removePrefix("Beta-")
        val cleanB = b.trim().removePrefix("v").removePrefix("Official-").removePrefix("Beta-")
        val segA = cleanA.split(Regex("[.\\-_+]")).mapNotNull { it.toIntOrNull() }
        val segB = cleanB.split(Regex("[.\\-_+]")).mapNotNull { it.toIntOrNull() }
        val max = maxOf(segA.size, segB.size)
        for (i in 0 until max) {
            val va = segA.getOrElse(i) { 0 }
            val vb = segB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return a.compareTo(b, ignoreCase = true).let { if (it == 0) 0 else 0 }
    }

    /**
     * Checks whether [remoteTag] is newer than current [currentVersionName] and [currentVersionCode].
     * Handles both Official-/Beta- naming and semver tags (e.g. v1.0.2).
     */
    fun isNewerVersion(remoteTag: String, currentVersionName: String, currentVersionCode: Int): Boolean {
        val rDate = extractOfficialDateCode(remoteTag)
        val cDate = extractOfficialDateCode(currentVersionName)
        if (rDate != null && cDate != null) {
            if (rDate != cDate) return rDate > cDate
            return remoteTag.trim() != currentVersionName.trim() && compareVersions(remoteTag, currentVersionName) > 0
        }
        val cmp = compareVersions(remoteTag, currentVersionName)
        if (cmp != 0) return cmp > 0
        // Also compare pure trailing integer build numbers (e.g. tag "102" vs versionCode)
        val nums = Regex("""\d+""").findAll(remoteTag).map { it.value.toIntOrNull() ?: 0 }.toList()
        if (nums.isNotEmpty() && remoteTag.none { it == '.' }) {
            val n = nums.last()
            if (n in 1000..Integer.MAX_VALUE) return n > currentVersionCode
        }
        return false
    }

    /**
     * Formats ISO timestamp ("2026-12-22T07:03:00Z") into readable "2026-12-22 07:03" without network.
     */
    fun formatIsoShort(iso: String?): String {
        if (iso.isNullOrBlank()) return "-"
        val clean = iso.replace('T', ' ').removeSuffix("Z")
        return clean.take(16).ifBlank { iso.take(10) }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "-"
        return when {
            bytes >= 1_073_741_824L -> String.format(Locale.ROOT, "%.2f GB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0)
            bytes >= 1024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    fun formatDuration(seconds: Long): String {
        if (seconds <= 0) return "0m"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    /** Sanitizes user strings into filesystem-safe IDs. */
    fun sanitizeId(raw: String, fallback: String = "instance"): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.')
        return if (cleaned.isEmpty()) fallback else cleaned.take(48)
    }
}
