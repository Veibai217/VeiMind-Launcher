package io.github.veibai.vml.data.repo

import android.content.Context
import io.github.veibai.vml.core.prefs.SettingsStore
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.data.model.DataDirPolicy
import io.github.veibai.vml.data.model.GameInstance
import io.github.veibai.vml.ui.notify.UiNotifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * Owns installed game instances and their isolated POSIX data directories.
 */
class InstanceRepository(private val context: Context) {

    private val appContext = context.applicationContext
    private val settingsStore = SettingsStore.get(appContext)
    private val indexFile = File(appContext.filesDir, "instances.json")

    private val _instances = MutableStateFlow<List<GameInstance>>(emptyList())
    val instances: StateFlow<List<GameInstance>> = _instances.asStateFlow()

    private val lock = Any()

    init {
        refresh()
        // Migrate legacy private instance data to /storage/emulated/0/Android/data/<pkg> in background
        Thread {
            for (inst in _instances.value) {
                migrateInstanceIfNeeded(inst)
            }
        }.apply { isDaemon = true; name = "vml-data-migration" }.start()
    }

    private fun migrateInstanceIfNeeded(inst: GameInstance) {
        val target = inst.resolveDataDir(appContext)
        val legacy = inst.legacyPrivateDataDir(appContext)
        PublicDataStorage.migrateInstanceIfNeeded(appContext, inst.id, legacy, target)
    }

