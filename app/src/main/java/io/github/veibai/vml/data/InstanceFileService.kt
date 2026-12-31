package io.github.veibai.vml.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.veibai.vml.core.util.LocalModMeta
import io.github.veibai.vml.core.util.ModMetaParser
import io.github.veibai.vml.core.util.SettingsBin
import io.github.veibai.vml.core.util.ZipUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

enum class InstanceFileCategory(val dirName: String) {
    MODS("mods"),
    SAVES("saves"),
    MAPS("maps"),
    SCHEMATICS("schematics")
}

data class InstanceFileItem(
    val name: String,
    val relativePath: String,
    val file: File,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val modMeta: LocalModMeta? = null,
    val enabled: Boolean = true
)

data class PlayerProfile(
    val name: String,
    val uuid: String
)

/**
 * Manages mods, saves, maps and schematics inside an instance's POSIX data directory,
 * plus player profile keys stored in Arc's settings.bin.
 */
class InstanceFileService(private val context: Context) {

    suspend fun listItems(dataDir: File, category: InstanceFileCategory): List<InstanceFileItem> =
        withContext(Dispatchers.IO) {
            val dir = File(dataDir, category.dirName)
            dir.mkdirs()
            val settings = runCatching { SettingsBin.read(File(dataDir, SettingsBin.FILE_NAME)) }
                .getOrElse { SettingsBin.empty() }

            val files = dir.listFiles()?.filterNot { it.name.startsWith(".") }?.sortedWith(
                compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() }
            ).orEmpty()

