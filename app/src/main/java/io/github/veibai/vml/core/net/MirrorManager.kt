package io.github.veibai.vml.core.net

import io.github.veibai.vml.core.prefs.SettingsStore
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class NetworkProfile { UNKNOWN, DIRECT_FAST, CN_MIRROR_RECOMMENDED, OFFLINE }

data class NetworkProbeResult(
    val profile: NetworkProfile = NetworkProfile.UNKNOWN,
    val githubRttMs: Long = -1L,
    val proxyRttMs: Long = -1L,
    val domesticRttMs: Long = -1L,
    val probeTimeMs: Long = 0L
)

/**
 * GitHub download acceleration & automatic China-network detection.
 *
 * Mirror URLs follow the user-specified convention: simply append the full target URL
 * after the mirror prefix, e.g.:
 *   https://v4.gh-proxy.org/https://github.com/Anuken/Mindustry/releases/.../Mindustry.jar
 */
class MirrorManager(private val settingsStore: SettingsStore) {

    private val _probe = MutableStateFlow(NetworkProbeResult())
    val probe: StateFlow<NetworkProbeResult> = _probe.asStateFlow()

    suspend fun probeNetwork(): NetworkProbeResult = coroutineScope {
        val githubDef = async { Http.probeRtt("https://github.com", 4000) }
        val proxyDef = async { Http.probeRtt(DEFAULT_PROXY + "https://github.com", 4500) }
        val domesticDef = async { Http.probeRtt("https://www.baidu.com", 2500) }

        val ghRtt = githubDef.await()
        val proxyRtt = proxyDef.await()
        val cnRtt = domesticDef.await()

        val profile = when {
            ghRtt in 1..1200 -> NetworkProfile.DIRECT_FAST
            ghRtt == -1L || ghRtt > 1500L -> {
                if (proxyRtt > 0 || cnRtt in 1..1200) NetworkProfile.CN_MIRROR_RECOMMENDED
                else NetworkProfile.OFFLINE
            }
            else -> NetworkProfile.CN_MIRROR_RECOMMENDED
        }

        val result = NetworkProbeResult(
            profile = profile,
            githubRttMs = ghRtt,
            proxyRttMs = proxyRtt,
            domesticRttMs = cnRtt,
            probeTimeMs = System.currentTimeMillis()
        )
        _probe.value = result
        result
    }

    /**
     * Produces an ordered candidate URL list for [url], applying mirror mode and network profile.
     */
    fun candidates(url: String): List<String> {
        val s = settingsStore.current
        val mode = s.mirrorMode
        val customPrefix = s.customMirrorPrefix.ifBlank { DEFAULT_PROXY }

        return when (mode) {
            "direct" -> listOf(url)
            "ghproxy" -> githubCandidates(url, listOf(DEFAULT_PROXY), fallbackDirectFirst = false)
            "custom" -> githubCandidates(url, listOf(customPrefix, DEFAULT_PROXY), fallbackDirectFirst = false)
            else -> { // auto
                val preferMirror = _probe.value.profile == NetworkProfile.CN_MIRROR_RECOMMENDED
                githubCandidates(url, listOf(DEFAULT_PROXY), fallbackDirectFirst = !preferMirror)
            }
        }
    }

    private fun githubCandidates(url: String, prefixes: List<String>, fallbackDirectFirst: Boolean): List<String> {
        if (!isGithubUrl(url)) return listOf(url)
        val proxied = prefixes.map { normalizePrefix(it) + url }
        val rawAlt = jsDelivrAlternative(url)?.let { listOf(it) }.orEmpty()
        val zipballAlt = zipballArchiveAlternative(url)?.let { listOf(it) }.orEmpty()

        val list = LinkedHashSet<String>()
        if (fallbackDirectFirst) {
            list.add(url)
            list.addAll(proxied)
            list.addAll(zipballAlt)
            list.addAll(rawAlt)
        } else {
            list.addAll(proxied)
            list.addAll(zipballAlt)
            list.add(url)
            list.addAll(rawAlt)
        }
        return list.toList()
    }

    private fun isGithubUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("https://github.com/") ||
            lower.startsWith("http://github.com/") ||
            lower.startsWith("https://raw.githubusercontent.com/") ||
            lower.startsWith("https://objects.githubusercontent.com/") ||
            lower.startsWith("https://codeload.github.com/") ||
            lower.startsWith("https://api.github.com/")
    }

    private fun normalizePrefix(prefix: String): String =
        if (prefix.endsWith('/')) prefix else "$prefix/"

    /** Mirrors raw.githubusercontent.com URLs through jsDelivr CDN (same fallback used by Mindustry). */
    fun jsDelivrAlternative(url: String): String? {
        val prefix = "https://raw.githubusercontent.com/"
        if (!url.startsWith(prefix)) return null
        val rest = url.removePrefix(prefix)
        val parts = rest.split('/', limit = 3)
        if (parts.size < 3) return null
        val owner = parts[0]
        val repo = parts[1]
        val branchAndPath = parts[2]
        return "https://cdn.jsdelivr.net/gh/$owner/$repo@$branchAndPath"
    }

    /** GitHub zipball API URLs also work via regular github.com archive links. */
    private fun zipballArchiveAlternative(url: String): String? {
        val regex = Regex("""https?://api\.github\.com/repos/([^/]+)/([^/]+)/zipball/(.+)""")
        val m = regex.find(url) ?: return null
        val owner = m.groupValues[1]
        val repo = m.groupValues[2]
        val ref = m.groupValues[3]
        return "https://github.com/$owner/$repo/archive/$ref.zip"
    }

    companion object {
        const val DEFAULT_PROXY = "https://v4.gh-proxy.org/"

        @Volatile private var instance: MirrorManager? = null
        fun get(context: android.content.Context): MirrorManager =
            instance ?: synchronized(this) {
                instance ?: MirrorManager(SettingsStore.get(context)).also { instance = it }
            }
    }
}
