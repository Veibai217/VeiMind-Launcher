package io.github.veibai.vml.data.repo

import android.content.Context
import io.github.veibai.vml.core.net.Http
import io.github.veibai.vml.core.net.MirrorManager
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.data.model.ModListing
import io.github.veibai.vml.data.model.ModReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ModIndexState(
    val mods: List<ModListing> = emptyList(),
    val loading: Boolean = false,
    val usingCache: Boolean = false,
    val error: String? = null
)

data class ResolvedModDownload(
    val urls: List<String>,
    val suggestedFileName: String,
    val isArchiveJar: Boolean,
    val warningOnlyDexed: Boolean = false
)

/**
 * Mod index from Anuken/MindustryMods `mods.json` and GitHub release/branch download resolution.
 *
 * Source-verified behavior (Mindustry ModsDialog):
 *  - Non-Java mods install from GitHub source zipball (`zipball/<branch>`).
 *  - Java mods install from GitHub Release `.jar` assets; Mindustry's official Android build
 *    prefers `dexed*.jar` (contains classes.dex), whereas HotSpot JVM needs `.class` bytecode,
 *    so we prefer non-`dexed` .jar files for desktop JAR execution.
 */
class ModRepository(private val context: Context) {

    private val appContext = context.applicationContext
    private val mirror = MirrorManager.get(appContext)
    private val cacheDir = File(appContext.filesDir, "cache").apply { mkdirs() }
    private val cacheFile = File(cacheDir, "mods_index.json")
    private val mutex = Mutex()

    private val _state = MutableStateFlow(ModIndexState())
    val state: StateFlow<ModIndexState> = _state.asStateFlow()

    suspend fun load(forceRefresh: Boolean = false) {
        mutex.withLock {
            if (!forceRefresh && _state.value.mods.isNotEmpty()) return@withLock
            if (!forceRefresh) {
                val cached = readCache()
                if (cached != null && System.currentTimeMillis() - cached.first < CACHE_TTL_MS) {
                    _state.value = ModIndexState(cached.second, loading = false, usingCache = false)
                    return@withLock
                }
            }

            _state.value = _state.value.copy(loading = true, error = null)
            try {
                val urls = mirror.candidates(INDEX_URL)
                val text = Http.fetchText(urls, timeoutMs = 20_000)
                val mods = parseMods(text)
                if (mods.isEmpty()) throw IllegalStateException("Mod index returned 0 entries")
                cacheFile.writeText(text)
                _state.value = ModIndexState(mods = mods, loading = false, usingCache = false)
            } catch (t: Throwable) {
                val cached = readCache()
                if (cached != null) {
                    _state.value = ModIndexState(
                        mods = cached.second,
                        loading = false,
                        usingCache = true,
                        error = t.message ?: t.toString()
                    )
                } else {
                    _state.value = ModIndexState(
                        mods = emptyList(),
                        loading = false,
                        usingCache = false,
                        error = t.message ?: t.toString()
                    )
                }
            }
        }
    }

    private fun readCache(): Pair<Long, List<ModListing>>? {
        if (!cacheFile.isFile) return null
        val time = cacheFile.lastModified()
        val mods = parseMods(cacheFile.readText())
        return Pair(time, mods)
    }

    fun parseMods(text: String): List<ModListing> {
        val arr = JSONArray(text.trim())
        val list = ArrayList<ModListing>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val tagsArr = o.optJSONArray("tags")
            val tags = ArrayList<String>()
            if (tagsArr != null) for (j in 0 until tagsArr.length()) {
                tagsArr.optString(j)?.takeIf { it.isNotBlank() }?.let { tags.add(it) }
            }

            val relsObj = o.optJSONObject("releases")
            val rels = HashMap<String, ModReleaseInfo>()
            if (relsObj != null) {
                val keys = relsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val ro = relsObj.optJSONObject(k)
                    if (ro != null) rels[k] = ModReleaseInfo(ro.optString("id", ""), ro.optString("version", ""))
                }
            }

