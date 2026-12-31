package io.github.veibai.vml.data.repo

import android.content.Context
import io.github.veibai.vml.core.net.Http
import io.github.veibai.vml.core.net.MirrorManager
import io.github.veibai.vml.data.model.GameRelease
import io.github.veibai.vml.data.model.ReleaseAsset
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

data class VersionListState(
    val releases: List<GameRelease> = emptyList(),
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val usingCache: Boolean = false,
    val usingFallbackSource: Boolean = false,
    val error: String? = null
)

/**
 * Fetches Mindustry releases from GitHub with multi-tier fallbacks so the version list
 * remains usable even when GitHub's unauthenticated API rate limit (60/hr/IP) is hit:
 *   1. GitHub REST API (2 pages x 100 items, progressive load, mirror aware).
 *   2. Local disk cache (valid for 30 minutes, or stale fallback offline).
 *   3. GitHub Releases Atom feed (no API rate limit).
 *   4. Curated official release tags (URL convention verified for official Mindustry releases).
 */
class VersionRepository(private val context: Context) {

    private val appContext = context.applicationContext
    private val mirror = MirrorManager.get(appContext)
    private val cacheDir = File(appContext.filesDir, "cache").apply { mkdirs() }
    private val cacheFile = File(cacheDir, "mindustry_releases.json")
    private val fetchMutex = Mutex()

    private val _state = MutableStateFlow(VersionListState())
    val state: StateFlow<VersionListState> = _state.asStateFlow()

    suspend fun load(forceRefresh: Boolean = false): Unit = withContext(Dispatchers.IO) {
        fetchMutex.withLock {
            if (!forceRefresh && _state.value.releases.isNotEmpty()) return@withLock
            _state.value = _state.value.copy(loading = _state.value.releases.isEmpty(), error = null)

            // Disk cache first for instant UI if fresh and not forcing refresh
            val cached = readDiskCache()
            if (!forceRefresh && cached != null && System.currentTimeMillis() - cached.first < CACHE_TTL_MS) {
                _state.value = _state.value.copy(
                    releases = cached.second, loading = false, usingCache = true, error = null
                )
                return@withLock
            }

            var networkList: List<GameRelease>? = null
            var networkError: String? = null

            try {
                networkList = fetchFromApi()
            } catch (t: Throwable) {
                networkError = t.message ?: t.toString()
            }

            if (!networkList.isNullOrEmpty()) {
                writeDiskCache(networkList)
                _state.value = VersionListState(
                    releases = networkList, loading = false, usingCache = false, error = null
                )
                return@withLock
            }

            if (cached != null) {
                _state.value = _state.value.copy(
                    releases = cached.second,
                    loading = false,
                    usingCache = true,
                    error = networkError
                )
                return@withLock
            }

            // Fallback to Atom feed (no API rate limit)
            try {
                val atomList = fetchFromAtom()
                if (atomList.isNotEmpty()) {
                    writeDiskCache(atomList)
                    _state.value = VersionListState(
                        releases = atomList,
                        loading = false,
                        usingFallbackSource = true,
                        error = networkError
                    )
                    return@withLock
                }
            } catch (t: Throwable) {
                // fall through to curated tags
            }

            val fallback = knownFallbackReleases()
            _state.value = VersionListState(
                releases = fallback,
                loading = false,
                usingFallbackSource = true,
                error = networkError
            )
        }
    }

    private suspend fun fetchFromApi(): List<GameRelease> {
        val all = LinkedHashMap<String, GameRelease>()
        var lastError: Throwable? = null

        // Page 1 is enough for most users; page 2 loads older releases too.
        for (page in 1..2) {
            val apiUrl = "https://api.github.com/repos/Anuken/Mindustry/releases?per_page=100&page=$page"
            try {
                val text = Http.fetchText(
                    mirror.candidates(apiUrl),
                    headers = mapOf("Accept" to "application/vnd.github+json"),
                    timeoutMs = 18_000
                )
                val arr = JSONArray(text)
                if (arr.length() == 0) break
                for (i in 0 until arr.length()) {
                    val rel = parseApiRelease(arr.getJSONObject(i))
                    if (rel.tagName.isNotBlank()) all[rel.tagName] = rel
                }
            } catch (t: Throwable) {
                lastError = t
                break
            }
        }

        if (all.isEmpty() && lastError != null) throw lastError
        // Sort releases with numeric build number descending, non-numeric bleeding-edge first only if published latest
        return all.values.sortedWith(compareByDescending<GameRelease> { it.publishedAt }.thenByDescending { it.tagName })
    }

