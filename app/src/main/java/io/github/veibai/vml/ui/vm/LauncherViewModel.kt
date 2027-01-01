package io.github.veibai.vml.ui.vm

import android.app.Application
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.core.content.getSystemService
import androidx.core.graphics.drawable.toDrawable
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.veibai.vml.MainActivity
import io.github.veibai.vml.R
import io.github.veibai.vml.core.net.ImageLoader
import io.github.veibai.vml.core.net.MirrorManager
import io.github.veibai.vml.core.net.NetworkProbeResult
import io.github.veibai.vml.core.prefs.AppSettings
import io.github.veibai.vml.core.prefs.SettingsStore
import io.github.veibai.vml.core.util.LauncherLogBuffer
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.data.InstanceFileService
import io.github.veibai.vml.data.repo.InstanceRepository
import io.github.veibai.vml.data.repo.ModIndexState
import io.github.veibai.vml.data.repo.ModRepository
import io.github.veibai.vml.data.repo.ResolvedModDownload
import io.github.veibai.vml.data.repo.VersionListState
import io.github.veibai.vml.data.repo.VersionRepository
import io.github.veibai.vml.data.model.GameInstance
import io.github.veibai.vml.data.model.GameRelease
import io.github.veibai.vml.data.model.ModCategory
import io.github.veibai.vml.data.model.ModListing
import io.github.veibai.vml.data.model.ModQuery
import io.github.veibai.vml.download.DownloadKind
import io.github.veibai.vml.download.DownloadManager
import io.github.veibai.vml.download.DownloadTask
import io.github.veibai.vml.runtime.GameActivity
import io.github.veibai.vml.runtime.GameSession
import io.github.veibai.vml.runtime.RuntimeEnvironmentState
import io.github.veibai.vml.runtime.RuntimeManager
import io.github.veibai.vml.ui.notify.NoticeLevel
import io.github.veibai.vml.ui.notify.UiNotifier
import io.github.veibai.vml.update.UpdateCheckState
import io.github.veibai.vml.update.UpdateChecker
import io.github.veibai.vml.update.ApkInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class LauncherViewModel(app: Application) : AndroidViewModel(app) {

    val context: Context get() = getApplication()

    val settingsStore = SettingsStore.get(app)
    val instanceRepo = InstanceRepository.get(app)
    val versionRepo = VersionRepository.get(app)
    val modRepo = ModRepository.get(app)
    val runtimeManager = RuntimeManager.get(app)
    val downloadManager = DownloadManager.get(app)
    val updateChecker = UpdateChecker.get(app)
    val mirrorManager = MirrorManager.get(app)
    val imageLoader = ImageLoader.get(app)
    val fileService = InstanceFileService(app)

    val settings: StateFlow<AppSettings> = settingsStore.state
    val instances: StateFlow<List<GameInstance>> = instanceRepo.instances
    val versionList: StateFlow<VersionListState> = versionRepo.state
    val modIndex: StateFlow<ModIndexState> = modRepo.state
    val runtimeEnv: StateFlow<RuntimeEnvironmentState> = runtimeManager.state
    val updateState: StateFlow<UpdateCheckState> = updateChecker.state
    val downloadTasks: StateFlow<List<DownloadTask>> = downloadManager.tasks
    val mirrorProbe: StateFlow<NetworkProbeResult> = mirrorManager.probe

    // Version browser filters
    val versionQuery = MutableStateFlow("")
    val versionFilter = MutableStateFlow("compatible") // compatible | all | stable | beta | installed
    val versionPage = MutableStateFlow(0)
    val versionPageSize = MutableStateFlow(24)
    val versionGridView = MutableStateFlow(true)

    // Mod browser filters & target
    val modQuery = MutableStateFlow("")
    val modCategory = MutableStateFlow(ModCategory.ALL)
    val modSelectedTag = MutableStateFlow<String?>(null)
    val modCompatibleOnly = MutableStateFlow(false)
    val modPage = MutableStateFlow(0)
    val modPageSize = MutableStateFlow(30)

    val modTargetInstanceId = MutableStateFlow<String?>(settingsStore.current.selectedInstanceId)
    val modDownloadToSaf = MutableStateFlow(false)
    /** Holds resolved download waiting for user to pick a SAF save location. */
    val pendingSafModDownload = MutableStateFlow<ResolvedModDownload?>(null)
    val resolvingModId = MutableStateFlow<String?>(null)

    // Instance management UI refresh trigger (increment to force reload mod/save lists)
    val instanceFilesRevision = MutableStateFlow(0)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runtimeManager.refresh()
        }
        viewModelScope.launch { versionRepo.load(forceRefresh = false) }
        viewModelScope.launch { modRepo.load(forceRefresh = false) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { mirrorManager.probeNetwork() }
        }
        viewModelScope.launch {
            if (settingsStore.current.autoCheckUpdate) {
                updateChecker.check(manual = false)
            }
        }
        // Keep default mod target synced with selected instance if unset
        if (modTargetInstanceId.value == null) modTargetInstanceId.value = settingsStore.current.selectedInstanceId
    }

    fun refreshVersions() {
        viewModelScope.launch { versionRepo.load(forceRefresh = true) }
    }

    fun refreshMods() {
        viewModelScope.launch { modRepo.load(forceRefresh = true) }
    }

    fun setMirrorMode(mode: String, customPrefix: String? = null) {
        settingsStore.update {
            it.copy(
                mirrorMode = mode,
                customMirrorPrefix = if (customPrefix != null) customPrefix else it.customMirrorPrefix
            )
        }
    }

    fun runMirrorProbe() {
        viewModelScope.launch(Dispatchers.IO) {
            mirrorManager.probeNetwork()
        }
    }

    fun installVersion(release: GameRelease, customName: String? = null) {
        if (!io.github.veibai.vml.core.util.GameCompatibility.isReleaseTagSupported(release.tagName)) {
            UiNotifier.warning(
                title = release.tagName + " · " + context.getString(R.string.versions_unsupported_short),
                message = context.getString(R.string.versions_incompat_block_msg),
                durationMs = 7000L
            )
            return
        }
        val asset = release.jarAsset
        if (asset == null || asset.downloadUrl.isBlank()) {
            UiNotifier.warning(
                title = release.tagName,
                message = context.getString(R.string.versions_asset_missing),
                durationMs = 2000
            )
            return
        }
        LauncherLogBuffer.i("Download", "Enqueue JAR ${release.tagName} (${asset.downloadUrl})")
        downloadManager.enqueue(
            urls = mirrorManager.candidates(asset.downloadUrl),
            fileName = "${VersionUtil.sanitizeId(release.tagName)}-Mindustry.jar",
            title = "Mindustry ${release.tagName}",
            subtitle = asset.name,
            kind = DownloadKind.GAME_JAR,
            onPostProcess = { jarFile ->
                val inst = instanceRepo.createFromJar(
                    sourceJar = jarFile,
                    tagName = release.tagName,
                    displayName = customName?.takeIf { it.isNotBlank() } ?: release.tagName,
                    javaVersion = settingsStore.current.defaultJavaVersion
                )
                modTargetInstanceId.value = inst.id
                LauncherLogBuffer.i("Download", "Installed instance ${inst.displayName} (${inst.id})")
            },
            onMainComplete = {
                UiNotifier.success(
                    title = context.getString(R.string.notif_download_done, release.tagName),
                    message = release.displayInstanceLabel(),
                    durationMs = 2000
                )
            }
        )
    }

    private fun GameRelease.displayInstanceLabel(): String = tagName

    fun importLocalJarFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val rawName = InstanceFileService.queryDisplayName(context, uri) ?: "Mindustry.jar"
                val safeName = InstanceFileService.sanitizeFileName(rawName)
                val staging = File(context.cacheDir, "import_${System.nanoTime()}_$safeName")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    staging.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IllegalStateException("Cannot open selected file")
                if (staging.length() < 10_000L) {
                    UiNotifier.error(context.getString(R.string.operation_failed, "Invalid JAR"))
                    staging.delete()
                    return@launch
                }
                val tagMatch = Regex("""v?\d+(?:\.\d+)?""").find(safeName)?.value ?: "custom"
                val inst = instanceRepo.createFromJar(
                    sourceJar = staging,
                    tagName = tagMatch,
                    displayName = safeName.substringBeforeLast('.'),
                    javaVersion = settingsStore.current.defaultJavaVersion
                )
                staging.delete()
                modTargetInstanceId.value = inst.id
                UiNotifier.success(context.getString(R.string.file_imported, "1"), inst.displayName)
            } catch (t: Throwable) {
                UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
            }
        }
    }

    fun startModDownload(mod: ModListing) {
        if (modDownloadToSaf.value) {
            viewModelScope.launch {
                resolvingModId.value = mod.internalName
                try {
                    val resolved = modRepo.resolveDownload(mod)
                    pendingSafModDownload.value = resolved
                } catch (t: Throwable) {
                    UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
                } finally {
                    resolvingModId.value = null
                }
            }
        } else {
            val targetId = modTargetInstanceId.value ?: instanceRepo.selectedInstance()?.id
            val inst = instanceRepo.getInstance(targetId)
            if (inst == null) {
                UiNotifier.warning(
                    title = context.getString(R.string.mods_target_label),
                    message = context.getString(R.string.mods_target_hint)
                )
                return
            }
            viewModelScope.launch {
                resolvingModId.value = mod.internalName
                try {
                    val resolved = modRepo.resolveDownload(mod)
                    LauncherLogBuffer.i("Mods", "Downloading mod ${mod.repo} -> ${resolved.urls.firstOrNull()}")
                    downloadManager.enqueue(
                        urls = resolved.urls,
                        fileName = resolved.suggestedFileName,
                        title = mod.displayName,
                        subtitle = mod.repo,
                        kind = DownloadKind.MOD,
                        onPostProcess = { downloadedFile ->
                            installModFileIntoInstance(downloadedFile, inst, resolved.suggestedFileName, mod.repo)
                        }
                    )
                } catch (t: Throwable) {
                    UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
                } finally {
                    resolvingModId.value = null
                }
            }
        }
    }

    private suspend fun installModFileIntoInstance(
        file: File,
        inst: GameInstance,
        suggestedName: String,
        repoUrl: String
    ) = withContext(Dispatchers.IO) {
        val (dataDir, _) = instanceRepo.prepareWritableDataDir(inst)
        val modsDir = File(dataDir, "mods").apply { mkdirs() }
        val safeName = InstanceFileService.sanitizeFileName(suggestedName)
        val dest = File(modsDir, safeName)
        val tmp = File(modsDir, ".installing_${System.nanoTime()}.tmp")
        file.inputStream().use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
        if (dest.exists()) dest.delete()
        tmp.renameTo(dest)

        // Keep mod-<name>-repo entry in settings.bin consistent with Mindustry's own bookkeeping
        val meta = io.github.veibai.vml.core.util.ModMetaParser.parseArchive(dest)
        if (meta != null) {
            runCatching {
                val sf = File(dataDir, io.github.veibai.vml.core.util.SettingsBin.FILE_NAME)
                val s = runCatching { io.github.veibai.vml.core.util.SettingsBin.read(sf) }
                    .getOrElse { io.github.veibai.vml.core.util.SettingsBin.empty() }
                s.put("mod-${meta.baseName}-repo", repoUrl)
                s.write(sf)
            }
        }
        instanceFilesRevision.value = instanceFilesRevision.value + 1
    }

    /** Called after user selects a SAF document location via CreateDocument. */
    fun completeSafModDownload(targetUri: Uri?) {
        val pending = pendingSafModDownload.value ?: return
        pendingSafModDownload.value = null
        if (targetUri == null) return

        downloadManager.enqueue(
            urls = pending.urls,
            fileName = pending.suggestedFileName,
            title = pending.suggestedFileName,
            subtitle = context.getString(R.string.mods_target_custom_saf),
            kind = DownloadKind.MOD,
            onPostProcess = { downloaded ->
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                        downloaded.inputStream().use { input -> input.copyTo(out) }
                        out.flush()
                    } ?: throw IllegalStateException("Cannot write to selected file URI")
                }
            },
            onMainComplete = {
                UiNotifier.success(context.getString(R.string.file_exported))
            }
        )
    }

    fun consumeSafModCancel() {
        pendingSafModDownload.value = null
    }

    /**
     * Starts a game instance inside the isolated :game process.
     * Returns true if the launch intent was dispatched.
     */
    fun launchInstance(instance: GameInstance, onNeedEnv: (() -> Unit)? = null): Boolean {
        val env = runtimeManager.state.value
        val preferredRuntime = env.runtimes[instance.javaVersion]?.takeIf { it.installed }
            ?: env.runtimes[settingsStore.current.defaultJavaVersion]?.takeIf { it.installed }
            ?: env.runtimes.values.firstOrNull { it.installed }

        if (preferredRuntime == null || !preferredRuntime.installed) {
            UiNotifier.warning(context.getString(R.string.launch_env_not_ready))
            onNeedEnv?.invoke()
            return false
        }

        val jar = instance.jarFile(context)
        if (!jar.isFile) {
            UiNotifier.error(
                title = instance.displayName,
                message = "Mindustry.jar missing in ${jar.parentFile?.absolutePath}"
            )
            return false
        }

        // Pre-launch engine/bridge compatibility guard (prevents cryptic NoClassDefFoundError on old jars like v58)
        val compat = io.github.veibai.vml.core.util.GameCompatibility.checkInstanceForLaunch(jar, instance.tagName)
        if (!compat.supported) {
            LauncherLogBuffer.i("Launch", "Blocked incompatible game JAR for ${instance.tagName}: ${compat.reason}")
            UiNotifier.error(
                title = context.getString(R.string.version_incompat_dialog_title) + " · " + instance.displayName,
                message = compat.reason,
                durationMs = 14_000L
            )
            return false
        }

        val (dataDir, _) = instanceRepo.prepareWritableDataDir(instance)
        instanceRepo.selectInstance(instance.id)

        val bridge = runtimeManager.state.value.bridge
        val ram = if (instance.ramMb in 256..8192) instance.ramMb else settingsStore.current.defaultRamMb

        LauncherLogBuffer.i("Launch", "Launching ${instance.displayName} (${instance.tagName}), jre=${preferredRuntime.javaVersion}, dataDir=${dataDir.absolutePath}, ram=${ram}MB")

        val intent = Intent(context, GameActivity::class.java).apply {
            putExtra(GameSession.EXTRA_INSTANCE_ID, instance.id)
            putExtra(GameSession.EXTRA_INSTANCE_NAME, instance.displayName)
            putExtra(GameSession.EXTRA_JAR_PATH, jar.absolutePath)
            putExtra(GameSession.EXTRA_BRIDGE_JAR, bridge?.bridgeJarPath ?: File(context.filesDir, "bridge/veimind-bridge.jar").absolutePath)
            putExtra(GameSession.EXTRA_DATA_DIR, dataDir.absolutePath)
            putExtra(GameSession.EXTRA_TMP_DIR, File(dataDir, "tmp").absolutePath)
            putExtra(GameSession.EXTRA_JRE_HOME, preferredRuntime.jreHomePath)
            putExtra(GameSession.EXTRA_LIBJVM_PATH, preferredRuntime.libJvmPath)
            putExtra(GameSession.EXTRA_NATIVE_DIR, bridge?.resolvedNativeDirForJvm ?: context.applicationInfo.nativeLibraryDir)
            putExtra(GameSession.EXTRA_MIN_HEAP_MB, (ram / 3).coerceIn(192, 768))
            putExtra(GameSession.EXTRA_MAX_HEAP_MB, ram)
            putExtra(GameSession.EXTRA_JVM_ARGS, instance.jvmArgs)
            putExtra(GameSession.EXTRA_GAME_ARGS, instance.gameArgs)
            putExtra(GameSession.EXTRA_DISABLE_AUDIO, instance.disableAudio || settingsStore.current.disableAudio)
            putExtra(GameSession.EXTRA_USE_MOBILE_UI, instance.useMobileUi)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""), t.toString())
            false
        }
    }

    fun installDefaultRuntime() {
        runtimeManager.installRuntime(settingsStore.current.defaultJavaVersion)
    }

    // ---------------- Settings actions ----------------

    fun importCustomFont(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val target = File(context.filesDir, "custom_font_${System.currentTimeMillis()}.ttf")
                val tmp = File(context.cacheDir, "font_import_${System.nanoTime()}.tmp")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IllegalStateException("Cannot read font file")
                if (tmp.length() < 10_000) {
                    tmp.delete()
                    throw IllegalStateException("Selected file is too small to be a valid font")
                }
                tmp.renameTo(target)

                // Remove previous custom font to free space
                val old = settingsStore.current.customFontPath
                settingsStore.update { it.copy(customFontPath = target.absolutePath) }
                old?.let { oldPath -> runCatching { File(oldPath).delete() } }
                UiNotifier.success(context.getString(R.string.set_font_import))
            } catch (t: Throwable) {
                UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
            }
        }
    }

    fun resetDefaultFont() {
        val old = settingsStore.current.customFontPath
        settingsStore.update { it.copy(customFontPath = null) }
        old?.let { runCatching { File(it).delete() } }
    }

    fun importCustomLogo(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val tmp = File(context.cacheDir, "logo_src_${System.nanoTime()}")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IllegalStateException("Cannot read image")

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tmp.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = BitmapFactory.decodeFile(tmp.absolutePath, opts)
                    ?: throw IllegalStateException("Invalid image selected")
                tmp.delete()

                val scaled = if (decoded.width > 512 || decoded.height > 512) {
                    val ratio = minOf(512f / decoded.width, 512f / decoded.height)
                    Bitmap.createScaledBitmap(decoded, (decoded.width * ratio).toInt(), (decoded.height * ratio).toInt(), true)
                } else decoded

                val outFile = File(context.filesDir, "custom_logo.png")
                outFile.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
                if (scaled !== decoded) decoded.recycle()

                settingsStore.update { it.copy(customLogoPath = outFile.absolutePath) }
                UiNotifier.success(context.getString(R.string.set_icon_applied))
            } catch (t: Throwable) {
                UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
            }
        }
    }

    fun resetCustomLogo() {
        settingsStore.update { it.copy(customLogoPath = null) }
    }

    fun selectPresetIcon(index: Int) {
        val idx = index.coerceIn(0, 4)
        val aliasSuffixes = listOf(
            ".launcher.LauncherWhite",
            ".launcher.LauncherBlue",
            ".launcher.LauncherGreen",
            ".launcher.LauncherPurple",
            ".launcher.LauncherAmber"
        )
        val pm = context.packageManager
        for (i in aliasSuffixes.indices) {
            val cn = ComponentName(context.packageName, context.packageName + aliasSuffixes[i])
            val state = if (i == idx) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching { pm.setComponentEnabledSetting(cn, state, PackageManager.DONT_KILL_APP) }
        }
        settingsStore.update { it.copy(iconAliasIndex = idx) }
        UiNotifier.success(context.getString(R.string.set_icon_applied), durationMs = 1800)
    }

    fun pinCustomIconShortcut() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            UiNotifier.info(context.getString(R.string.set_pin_shortcut), "Android 8.0+ required")
            return
        }
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return
        if (!sm.isRequestPinShortcutSupported) {
            UiNotifier.warning(context.getString(R.string.set_pin_shortcut), "Launcher does not support pinned shortcuts")
            return
        }

        val logoPath = settingsStore.current.customLogoPath
        val icon = if (logoPath != null && File(logoPath).isFile) {
            val bmp = BitmapFactory.decodeFile(logoPath)
            android.graphics.drawable.Icon.createWithBitmap(bmp)
        } else {
            val drawable = ResourcesCompat.getDrawable(context.resources, R.mipmap.ic_launcher, context.theme)
            val bmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            drawable?.setBounds(0, 0, 192, 192)
            drawable?.draw(canvas)
            android.graphics.drawable.Icon.createWithBitmap(bmp)
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
        }
        val shortcut = ShortcutInfo.Builder(context, "veimind_custom_icon")
            .setShortLabel(context.getString(R.string.app_name))
            .setLongLabel(context.getString(R.string.app_name))
            .setIcon(icon)
            .setIntent(launchIntent)
            .build()
        runCatching {
            sm.requestPinShortcut(shortcut, null)
        }.onSuccess {
            UiNotifier.success(context.getString(R.string.set_pin_shortcut), durationMs = 2000)
        }.onFailure {
            UiNotifier.error(context.getString(R.string.operation_failed, it.message ?: ""))
        }
    }

    fun startUpdateDownload(info: io.github.veibai.vml.update.UpdateInfo) {
        val url = info.apkDownloadUrl
        if (url.isNullOrBlank()) {
            // Open release page in browser if release has no direct APK asset attached
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.htmlUrl))) }
            return
        }
        val dest = File(context.filesDir, "updates/${info.tagName}-${info.apkAssetName ?: "update.apk"}")
        updateChecker.dismissDialog(false)
        downloadManager.enqueue(
            urls = mirrorManager.candidates(url),
            fileName = info.apkAssetName ?: "veimind-update.apk",
            title = "VeiMind ${info.tagName}",
            subtitle = context.getString(R.string.set_update_now),
            kind = DownloadKind.UPDATE_APK,
            destinationFile = dest,
            onMainComplete = { file ->
                // Trigger system installer on main thread once downloaded
                ApkInstaller.installApk(context, file)
            }
        )
    }

    fun importCustomBackground(uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val dir = File(context.filesDir, "backgrounds").apply { mkdirs() }
                    val tmp = File(dir, "custom_bg_import_tmp")
                    context.contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { out -> ins.copyTo(out) } }
                        ?: throw IllegalStateException("Cannot open selected image")
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(tmp.absolutePath, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 1920 || bounds.outHeight / sample > 1920) sample *= 2
                    val decoded = BitmapFactory.decodeFile(tmp.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                        ?: throw IllegalStateException("Invalid image selected")
                    tmp.delete()
                    val maxSide = maxOf(decoded.width, decoded.height)
                    val scaled = if (maxSide > 1920) {
                        val ratio = 1920f / maxSide
                        Bitmap.createScaledBitmap(decoded, (decoded.width * ratio).toInt(), (decoded.height * ratio).toInt(), true)
                    } else decoded
                    val out = File(dir, "custom_bg.jpg")
                    out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    if (scaled !== decoded) decoded.recycle()
                    decoded.recycle()
                    out.absolutePath
                }
                settingsStore.update { it.copy(customBackgroundPath = result, customBackgroundEnabled = true) }
                UiNotifier.success(context.getString(R.string.set_custom_bg_applied), durationMs = 1800L)
            } catch (t: Throwable) {
                UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
            }
        }
    }

    fun clearCustomBackground() {
        settingsStore.update { it.copy(customBackgroundEnabled = false, customBackgroundPath = "") }
        runCatching { File(File(context.filesDir, "backgrounds"), "custom_bg.jpg").delete() }
    }

}