            val repo = o.optString("repo", "")
            if (repo.isBlank()) continue
            list.add(
                ModListing(
                    repo = repo,
                    name = o.optString("name", repo.substringAfterLast('/')),
                    internalName = o.optString("internalName", repo.substringAfterLast('/')),
                    author = o.optString("author", ""),
                    lastUpdated = o.optString("lastUpdated", ""),
                    description = o.optString("description", ""),
                    minGameVersion = o.optString("minGameVersion", "0"),
                    version = o.optString("version", ""),
                    iconHash = o.optString("iconHash", ""),
                    hasScripts = o.optBoolean("hasScripts", false),
                    hasJava = o.optBoolean("hasJava", false),
                    legacyCompatible = o.optBoolean("legacyCompatible", false),
                    tags = tags,
                    stars = o.optInt("stars", 0),
                    releases = rels
                )
            )
        }
        return list
    }

    /**
     * Resolves candidate download URLs and output filename for a mod.
     * [preferJavaJar] is true for JVM desktop instances (non-dexed .jar needed for .class loading).
     */
    suspend fun resolveDownload(mod: ModListing): ResolvedModDownload = withContext(Dispatchers.IO) {
        val safeRepoName = mod.repo.replace('/', '_')
        val preferredReleaseId = mod.releases.values.firstOrNull()?.id

        if (mod.hasJava) {
            val releaseCandidates = mutableListOf<String>()
            if (!preferredReleaseId.isNullOrBlank()) {
                releaseCandidates.add("https://api.github.com/repos/${mod.repo}/releases/$preferredReleaseId")
            }
            releaseCandidates.add("https://api.github.com/repos/${mod.repo}/releases/latest")

            for (api in releaseCandidates) {
                try {
                    val json = Http.fetchText(mirror.candidates(api), headers = mapOf("Accept" to "application/vnd.github+json"))
                    val obj = JSONObject(json)
                    val assets = obj.optJSONArray("assets") ?: JSONArray()
                    val jars = ArrayList<Triple<String, String, Boolean>>() // name, url, isDexed
                    var zipball = obj.optString("zipball_url", "")
                    val tag = obj.optString("tag_name", "").ifBlank { mod.version.ifBlank { "mod" } }

                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val name = a.optString("name", "")
                        val url = a.optString("browser_download_url", "")
                        if (name.endsWith(".jar", ignoreCase = true) && url.isNotBlank()) {
                            jars.add(Triple(name, url, name.startsWith("dexed", ignoreCase = true)))
                        } else if (zipball.isBlank() && name.endsWith(".zip", ignoreCase = true) && url.isNotBlank()) {
                            jars.add(Triple(name, url, false))
                        }
                    }

                    // Prefer non-dexed .jar (contains JVM .class files), then any non-dexed .zip, then dexed fallback
                    val nonDexedJar = jars.firstOrNull { it.first.endsWith(".jar", true) && !it.third }
                    val nonDexedZip = jars.firstOrNull { it.first.endsWith(".zip", true) && !it.third }
                    val chosen = nonDexedJar ?: nonDexedZip ?: jars.firstOrNull()
                    if (chosen != null) {
                        val dlName = chosen.first
                        return@withContext ResolvedModDownload(
                            urls = mirror.candidates(chosen.second),
                            suggestedFileName = sanitizeFileName(dlName),
                            isArchiveJar = dlName.endsWith(".jar", true),
                            warningOnlyDexed = chosen.third
                        )
                    }

                    if (zipball.isNotBlank()) {
                        return@withContext ResolvedModDownload(
                            urls = mirror.candidates(zipball),
                            suggestedFileName = sanitizeFileName("$safeRepoName-$tag.zip"),
                            isArchiveJar = false
                        )
                    }
                } catch (_: Throwable) {
                    // Try next release endpoint or branch fallback
                }
            }
        }

        // Script / content mods (and Java release fallback): download branch zipball via GitHub API
        // plus direct github archive links via mirrors (avoids API rate limits).
        val branches = mutableListOf("main", "master")
        try {
            val info = JSONObject(Http.fetchText(mirror.candidates("https://api.github.com/repos/${mod.repo}")))
            val defaultBranch = info.optString("default_branch", "")
            if (defaultBranch.isNotBlank()) branches.add(0, defaultBranch)
        } catch (_: Throwable) {
        }

        val candidateUrls = LinkedHashSet<String>()
        for (b in branches.distinct().take(3)) {
            val apiZipball = "https://api.github.com/repos/${mod.repo}/zipball/$b"
            candidateUrls.addAll(mirror.candidates(apiZipball))
            val directArchive = "https://github.com/${mod.repo}/archive/refs/heads/$b.zip"
            candidateUrls.addAll(mirror.candidates(directArchive))
        }

        ResolvedModDownload(
            urls = candidateUrls.toList(),
            suggestedFileName = sanitizeFileName("$safeRepoName.zip"),
            isArchiveJar = false
        )
    }

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").let {
            if (it.endsWith(".jar", true) || it.endsWith(".zip", true)) it else "$it.zip"
        }

    companion object {
        const val INDEX_URL = "https://raw.githubusercontent.com/Anuken/MindustryMods/master/mods.json"
        private const val CACHE_TTL_MS = 30L * 60L * 1000L

        @Volatile private var instance: ModRepository? = null
        fun get(context: Context): ModRepository =
            instance ?: synchronized(this) {
                instance ?: ModRepository(context.applicationContext).also { instance = it }
            }
    }
}