    private fun parseApiRelease(o: JSONObject): GameRelease {
        val assetsArr = o.optJSONArray("assets")
        val assets = ArrayList<ReleaseAsset>()
        if (assetsArr != null) {
            for (i in 0 until assetsArr.length()) {
                val a = assetsArr.getJSONObject(i)
                val name = a.optString("name", "")
                val url = a.optString("browser_download_url", "")
                if (name.isNotEmpty() && url.isNotEmpty()) {
                    assets.add(ReleaseAsset(name, url, a.optLong("size", 0L), a.optString("content_type", "")))
                }
            }
        }
        return GameRelease(
            tagName = o.optString("tag_name", ""),
            name = o.optString("name", ""),
            body = o.optString("body", ""),
            publishedAt = o.optString("published_at", ""),
            prerelease = o.optBoolean("prerelease", false),
            htmlUrl = o.optString("html_url", "https://github.com/Anuken/Mindustry/releases"),
            assets = assets
        )
    }

    private suspend fun fetchFromAtom(): List<GameRelease> {
        val atomUrl = "https://github.com/Anuken/Mindustry/releases.atom"
        val xml = Http.fetchText(mirror.candidates(atomUrl), timeoutMs = 15_000)
        val result = ArrayList<GameRelease>()
        val entryRegex = Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
        val tagRegex = Regex("""releases/tag/([^"<]+)""")
        val titleRegex = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
        val updatedRegex = Regex("<updated>(.*?)</updated>")
        for (m in entryRegex.findAll(xml)) {
            val block = m.groupValues[1]
            val tag = tagRegex.find(block)?.groupValues?.get(1) ?: continue
            val title = titleRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty().take(200)
            val updated = updatedRegex.find(block)?.groupValues?.get(1)?.trim().orEmpty()
            val jarUrl = "https://github.com/Anuken/Mindustry/releases/download/$tag/Mindustry.jar"
            result.add(
                GameRelease(
                    tagName = tag,
                    name = title.ifBlank { tag },
                    body = "",
                    publishedAt = updated,
                    prerelease = !tag.matches(Regex("""v\d+(\.\d+)?""")),
                    htmlUrl = "https://github.com/Anuken/Mindustry/releases/tag/$tag",
                    assets = listOf(ReleaseAsset("Mindustry.jar", jarUrl, 0L)),
                    fromFallback = true
                )
            )
        }
        return result.distinctBy { it.tagName }
    }

    private fun knownFallbackReleases(): List<GameRelease> {
        val tags = listOf(
            "v160.9", "v160.8", "v160.7", "v160.6", "v160.5", "v160.4", "v160.3", "v160.2", "v160.1",
            "v159.1", "v159", "v158.1", "v158", "v157", "v156", "v155.4", "v155.3", "v154", "v153",
            "v152", "v151", "v150", "v149", "v148", "v147", "v146", "v145", "v144.1", "v143.1", "v142",
            "v141", "v140.4", "v140.1", "v140", "v136", "v135.2", "v135", "v134", "v133", "v132",
            "v131", "v130", "v127.5", "v126.3", "v126"
        )
        return tags.map { tag ->
            val jarUrl = "https://github.com/Anuken/Mindustry/releases/download/$tag/Mindustry.jar"
            GameRelease(
                tagName = tag,
                name = tag,
                body = "",
                publishedAt = "",
                prerelease = false,
                htmlUrl = "https://github.com/Anuken/Mindustry/releases/tag/$tag",
                assets = listOf(ReleaseAsset("Mindustry.jar", jarUrl, 0L)),
                fromFallback = true
            )
        }
    }

    private fun readDiskCache(): Pair<Long, List<GameRelease>>? {
        if (!cacheFile.isFile) return null
        return runCatching {
            val root = JSONObject(cacheFile.readText())
            val time = root.optLong("fetchedAt", 0L)
            val arr = root.optJSONArray("items") ?: JSONArray()
            val list = ArrayList<GameRelease>()
            for (i in 0 until arr.length()) list.add(GameRelease.fromJson(arr.getJSONObject(i)))
            Pair(time, list)
        }.getOrNull()
    }

    private fun writeDiskCache(list: List<GameRelease>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            val root = JSONObject().put("fetchedAt", System.currentTimeMillis()).put("items", arr)
            cacheFile.writeText(root.toString())
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 30L * 60L * 1000L

        @Volatile private var instance: VersionRepository? = null
        fun get(context: Context): VersionRepository =
            instance ?: synchronized(this) {
                instance ?: VersionRepository(context.applicationContext).also { instance = it }
            }
    }
}
