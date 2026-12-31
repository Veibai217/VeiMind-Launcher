package io.github.veibai.vml.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.veibai.vml.BuildConfig
import io.github.veibai.vml.R
import io.github.veibai.vml.core.net.Http
import io.github.veibai.vml.core.net.MirrorManager
import io.github.veibai.vml.core.prefs.SettingsStore
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.ui.notify.NoticeLevel
import io.github.veibai.vml.ui.notify.UiNotifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class UpdateInfo(
    val tagName: String,
    val title: String,
    val body: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkAssetName: String?,
    val apkSize: Long,
    val isNewer: Boolean
)

data class UpdateCheckState(
    val checking: Boolean = false,
    val lastResult: UpdateInfo? = null,
    val dialogOpen: Boolean = false,
    val lastError: String? = null
)

/**
 * GitHub Releases based auto-updater for VeiMind Launcher itself.
 */
class UpdateChecker(private val context: Context) {

    private val appContext = context.applicationContext
    private val mirror = MirrorManager.get(appContext)
    private val settings = SettingsStore.get(appContext)

    private val _state = MutableStateFlow(UpdateCheckState())
    val state: StateFlow<UpdateCheckState> = _state.asStateFlow()

    suspend fun check(manual: Boolean = true) = withContext(Dispatchers.IO) {
        if (_state.value.checking) return@withContext
        _state.value = _state.value.copy(checking = true, lastError = null)
        try {
            val repo = settings.current.updateRepo.trim().removePrefix("https://github.com/").trim('/')
            if (!repo.contains('/')) throw IllegalArgumentException("Invalid update repo: $repo")
            val apiUrl = "https://api.github.com/repos/$repo/releases?per_page=10"
            val text = Http.fetchText(
                mirror.candidates(apiUrl),
                headers = mapOf("Accept" to "application/vnd.github+json")
            )
            val arr = JSONArray(text)
            val isBetaChannel = BuildConfig.VERSION_NAME.startsWith("Beta-")
            val ignored = settings.current.ignoredUpdateVersion

            var chosen: UpdateInfo? = null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optBoolean("draft", false)) continue
                val prerelease = o.optBoolean("prerelease", false)
                if (prerelease && !isBetaChannel) continue

                val tag = o.optString("tag_name", "")
                val body = o.optString("body", "")
                val htmlUrl = o.optString("html_url", "https://github.com/$repo/releases")
                val assets = o.optJSONArray("assets")
                var apkUrl: String? = null
                var apkName: String? = null
                var apkSize = 0L

                if (assets != null) {
                    val candidates = ArrayList<JSONObject>()
                    for (j in 0 until assets.length()) {
                        val a = assets.optJSONObject(j) ?: continue
                        val n = a.optString("name", "")
                        if (n.endsWith(".apk", ignoreCase = true)) candidates.add(a)
                    }
                    val nonDebug = candidates.firstOrNull { !it.optString("name").contains("debug", true) }
                        ?: candidates.firstOrNull()
                    if (nonDebug != null) {
                        apkUrl = nonDebug.optString("browser_download_url")
                        apkName = nonDebug.optString("name")
                        apkSize = nonDebug.optLong("size", 0L)
                    }
                }

                chosen = UpdateInfo(
                    tagName = tag,
                    title = o.optString("name", "").ifBlank { tag },
                    body = body,
                    htmlUrl = htmlUrl,
                    apkDownloadUrl = apkUrl,
                    apkAssetName = apkName,
                    apkSize = apkSize,
                    isNewer = VersionUtil.isNewerVersion(tag, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
                )
                break
            }

            if (chosen != null) {
                val shouldShowDialog = chosen.isNewer &&
                    (manual || (chosen.tagName != ignored))
                _state.value = UpdateCheckState(
                    checking = false,
                    lastResult = chosen,
                    dialogOpen = shouldShowDialog,
                    lastError = null
                )
                if (!chosen.isNewer && manual) {
                    UiNotifier.success(appContext.getString(R.string.set_up_to_date))
                }
            } else {
                _state.value = _state.value.copy(checking = false, lastError = "No non-draft release found")
                if (manual) {
                    UiNotifier.info(appContext.getString(R.string.set_up_to_date))
                }
            }
        } catch (t: Throwable) {
            _state.value = _state.value.copy(checking = false, lastError = t.message ?: t.toString())
            if (manual) {
                UiNotifier.error(
                    title = appContext.getString(R.string.set_check_update),
                    message = t.message ?: t.toString()
                )
            }
        }
    }

    fun dismissDialog(ignoreVersion: Boolean = false) {
        if (ignoreVersion) {
            _state.value.lastResult?.let { info ->
                settings.update { it.copy(ignoredUpdateVersion = info.tagName) }
            }
        }
        _state.value = _state.value.copy(dialogOpen = false)
    }

    companion object {
        @Volatile private var instance: UpdateChecker? = null
        fun get(context: Context): UpdateChecker =
            instance ?: synchronized(this) {
                instance ?: UpdateChecker(context.applicationContext).also { instance = it }
            }
    }
}

/**
 * Safe APK installer using FileProvider (API 24+) and unknown-sources permission check.
 */
object ApkInstaller {

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.isFile) {
            UiNotifier.error(context.getString(R.string.set_update_now), "APK file missing: ${apkFile.absolutePath}")
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            UiNotifier.show(
                title = context.getString(R.string.home_perm_install_apk),
                message = context.getString(R.string.home_perm_install_apk) + " - " + context.getString(R.string.home_perm_grant),
                level = NoticeLevel.INFO
            )
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
            return false
        }

        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            UiNotifier.error(
                title = context.getString(R.string.error_no_handler),
                message = t.message ?: t.toString()
            )
            false
        }
    }
}
