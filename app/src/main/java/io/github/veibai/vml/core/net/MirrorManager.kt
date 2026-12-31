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
        return buildCandidateUrls(url, s.mirrorMode, s.customMirrorPrefix)
    }

    companion object {
        const val DEFAULT_PROXY = "https://v4.gh-proxy.org/"

        /**
         * Pure mirror priority builder (unit-testable without Android Context).
         *
         * Rules:
         * - File downloads (Releases / archive / raw): mirror prefix `https://v4.gh-proxy.org/` + original URL
         *   is FIRST by default, with direct GitHub included as concurrent secondary source & fallback.
         * - API JSON endpoints (`api.github.com`): direct first (mirrors may not proxy REST API), mirror as rate-limit fallback.
         * - `direct` mode respects user choice of direct-only.
         */
        fun buildCandidateUrls(url: String, mode: String, customPrefix: String = DEFAULT_PROXY): List<String> {
            val lower = url.lowercase()
            val isGh = lower.startsWith("https://github.com/") ||
                lower.startsWith("http://github.com/") ||
                lower.startsWith("https://raw.githubusercontent.com/") ||
                lower.startsWith("https://objects.githubusercontent.com/") ||
                lower.startsWith("https://codeload.github.com/") ||
                lower.startsWith("https://api.github.com/")
            if (!isGh) return listOf(url)
            if (mode == "direct") return listOf(url)

            val isApi = lower.startsWith("https://api.github.com/")
            fun norm(p: String) = if (p.endsWith('/')) p else "$p/"
            val proxyP = norm(DEFAULT_PROXY)
            val customP = norm(customPrefix.ifBlank { DEFAULT_PROXY })

            val rawAlt = jsDelivrForRaw(url)?.let { listOf(it) } ?: emptyList()
            val archiveAlt = zipballToArchive(url)?.let { listOf(it) } ?: emptyList()

            val out = LinkedHashSet<String>()
            when (mode) {
                "ghproxy" -> {
                    if (isApi) {
                        out.add(url); out.add(proxyP + url)
                    } else {
                        out.add(proxyP + url); out.add(url)
                    }
                    out.addAll(archiveAlt)
                    out.addAll(rawAlt)
                }
                "custom" -> {
                    if (isApi) {
                        out.add(url); out.add(customP + url); out.add(proxyP + url)
                    } else {
                        out.add(customP + url); out.add(proxyP + url); out.add(url)
                    }
                    out.addAll(archiveAlt)
                    out.addAll(rawAlt)
                }
                else -> { // "auto" -> mirror-accelerated by default for files (fast in mainland China)
                    if (isApi) {
                        out.add(url); out.add(proxyP + url)
                    } else {
                        out.add(proxyP + url); out.add(url)
                    }
                    // jsDelivr CDN first alternative for raw files, direct GitHub already present
                    out.addAll(rawAlt)
                    out.addAll(archiveAlt)
                }
            }
            return out.toList()
        }

        fun jsDelivrForRaw(url: String): String? {
            val prefix = "https://raw.githubusercontent.com/"
            if (!url.startsWith(prefix)) return null
            val rest = url.removePrefix(prefix)
            val parts = rest.split('/', limit = 3)
            if (parts.size < 3) return null
            return "https://cdn.jsdelivr.net/gh/${parts[0]}/${parts[1]}@${parts[2]}"
        }

        fun zipballToArchive(url: String): String? {
            val m = Regex("""https?://api\.github\.com/repos/([^/]+)/([^/]+)/zipball/(.+)""").find(url) ?: return null
            return "https://github.com/${m.groupValues[1]}/${m.groupValues[2]}/archive/${m.groupValues[3]}.zip"
        }

        @Volatile private var instance: MirrorManager? = null
        fun get(context: android.content.Context): MirrorManager =
            instance ?: synchronized(this) {
                instance ?: MirrorManager(SettingsStore.get(context)).also { instance = it }
            }
    }
}
