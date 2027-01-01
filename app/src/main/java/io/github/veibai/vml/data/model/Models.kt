package io.github.veibai.vml.data.model

import android.content.Context
import io.github.veibai.vml.core.util.VersionUtil
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long,
    val contentType: String = ""
) {
    fun toJson() = JSONObject().apply {
        put("name", name)
        put("download_url", downloadUrl)
        put("size", size)
        put("content_type", contentType)
    }

    companion object {
        fun fromJson(o: JSONObject) = ReleaseAsset(
            name = o.optString("name", ""),
            downloadUrl = o.optString("downloadUrl", o.optString("browser_download_url", o.optString("download_url", ""))),
            size = o.optLong("size", 0L),
            contentType = o.optString("contentType", o.optString("content_type", ""))
        )
    }
}

data class GameRelease(
    val tagName: String,
    val name: String,
    val body: String,
    val publishedAt: String,
    val prerelease: Boolean,
    val htmlUrl: String,
    val assets: List<ReleaseAsset>,
    val fromFallback: Boolean = false
) {
    val buildNumber: Double? get() = VersionUtil.extractBuildNumber(tagName)

    val isStableTag: Boolean
        get() = !prerelease && tagName.matches(Regex("""v?\d+(\.\d+)*"""))

    val jarAsset: ReleaseAsset?
        get() = assets.firstOrNull { it.name.equals("Mindustry.jar", ignoreCase = true) }
            ?: assets.firstOrNull {
                val n = it.name.lowercase()
                n.endsWith(".jar") &&
                    !n.contains("server") && !n.contains("dependencies") &&
                    !n.contains("assets") && !n.contains("source") && !n.contains("javadoc")
            }

    fun toJson() = JSONObject().apply {
        put("tagName", tagName)
        put("name", name)
        put("body", body)
        put("publishedAt", publishedAt)
        put("prerelease", prerelease)
        put("htmlUrl", htmlUrl)
        put("fromFallback", fromFallback)
        val arr = JSONArray()
        assets.forEach { arr.put(it.toJson()) }
        put("assets", arr)
    }

    companion object {
        fun fromJson(o: JSONObject): GameRelease {
            val arr = o.optJSONArray("assets")
            val assets = ArrayList<ReleaseAsset>()
            if (arr != null) for (i in 0 until arr.length()) {
                assets.add(ReleaseAsset.fromJson(arr.getJSONObject(i)))
            }
            return GameRelease(
                tagName = o.optString("tagName", o.optString("tag_name", "")),
                name = o.optString("name", ""),
                body = o.optString("body", ""),
                publishedAt = o.optString("publishedAt", o.optString("published_at", "")),
                prerelease = o.optBoolean("prerelease", false),
                htmlUrl = o.optString("htmlUrl", o.optString("html_url", "")),
                assets = assets,
                fromFallback = o.optBoolean("fromFallback", false)
            )
        }
    }
}

enum class DataDirPolicy { ISOLATED, GLOBAL, CUSTOM }

/**
 * A locally installed Mindustry JAR instance with its own data directory layout.
 * All paths used at launch are real POSIX filesystem paths (never content:// URIs),
 * which prevents the classic "game starts but cannot read mods/saves" permission failure.
 */