            files.map { f ->
                if (category == InstanceFileCategory.MODS) {
                    val meta = if (f.isDirectory) parseFolderMod(f) else ModMetaParser.parseArchive(f)
                    val enableName = meta?.name ?: f.nameWithoutExtension
                    InstanceFileItem(
                        name = meta?.displayName?.takeIf { it.isNotBlank() } ?: f.nameWithoutExtension,
                        relativePath = f.name,
                        file = f,
                        isDirectory = f.isDirectory,
                        sizeBytes = fileOrTreeSize(f),
                        lastModified = f.lastModified(),
                        modMeta = meta,
                        enabled = settings.getBool(SettingsBin.modEnabledKey(enableName), true)
                    )
                } else {
                    InstanceFileItem(
                        name = f.name,
                        relativePath = f.name,
                        file = f,
                        isDirectory = f.isDirectory,
                        sizeBytes = fileOrTreeSize(f),
                        lastModified = f.lastModified()
                    )
                }
            }
        }

    private fun parseFolderMod(dir: File): LocalModMeta? {
        for (name in listOf("mod.json", "mod.hjson", "plugin.json", "plugin.hjson")) {
            val f = File(dir, name)
            if (f.isFile) {
                val meta = runCatching { ModMetaParser.parseMetaText(f.readText()) }.getOrNull()
                if (meta != null) {
                    val hasMainClass = dir.listFiles()?.any { it.name.endsWith(".class") } == true
                    return meta.copy(isJava = meta.isJava || hasMainClass)
                }
            }
        }
        return null
    }

    private fun fileOrTreeSize(f: File): Long {
        return if (f.isFile) f.length() else runCatching { f.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
    }

    suspend fun setModEnabled(dataDir: File, item: InstanceFileItem, enabled: Boolean) =
        withContext(Dispatchers.IO) {
            val metaName = item.modMeta?.name ?: item.file.nameWithoutExtension
            val sf = File(dataDir, SettingsBin.FILE_NAME)
            val settings = runCatching { SettingsBin.read(sf) }.getOrElse { SettingsBin.empty() }
            settings.setModEnabled(metaName, enabled)
            settings.write(sf)
        }

    suspend fun importUris(dataDir: File, category: InstanceFileCategory, uris: List<Uri>): Int =
        withContext(Dispatchers.IO) {
            val targetDir = File(dataDir, category.dirName).apply { mkdirs() }
            var count = 0
            for (uri in uris) {
                val rawName = queryDisplayName(context, uri) ?: "${System.currentTimeMillis()}.bin"
                val safeName = sanitizeFileName(rawName)
                val dest = File(targetDir, safeName).canonicalFile
                val rootCanon = targetDir.canonicalFile
                if (!dest.path.startsWith(rootCanon.path + File.separator)) continue

                context.contentResolver.openInputStream(uri)?.use { input ->
                    File(dest.path + ".part").let { tmp ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                        if (dest.exists()) dest.delete()
                        tmp.renameTo(dest)
                    }
                }
                count++
            }
            count
        }

    suspend fun importJarAsReplacement(destJar: File, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            destJar.parentFile?.mkdirs()
            val tmp = File(destJar.parentFile, ".jar_importing.tmp")
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out) }
            } ?: return@withContext false
            if (destJar.exists()) destJar.delete()
            tmp.renameTo(destJar)
        }.getOrDefault(false)
    }

    suspend fun deleteItems(items: List<InstanceFileItem>): Int = withContext(Dispatchers.IO) {
        var count = 0
        for (item in items) {
            if (item.file.deleteRecursively()) count++
        }
        count
    }

    /**
     * Exports selected items. If exactly 1 non-directory item is selected, exports raw bytes
     * (preserves .msav/.jar/.msch extension); otherwise exports a ZIP archive.
     */
    suspend fun exportItems(items: List<InstanceFileItem>, category: InstanceFileCategory, output: OutputStream) =
        withContext(Dispatchers.IO) {
            if (items.size == 1 && !items[0].isDirectory) {
                items[0].file.inputStream().use { input -> input.copyTo(output) }
                output.flush()
            } else {
                // Build a temp staging folder so zip paths preserve category subfolder
                val staging = File(context.cacheDir, "export_stage_${System.nanoTime()}")
                try {
                    for (item in items) {
                        val dest = File(staging, "${category.dirName}/${item.relativePath}")
                        if (item.isDirectory) {
                            dest.mkdirs()
                            item.file.copyRecursively(dest, overwrite = true)
                        } else {
                            dest.parentFile?.mkdirs()
                            item.file.copyTo(dest, overwrite = true)
                        }
                    }
                    ZipUtils.zipPaths(staging, items.map { "${category.dirName}/${it.relativePath}" }, output)
                } finally {
                    staging.deleteRecursively()
                }
            }
        }

    fun exportDisplayName(items: List<InstanceFileItem>, category: InstanceFileCategory): String {
        return if (items.size == 1 && !items[0].isDirectory) {
            items[0].file.name
        } else {
            "export_${category.dirName}_${System.currentTimeMillis() / 1000}.zip"
        }
    }

    suspend fun exportBackupZip(dataDir: File, output: OutputStream) = withContext(Dispatchers.IO) {
        val rels = ArrayList<String>()
        for (sub in listOf("mods", "saves", "maps", "schematics", "screenshots", SettingsBin.FILE_NAME)) {
            val f = File(dataDir, sub)
            if (f.exists()) rels.add(sub)
        }
        if (rels.isEmpty()) throw IOException("Nothing to backup yet (directory is empty)")
        ZipUtils.zipPaths(dataDir, rels, output)
    }

    suspend fun restoreBackupZip(dataDir: File, uri: Uri): Long = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open selected backup")
        input.use { ZipUtils.extractZip(it, dataDir, maxTotalBytes = ZipUtils.MAX_UNCOMPRESSED_TOTAL) }
    }

    fun readProfile(dataDir: File): PlayerProfile {
        val s = runCatching { SettingsBin.read(File(dataDir, SettingsBin.FILE_NAME)) }.getOrNull()
        return PlayerProfile(
            name = s?.getString("name", "") ?: "",
            uuid = s?.getString("uuid", "") ?: ""
        )
    }

    suspend fun writeProfile(dataDir: File, name: String, uuid: String) = withContext(Dispatchers.IO) {
        val sf = File(dataDir, SettingsBin.FILE_NAME)
        val s = runCatching { SettingsBin.read(sf) }.getOrElse { SettingsBin.empty() }
        if (name.isNotBlank()) s.put("name", name)
        if (uuid.isNotBlank()) s.put("uuid", uuid)
        s.write(sf)
    }

    companion object {
        fun sanitizeFileName(name: String): String {
            val base = File(name).name
                .replace(Regex("[\\\\/:*?\"<>|\u0000]"), "_")
                .trim()
            return if (base.isEmpty() || base == "." || base == "..") "file_${System.currentTimeMillis()}.bin" else base.take(120)
        }

        fun queryDisplayName(context: Context, uri: Uri): String? {
            return runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
        }

        fun guessMime(fileName: String): String = when {
            fileName.endsWith(".jar", true) -> "application/java-archive"
            fileName.endsWith(".zip", true) -> "application/zip"
            fileName.endsWith(".msav", true) -> "application/octet-stream"
            fileName.endsWith(".msch", true) -> "application/octet-stream"
            fileName.endsWith(".json", true) -> "application/json"
            fileName.endsWith(".txt", true) || fileName.endsWith(".log", true) -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}
