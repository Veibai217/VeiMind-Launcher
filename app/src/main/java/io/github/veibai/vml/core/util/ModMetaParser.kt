package io.github.veibai.vml.core.util

import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

enum class ModKind { JAVA, SCRIPT, CONTENT, UNKNOWN }

data class LocalModMeta(
    val name: String,
    val displayName: String,
    val internalName: String,
    val version: String,
    val author: String,
    val description: String,
    val minGameVersion: String,
    val repo: String,
    val mainClass: String?,
    val isJava: Boolean,
    val hasScripts: Boolean,
    val kind: ModKind
) {
    /** Exact key Mindustry `LoadedMod` uses (`meta.name.toLowerCase(Locale.ROOT).replace(" ", "-")`). */
    val baseName: String get() = SettingsBin.modBaseName(name)
}

object ModMetaParser {

    private val META_NAMES = setOf("mod.json", "mod.hjson", "plugin.json", "plugin.hjson")

    /**
     * Reads mod metadata from a .jar / .zip mod package. Supports archives with a single
     * root folder (GitHub source zipballs), matching Mindustry `Mods.resolveRoot`.
     */
    fun parseArchive(file: File): LocalModMeta? {
        if (!file.isFile) return null
        return runCatching {
            ZipFile(file).use { zip ->
                val entries = zip.entries().asSequence().map { it.name }.toList()
                val rootPrefix = detectRootPrefix(entries)
                val metaEntry = findMetaEntry(entries, rootPrefix)
                val text = metaEntry?.let { entry ->
                    zip.getInputStream(zip.getEntry(entry)).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                val parsed = text?.let { parseMetaText(it) } ?: LocalModMeta(
                    name = file.nameWithoutExtension, displayName = file.nameWithoutExtension,
                    internalName = file.nameWithoutExtension.lowercase(Locale.ROOT).replace(" ", "-"),
                    version = "", author = "", description = "", minGameVersion = "",
                    repo = "", mainClass = null, isJava = false, hasScripts = false, kind = ModKind.UNKNOWN
                )

                val prefix = rootPrefix ?: ""
                val hasClassesDex = entries.any { it == "${prefix}classes.dex" || it.endsWith("/classes.dex") && it.count { c -> c == '/' } <= 1 }
                val hasClassFiles = entries.take(5000).any { it.endsWith(".class") && !it.startsWith("META-INF/") }
                val hasScripts = entries.any { it.endsWith("scripts/main.js") || it.endsWith(".js") && it.contains("scripts/") }
                val isJava = parsed.isJava || parsed.mainClass != null || hasClassesDex || hasClassFiles
                val kind = when {
                    isJava -> ModKind.JAVA
                    hasScripts -> ModKind.SCRIPT
                    else -> ModKind.CONTENT
                }
                parsed.copy(isJava = isJava, hasScripts = hasScripts, kind = kind)
            }
        }.getOrNull()
    }

    private fun detectRootPrefix(entries: List<String>): String? {
        val roots = HashSet<String>()
        var hasRootFiles = false
        for (e in entries) {
            val clean = e.replace('\\', '/').trim('/')
            if (clean.isEmpty()) continue
            val slash = clean.indexOf('/')
            if (slash < 0) {
                hasRootFiles = true
                break
            } else {
                roots.add(clean.substring(0, slash))
            }
        }
        if (!hasRootFiles && roots.size == 1) {
            val dir = roots.first() + "/"
            // Only unwrap if meta file is inside that folder
            if (entries.any { it.removePrefix(dir) in META_NAMES }) return dir
        }
        return null
    }

    private fun findMetaEntry(entries: List<String>, prefix: String?): String? {
        val p = prefix.orEmpty()
        for (name in META_NAMES) {
            val candidate = p + name
            if (candidate in entries) return candidate
        }
        return null
    }

    fun parseMetaText(text: String): LocalModMeta {
        val json: JSONObject? = runCatching { JSONObject(text) }.getOrNull()
        val fields: Map<String, String> = if (json != null) {
            val m = HashMap<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = json.opt(k)
                if (v != null && v != JSONObject.NULL) m[k] = v.toString()
            }
            m
        } else {
            parseHjsonFields(text)
        }

        val rawName = fields["name"]?.takeIf { it.isNotBlank() } ?: "unnamed-mod"
        val cleanName = stripColorTags(rawName).trim()
        val displayName = (fields["displayName"]?.takeIf { it.isNotBlank() }?.let { stripColorTags(it) }) ?: cleanName
        val internalName = (fields["internalName"]?.takeIf { it.isNotBlank() })
            ?: cleanName.lowercase(Locale.ROOT).replace(" ", "")
        val minGame = fields["minGameVersion"] ?: "0"
        val mainClass = fields["main"]?.takeIf { it.isNotBlank() }
        val isJavaFlag = fields["java"]?.equals("true", ignoreCase = true) == true
        val kind = if (isJavaFlag || mainClass != null) ModKind.JAVA else ModKind.CONTENT

        return LocalModMeta(
            name = cleanName,
            displayName = displayName,
            internalName = internalName,
            version = fields["version"] ?: "",
            author = fields["author"] ?: "",
            description = stripColorTags(fields["description"] ?: ""),
            minGameVersion = minGame,
            repo = fields["repo"] ?: "",
            mainClass = mainClass,
            isJava = isJavaFlag,
            hasScripts = false,
            kind = kind
        )
    }

    private fun stripColorTags(s: String): String = s.replace(Regex("\\[[^\\]]*\\]"), "")

    /**
     * Minimal HJSON scalar field extractor for Mindustry mod.hjson files.
     * Handles quoted strings, unquoted single-line values, comments and booleans/numbers.
     */
    fun parseHjsonFields(text: String): Map<String, String> {
        val out = HashMap<String, String>()
        val regex = Regex("""(?m)^\s*"?([A-Za-z0-9_.-]+)"?\s*:\s*(?:"((?:\\.|[^"\\])*)"|'([^']*)'|([^\n#]+))""")
        for (m in regex.findAll(text)) {
            val key = m.groupValues[1]
            val value = when {
                m.groupValues[2].isNotEmpty() -> m.groupValues[2]
                    .replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\")
                m.groupValues[3].isNotEmpty() -> m.groupValues[3]
                else -> m.groupValues[4].trim().trimEnd(',')
            }
            if (!out.containsKey(key)) out[key] = value
        }
        return out
    }
}