data class GameInstance(
    val id: String,
    val displayName: String,
    val tagName: String,
    val jarFileName: String = "Mindustry.jar",
    val dataPolicy: DataDirPolicy = DataDirPolicy.ISOLATED,
    val customDataDir: String = "",
    val ramMb: Int = 0, // 0 = follow global default
    val jvmArgs: String = "",
    val gameArgs: String = "",
    val useMobileUi: Boolean = false,
    val disableAudio: Boolean = false,
    val javaVersion: Int = 21,
    val createdAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = 0L,
    val playTimeSeconds: Long = 0L
) {
    fun rootDir(context: Context): File = File(context.filesDir, "instances/$id")

    fun jarFile(context: Context): File = File(rootDir(context), jarFileName)

    fun resolveDataDir(context: Context): File = when (dataPolicy) {
        DataDirPolicy.ISOLATED -> io.github.veibai.vml.data.repo.PublicDataStorage.instanceDataDir(context, id)
        DataDirPolicy.GLOBAL -> io.github.veibai.vml.data.repo.PublicDataStorage.globalDataDir(context)
        DataDirPolicy.CUSTOM -> if (customDataDir.isNotBlank()) File(customDataDir)
            else io.github.veibai.vml.data.repo.PublicDataStorage.instanceDataDir(context, context.applicationContext.packageName.let { id })
    }

    /** Legacy private data dir used by older launcher builds before public external migration. */
    fun legacyPrivateDataDir(context: Context): File = File(rootDir(context), "data")

    val buildNumber: Double? get() = VersionUtil.extractBuildNumber(tagName)

    fun toJson() = JSONObject().apply {
        put("id", id)
        put("displayName", displayName)
        put("tagName", tagName)
        put("jarFileName", jarFileName)
        put("dataPolicy", dataPolicy.name)
        put("customDataDir", customDataDir)
        put("ramMb", ramMb)
        put("jvmArgs", jvmArgs)
        put("gameArgs", gameArgs)
        put("useMobileUi", useMobileUi)
        put("disableAudio", disableAudio)
        put("javaVersion", javaVersion)
        put("createdAt", createdAt)
        put("lastPlayedAt", lastPlayedAt)
        put("playTimeSeconds", playTimeSeconds)
    }

    companion object {
        fun fromJson(o: JSONObject) = GameInstance(
            id = o.optString("id", "instance"),
            displayName = o.optString("displayName", o.optString("id", "Instance")),
            tagName = o.optString("tagName", "custom"),
            jarFileName = o.optString("jarFileName", "Mindustry.jar"),
            dataPolicy = runCatching { DataDirPolicy.valueOf(o.optString("dataPolicy", "ISOLATED")) }
                .getOrDefault(DataDirPolicy.ISOLATED),
            customDataDir = o.optString("customDataDir", ""),
            ramMb = o.optInt("ramMb", 0),
            jvmArgs = o.optString("jvmArgs", ""),
            gameArgs = o.optString("gameArgs", ""),
            useMobileUi = o.optBoolean("useMobileUi", false),
            disableAudio = o.optBoolean("disableAudio", false),
            javaVersion = o.optInt("javaVersion", 21),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            lastPlayedAt = o.optLong("lastPlayedAt", 0L),
            playTimeSeconds = o.optLong("playTimeSeconds", 0L)
        )
    }
}

data class ModReleaseInfo(val id: String, val version: String)

/**
 * Matches Mindustry `ModListing` from Anuken/MindustryMods `mods.json` (verified against source).
 */
data class ModListing(
    val repo: String,
    val name: String,
    val internalName: String,
    val author: String,
    val lastUpdated: String,
    val description: String,
    val minGameVersion: String,
    val version: String,
    val iconHash: String,
    val hasScripts: Boolean,
    val hasJava: Boolean,
    val legacyCompatible: Boolean,
    val tags: List<String>,
    val stars: Int,
    val releases: Map<String, ModReleaseInfo>
) {
    val displayName: String get() = name.ifBlank { repo.substringAfterLast('/') }

    val ownerRepoName: String get() = repo.replace('/', '_')

    val iconUrls: List<String>
        get() = listOf(
            "https://raw.githubusercontent.com/Anuken/MindustryMods/master/icons/$ownerRepoName",
            "https://cdn.jsdelivr.net/gh/anuken/mindustrymods/icons/$ownerRepoName"
        )

    val minGameBuild: Double? get() = VersionUtil.extractBuildNumber(minGameVersion)
}

enum class ModCategory { ALL, JAVA, SCRIPT, CONTENT, POPULAR, TAG }

data class ModQuery(
    val text: String = "",
    val category: ModCategory = ModCategory.ALL,
    val selectedTag: String? = null,
    val compatibleOnly: Boolean = false,
    val targetBuild: Double? = null,
    val sortByStars: Boolean = false
)