    fun refresh() {
        synchronized(lock) {
            val map = LinkedHashMap<String, GameInstance>()
            runCatching {
                if (indexFile.isFile) {
                    val arr = JSONArray(indexFile.readText())
                    for (i in 0 until arr.length()) {
                        val inst = GameInstance.fromJson(arr.getJSONObject(i))
                        if (inst.id.isNotBlank()) map[inst.id] = inst
                    }
                }
            }

            // Also discover instance folders written manually or by prior versions
            val root = File(appContext.filesDir, "instances")
            root.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
                if (!map.containsKey(dir.name)) {
                    val meta = File(dir, "instance.json")
                    if (meta.isFile) {
                        runCatching { map[dir.name] = GameInstance.fromJson(org.json.JSONObject(meta.readText())) }
                    } else if (File(dir, "Mindustry.jar").isFile) {
                        val inst = GameInstance(
                            id = dir.name,
                            displayName = dir.name.replace('_', '.').trimEnd('.'),
                            tagName = dir.name
                        )
                        map[dir.name] = inst
                    }
                }
            }

            _instances.value = map.values.sortedByDescending { it.createdAt }
            persistLocked()
        }
    }

    private fun persistLocked() {
        runCatching {
            val arr = JSONArray()
            _instances.value.forEach { arr.put(it.toJson()) }
            val tmp = File(appContext.filesDir, ".instances.tmp.json")
            tmp.writeText(arr.toString(2))
            if (!tmp.renameTo(indexFile)) {
                tmp.copyTo(indexFile, overwrite = true)
                tmp.delete()
            }
            _instances.value.forEach { inst ->
                runCatching {
                    val root = inst.rootDir(appContext)
                    root.mkdirs()
                    File(root, "instance.json").writeText(inst.toJson().toString(2))
                }
            }
        }
    }

    fun getInstance(id: String?): GameInstance? = _instances.value.firstOrNull { it.id == id }

    fun selectedInstance(): GameInstance? {
        val sel = settingsStore.current.selectedInstanceId
        return getInstance(sel) ?: _instances.value.firstOrNull()
    }

    fun selectInstance(id: String?) {
        settingsStore.update { it.copy(selectedInstanceId = id) }
    }

    /**
     * Creates and registers a new instance by copying [sourceJar] into the instance folder.
     */
    suspend fun createFromJar(
        sourceJar: File,
        tagName: String,
        displayName: String? = null,
        javaVersion: Int = settingsStore.current.defaultJavaVersion
    ): GameInstance = withContext(Dispatchers.IO) {
        require(sourceJar.isFile && sourceJar.length() > 0) { "Source JAR does not exist or is empty" }

        val baseId = VersionUtil.sanitizeId(tagName.ifBlank { sourceJar.nameWithoutExtension })
        val id = synchronized(lock) {
            var candidate = baseId
            var suffix = 2
            while (getInstance(candidate) != null) {
                candidate = "${baseId}_$suffix"
                suffix++
            }
            candidate
        }

        val root = File(appContext.filesDir, "instances/$id")
        val dataDir = File(root, "data")
        for (sub in listOf("mods", "saves", "maps", "schematics", "screenshots", "crashes")) {
            File(dataDir, sub).mkdirs()
        }
        root.mkdirs()

        val destJar = File(root, "Mindustry.jar")
        val tmpJar = File(root, ".importing.jar")
        if (tmpJar.exists()) tmpJar.delete()
        sourceJar.inputStream().use { input -> tmpJar.outputStream().use { input.copyTo(it) } }
        if (!tmpJar.renameTo(destJar)) {
            tmpJar.copyTo(destJar, overwrite = true)
            tmpJar.delete()
        }

        val inst = GameInstance(
            id = id,
            displayName = displayName?.takeIf { it.isNotBlank() } ?: tagName,
            tagName = tagName.ifBlank { "custom" },
            jarFileName = destJar.name,
            dataPolicy = DataDirPolicy.ISOLATED,
            ramMb = 0,
            jvmArgs = "",
            gameArgs = "",
            useMobileUi = settingsStore.current.defaultMobileUi,
            disableAudio = settingsStore.current.disableAudio,
            javaVersion = javaVersion
        )

        synchronized(lock) {
            _instances.value = (listOf(inst) + _instances.value.filter { it.id != id })
            persistLocked()
        }
        selectInstance(inst.id)
        inst
    }

    suspend fun replaceJar(id: String, sourceJar: File): Boolean = withContext(Dispatchers.IO) {
        val inst = getInstance(id) ?: return@withContext false
        if (!sourceJar.isFile) return@withContext false
        val dest = inst.jarFile(appContext)
        val tmp = File(dest.parentFile, ".replace.jar")
        sourceJar.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        val ok = if (tmp.renameTo(dest)) true else {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
            true
        }
        if (ok) updateInstance(id) { it.copy() }
        ok
    }

    fun updateInstance(id: String, transform: (GameInstance) -> GameInstance): GameInstance? {
        var result: GameInstance? = null
        synchronized(lock) {
            _instances.value = _instances.value.map {
                if (it.id == id) transform(it).also { updated -> result = updated } else it
            }
            persistLocked()
        }
        return result
    }

    fun deleteInstance(id: String, deleteData: Boolean) {
        synchronized(lock) {
            val inst = getInstance(id)
            if (inst != null && deleteData) {
                // Only delete app-owned directories; never delete user custom external folders.
                if (inst.dataPolicy == DataDirPolicy.ISOLATED) {
                    val publicData = PublicDataStorage.instanceDataDir(appContext, inst.id)
                    if (PublicDataStorage.isExternalPublicDir(publicData, appContext) && publicData.exists()) {
                        publicData.deleteRecursively()
                    }
                }
                val ownedData = File(inst.rootDir(appContext), "data")
                if (ownedData.exists()) ownedData.deleteRecursively()
                PublicDataStorage.clearMigrationFlag(appContext, inst.id)
                inst.rootDir(appContext).deleteRecursively()
            } else if (inst != null) {
                // Keep data on disk if user opted out, but remove JAR to free 80MB if inside root
            }
            _instances.value = _instances.value.filter { it.id != id }
            persistLocked()
        }
        if (settingsStore.current.selectedInstanceId == id) {
            selectInstance(_instances.value.firstOrNull()?.id)
        }
    }

    /**
     * Returns a writable POSIX data directory for the JVM, creating Mindustry subfolders.
     * If a CUSTOM path is not writable on this device, safely falls back to isolated dir
     * and notifies the user instead of letting the game run with broken file access.
     */
    fun prepareWritableDataDir(instance: GameInstance): Pair<File, Boolean> {
        migrateInstanceIfNeeded(instance)
        val resolved = instance.resolveDataDir(appContext)
        val usedFallback = mutableListOf(false)
        val dir = ensureDataDirWritable(resolved) ?: run {
            usedFallback.add(true)
            val fallback = File(instance.rootDir(appContext), "data")
            ensureDataDirWritable(fallback) ?: File(appContext.filesDir, "instances/${instance.id}/data").apply { mkdirs() }
        }
        for (sub in listOf("mods", "saves", "maps", "schematics", "screenshots", "crashes", "tmp")) {
            File(dir, sub).mkdirs()
        }
        if (usedFallback.isNotEmpty()) {
            UiNotifier.show(
                title = appContext.getString(io.github.veibai.vml.R.string.inst_data_dir),
                message = appContext.getString(io.github.veibai.vml.R.string.inst_data_dir_warning) +
                    "\n" + resolved.absolutePath,
                level = io.github.veibai.vml.ui.notify.NoticeLevel.WARNING
            )
        }
        return Pair(dir, usedFallback.isNotEmpty())
    }

    private fun ensureDataDirWritable(dir: File): File? {
        return try {
            if (!dir.exists() && !dir.mkdirs()) return null
            if (!dir.isDirectory || !dir.canWrite()) return null
            // Probe write access
            val probe = File(dir, ".write_probe_${System.nanoTime()}")
            probe.writeText("ok")
            probe.delete()
            dir
        } catch (t: Throwable) {
            null
        }
    }

    data class InstanceSummary(
        val modCount: Int,
        val saveCount: Int,
        val mapCount: Int,
        val schematicCount: Int,
        val totalBytes: Long
    )

    /** Merges playtime and lastPlayedAt recorded by the isolated :game process. */
    fun syncSessionResults() {
        synchronized(lock) {
            var changed = false
            val updated = _instances.value.map { inst ->
                try {
                    val marker = File(inst.resolveDataDir(appContext), "veimind-last-session.json")
                    if (marker.isFile) {
                        val o = org.json.JSONObject(marker.readText())
                        val endedAt = o.optLong("endedAt", 0L)
                        val startedAt = o.optLong("startedAt", 0L)
                        val dur = o.optLong("durationSeconds", 0L)
                        if (endedAt > inst.lastPlayedAt && dur > 0L) {
                            changed = true
                            val lastStart = if (startedAt > 0L) startedAt else endedAt
                            inst.copy(lastPlayedAt = lastStart, playTimeSeconds = inst.playTimeSeconds + dur.coerceAtMost(86400L))
                        } else inst
                    } else inst
                } catch (_: Throwable) { inst }
            }
            if (changed) {
                _instances.value = updated
                persistLocked()
            }
        }
    }

    suspend fun computeSummary(instance: GameInstance): InstanceSummary = withContext(Dispatchers.IO) {
        val dir = instance.resolveDataDir(appContext)
        fun countFiles(sub: String, ext: String? = null): Int {
            val d = File(dir, sub)
            if (!d.isDirectory) return 0
            return d.listFiles()?.count { f ->
                if (f.isDirectory) true else {
                    ext == null || f.name.lowercase().endsWith(ext)
                }
            } ?: 0
        }
        val size = runCatching { dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
        InstanceSummary(
            modCount = countFiles("mods"),
            saveCount = countFiles("saves", ".msav"),
            mapCount = countFiles("maps", ".msav"),
            schematicCount = countFiles("schematics", ".msch"),
            totalBytes = size
        )
    }

    companion object {
        @Volatile private var instance: InstanceRepository? = null
        fun get(context: Context): InstanceRepository =
            instance ?: synchronized(this) {
                instance ?: InstanceRepository(context.applicationContext).also { instance = it }
            }
    }
}
