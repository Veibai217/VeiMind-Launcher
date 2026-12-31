package io.github.veibai.vml.runtime

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import io.github.veibai.vml.R
import io.github.veibai.vml.core.net.MirrorManager
import io.github.veibai.vml.core.prefs.SettingsStore
import io.github.veibai.vml.core.util.TarExtractor
import io.github.veibai.vml.core.util.ZipUtils
import io.github.veibai.vml.download.DownloadKind
import io.github.veibai.vml.download.DownloadManager
import io.github.veibai.vml.ui.notify.NoticeLevel
import io.github.veibai.vml.ui.notify.UiNotifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import io.github.veibai.vml.download.DownloadStatus
import org.json.JSONObject
import org.tukaani.xz.XZInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipFile

data class RuntimeInfo(
    val javaVersion: Int,
    val installed: Boolean,
    val runtimeDirPath: String,
    val jreHomePath: String,
    val libJvmPath: String,
    val sizeBytes: Long,
    val source: String = ""
)

data class BridgeStatus(
    val bridgeJarPath: String,
    val bridgeJarReady: Boolean,
    val nativeLibDirPath: String,
    val nativeLibsOk: Boolean,
    val missingLibs: List<String>,
    val resolvedNativeDirForJvm: String
)

data class RuntimeEnvironmentState(
    val runtimes: Map<Int, RuntimeInfo> = emptyMap(),
    val bridge: BridgeStatus? = null,
    val unpackStageText: String = ""
) {
    val defaultJavaVersionInstalled: Boolean
        get() = runtimes.values.any { it.installed }

    fun isVersionInstalled(v: Int): Boolean = runtimes[v]?.installed == true
}

/**
 * Provisions and manages Android bionic OpenJDK runtimes and verifies bridge native libraries.
 *
 * - Runtime archives downloaded from MojoLauncher OpenJDK 17/21/25 Android builds
 *   (Pojav split layout: `universal.tar.xz` + `bin-<arch>.tar.xz` in a single zip).
 * - Only the device-matching ABI archive is decompressed (saves 30% I/O and storage).
 * - Pure Java XZ decompression (org.tukaani:xz) + custom TAR extractor (no exec of external binaries).
 * - Atomic directory swap ensures interrupted unpacks never corrupt an existing working runtime.
 */
class RuntimeManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val settingsStore = SettingsStore.get(appContext)
    private val mirror = MirrorManager.get(appContext)
    private val downloadManager = DownloadManager.get(appContext)

    private val runtimesRoot = File(appContext.filesDir, "runtimes").apply { mkdirs() }
    private val bridgeDir = File(appContext.filesDir, "bridge").apply { mkdirs() }

    private val mutex = Mutex()

    private val _state = MutableStateFlow(RuntimeEnvironmentState())
    val state: StateFlow<RuntimeEnvironmentState> = _state.asStateFlow()

    suspend fun refresh() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val map = mutableMapOf<Int, RuntimeInfo>()
            for (v in SUPPORTED_JAVA_VERSIONS) {
                map[v] = inspectRuntime(v)
            }
            // Clean up stale interrupted staging directories
            runtimesRoot.listFiles()?.filter { it.name.endsWith(".tmp") || it.name.endsWith(".old") }?.forEach { stale ->
                if (stale.name.endsWith(".old")) {
                    // Recover .old if main dir is missing
                    val mainName = stale.name.removeSuffix(".old")
                    val mainDir = File(runtimesRoot, mainName)
                    if (!mainDir.exists()) stale.renameTo(mainDir) else stale.deleteRecursively()
                } else {
                    stale.deleteRecursively()
                }
            }

            val bridge = ensureBridgeReadyInternal()
            _state.value = RuntimeEnvironmentState(runtimes = map, bridge = bridge)
        }
    }

    private fun inspectRuntime(javaVersion: Int): RuntimeInfo {
        val dir = File(runtimesRoot, "jre-$javaVersion")
        val marker = File(dir, RUNTIME_MARKER)
        val libJvm = File(dir, ".placeholder")
        if (!marker.isFile) {
            return RuntimeInfo(javaVersion, false, dir.absolutePath, "", "", 0L)
        }
        val meta = runCatching { JSONObject(marker.readText()) }.getOrNull()
        val relHome = meta?.optString("jreHomeRel", ".") ?: "."
        val home = if (relHome == ".") dir else File(dir, relHome)
        val jvmFile = File(home, "lib/server/libjvm.so")
        val installed = jvmFile.isFile && File(home, "lib/modules").isFile
        val size = if (dir.exists()) runCatching { dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L) else 0L
        return RuntimeInfo(
            javaVersion = javaVersion,
            installed = installed,
            runtimeDirPath = dir.absolutePath,
            jreHomePath = home.absolutePath,
            libJvmPath = jvmFile.absolutePath,
            sizeBytes = size,
            source = meta?.optString("source", "").orEmpty()
        )
    }

    private val managerScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    private val notifiedRuntimeFailures = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    init {
        // Auto-refresh runtime state when a runtime download/install finishes, and show
        // a top-right error card (not Toast) if it fails.
        managerScope.launch {
            downloadManager.tasks.collect { tasks ->
                val runtimeTasks = tasks.filter { it.kind == DownloadKind.RUNTIME }
                val anyActive = runtimeTasks.any { it.isActive }
                if (!anyActive && runtimeTasks.isNotEmpty()) {
                    refresh()
                }
                for (t in runtimeTasks) {
                    if (t.status == DownloadStatus.FAILED && notifiedRuntimeFailures.add(t.id)) {
                        UiNotifier.error(
                            title = appContext.getString(R.string.runtime_install_failed, t.errorMessage ?: ""),
                            message = t.errorMessage ?: ""
                        )
                    }
                }
            }
        }
    }

    /**
     * Starts downloading & installing [javaVersion] (17, 21 or 25) via DownloadManager with
     * automatic mirror acceleration. Returns the DownloadTask id for progress observation.
     */
    fun installRuntime(javaVersion: Int): String {
        val version = if (javaVersion in SUPPORTED_JAVA_VERSIONS) javaVersion else settingsStore.current.defaultJavaVersion
        val url = "https://github.com/MojoLauncher/android-openjdk-build-17-25/releases/download/rolling/jre$version-pojav.zip"
        val urls = mirror.candidates(url)
        val holder = arrayOf("")

        return downloadManager.enqueue(
            urls = urls,
            fileName = "jre$version-pojav.zip",
            title = "OpenJDK $version Runtime",
            subtitle = "JRE $version",
            kind = DownloadKind.RUNTIME,
            onPostProcess = { downloadedZip ->
                installFromZipArchive(version, downloadedZip, sourceLabel = url) { stage ->
                    downloadManager.updateStage(holder[0], stage)
                }
            },
            onMainComplete = {
                // Success top-right notification card (non-download notification)
                UiNotifier.success(appContext.getString(R.string.runtime_install_done), "OpenJDK $version")
            }
        ).also { id -> holder[0] = id }
    }

    /**
     * Imports a local JRE archive (.zip, .tar.xz, .tar.gz) already copied to [localFile] for [javaVersion].
     */
    suspend fun importLocalRuntimeArchive(javaVersion: Int, localFile: File): Result<RuntimeInfo> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                unpackArchiveIntoRuntime(javaVersion, localFile, sourceLabel = "local-import") { }
                refreshLocked()
                UiNotifier.success(appContext.getString(R.string.runtime_install_done), "OpenJDK $javaVersion")
                inspectRuntime(javaVersion)
            }.onFailure { t ->
                UiNotifier.error(
                    title = appContext.getString(R.string.runtime_install_failed, t.message ?: ""),
                    message = t.toString()
                )
            }
        }
    }

    private suspend fun installFromZipArchive(
        javaVersion: Int,
        archiveFile: File,
        sourceLabel: String,
        onStage: (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            unpackArchiveIntoRuntime(javaVersion, archiveFile, sourceLabel, onStage)
        }
    }

    private fun unpackArchiveIntoRuntime(
        javaVersion: Int,
        archiveFile: File,
        sourceLabel: String,
        onStage: (String) -> Unit
    ) {
        val targetDir = File(runtimesRoot, "jre-$javaVersion")
        val stagingDir = File(runtimesRoot, "jre-$javaVersion.tmp")
        val backupDir = File(runtimesRoot, "jre-$javaVersion.old")

        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        try {
            onStage("正在解析安装包…")
            val lowerName = archiveFile.name.lowercase()
            val isZip = lowerName.endsWith(".zip") || isZipMagic(archiveFile)
            var extractedBySplit = false

            if (isZip) {
                ZipFile(archiveFile).use { zip ->
                    val universalEntry = zip.getEntry("universal.tar.xz")
                    // Map Android ABI to Pojav bin archive name
                    val abiOrder = Build.SUPPORTED_ABIS.toList()
                    val archNames = abiOrder.mapNotNull { abi ->
                        when (abi) {
                            "arm64-v8a" -> "bin-arm64.tar.xz"
                            "armeabi-v7a" -> "bin-arm.tar.xz"
                            "x86_64" -> "bin-x86_64.tar.xz"
                            "x86" -> "bin-x86.tar.xz"
                            else -> null
                        }
                    }.distinct()

                    var binEntry = archNames.firstNotNullOfOrNull { name ->
                        zip.getEntry(name)?.let { Pair(name, it) }
                    }

                    if (universalEntry != null && binEntry != null) {
                        extractedBySplit = true
                        onStage("正在解压通用运行时文件…")
                        zip.getInputStream(universalEntry).use { input ->
                            XZInputStream(input).use { xz ->
                                TarExtractor.extract(xz, stagingDir) { st ->
                                    onStage("正在解压通用运行时… ${ZipUtilsBytes.format(st.bytesWritten)}")
                                }
                            }
                        }

                        onStage("正在解压当前架构原生组件…")
                        zip.getInputStream(binEntry.second).use { input ->
                            XZInputStream(input).use { xz ->
                                TarExtractor.extract(xz, stagingDir) { st ->
                                    onStage("正在解压架构组件… ${ZipUtilsBytes.format(st.bytesWritten)}")
                                }
                            }
                        }
                    }
                }
            }

            if (!extractedBySplit) {
                if (isZip) {
                    onStage("正在解压 ZIP 运行时…")
                    FileInputStream(archiveFile).use { input ->
                        ZipUtils.extractZip(input, stagingDir, onProgress = { written ->
                            onStage("正在解压… ${ZipUtilsBytes.format(written)}")
                        })
                    }
                } else if (lowerName.endsWith(".xz")) {
                    onStage("正在解压 tar.xz 运行时…")
                    FileInputStream(archiveFile).use { input ->
                        XZInputStream(input).use { xz ->
                            TarExtractor.extract(xz, stagingDir) { st ->
                                onStage("正在解压… ${ZipUtilsBytes.format(st.bytesWritten)}")
                            }
                        }
                    }
                } else {
                    onStage("正在解压 tar.gz 运行时…")
                    FileInputStream(archiveFile).use { input ->
                        java.util.zip.GZIPInputStream(input).use { gz ->
                            TarExtractor.extract(gz, stagingDir)
                        }
                    }
                }
            }

            onStage("正在校验 Java 虚拟机…")
            val libJvm = findLibJvm(stagingDir)
                ?: throw IllegalStateException("Archive does not contain lib/server/libjvm.so (not an OpenJDK runtime archive)")
            val jreHome = libJvm.parentFile?.parentFile?.parentFile
                ?: throw IllegalStateException("Cannot resolve java.home from ${libJvm.absolutePath}")

            if (!File(jreHome, "lib/modules").isFile) {
                throw IllegalStateException("Runtime missing lib/modules image (incomplete JRE package)")
            }
            // Ensure every native library is readable/executable even if tar mode was 0644.
            runCatching {
                jreHome.walkTopDown().filter { it.isFile && it.name.endsWith(".so") }.forEach { so ->
                    so.setReadable(true, false)
                    so.setExecutable(true, true)
                }
            }
            File(jreHome, "lib/server/libjvm.so").setExecutable(true, true)
            File(jreHome, "lib/server/libjvm.so").setReadable(true, true)
            File(jreHome, "lib/jvm.cfg").takeIf { it.exists() }?.setReadable(true, true)

            val relHome = stagingDir.canonicalFile.toURI().relativize(jreHome.canonicalFile.toURI()).path
                .trimEnd('/').ifBlank { "." }

            val marker = JSONObject()
                .put("javaVersion", javaVersion)
                .put("jreHomeRel", relHome)
                .put("source", sourceLabel)
                .put("installedAt", System.currentTimeMillis())
            File(stagingDir, RUNTIME_MARKER).writeText(marker.toString(2))

            // Atomic swap: old -> .old, staging -> target, delete .old (with rollback on failure)
            if (backupDir.exists()) backupDir.deleteRecursively()
            val hadOld = targetDir.exists()
            if (hadOld && !targetDir.renameTo(backupDir)) {
                targetDir.deleteRecursively()
            }

            val swapped = stagingDir.renameTo(targetDir)
            if (!swapped) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }

            if (!File(targetDir, RUNTIME_MARKER).isFile && hadOld && backupDir.exists()) {
                targetDir.deleteRecursively()
                backupDir.renameTo(targetDir)
                throw IllegalStateException("Failed to finalize runtime directory")
            }
            if (backupDir.exists()) backupDir.deleteRecursively()
        } catch (t: Throwable) {
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            if (!targetDir.exists() && backupDir.exists()) backupDir.renameTo(targetDir)
            throw t
        }
    }

    private fun findLibJvm(root: File, depth: Int = 0): File? {
        if (depth > 6) return null
        val direct = File(root, "lib/server/libjvm.so")
        if (direct.isFile) return direct
        val children = root.listFiles() ?: return null
        for (c in children) {
            if (c.isDirectory) {
                val found = findLibJvm(c, depth + 1)
                if (found != null) return found
            }
        }
        return null
    }

    private fun isZipMagic(file: File): Boolean {
        return runCatching {
            FileInputStream(file).use { it.read() == 'P'.code && it.read() == 'K'.code }
        }.getOrDefault(false)
    }

    private fun removeRuntimeDir(javaVersion: Int) {
        File(runtimesRoot, "jre-$javaVersion").deleteRecursively()
    }

    suspend fun removeRuntime(javaVersion: Int) = withContext(Dispatchers.IO) {
        mutex.withLock {
            removeRuntimeDir(javaVersion)
            refreshLocked()
            UiNotifier.success(appContext.getString(R.string.runtime_removed))
        }
    }

    private fun refreshLocked() {
        val map = mutableMapOf<Int, RuntimeInfo>()
        for (v in SUPPORTED_JAVA_VERSIONS) map[v] = inspectRuntime(v)
        _state.value = _state.value.copy(runtimes = map, bridge = ensureBridgeReadyInternal())
    }

    /**
     * Ensures veimind-bridge.jar is extracted from APK assets and bridge native libs are on a
     * real POSIX directory readable by HotSpot System.load(). Falls back to unzipping .so
     * files directly from the APK if a ROM keeps them inside the APK without extraction.
     */
    private fun ensureBridgeReadyInternal(): BridgeStatus {
        val bridgeJar = File(bridgeDir, BRIDGE_JAR_NAME)
        val expectedStamp = runCatching {
            val p = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            val vc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()
            // lastUpdateTime changes on every APK overwrite install (even when versionCode stays the same on same-day builds),
            // guaranteeing that a rebuilt veimind-bridge.jar in assets is always re-extracted over an older copy.
            (vc * 31L) xor p.lastUpdateTime
        }.getOrDefault(System.currentTimeMillis()) * 10 + (if (appContext.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) 1L else 0L)
        // Also check asset size to avoid stale bridge after rebuild
        val assetSize = runCatching {
            appContext.assets.openFd("bridge/$BRIDGE_JAR_NAME").use { it.length }
        }.getOrDefault(-1L)

        val prefs = appContext.getSharedPreferences("bridge_state", Context.MODE_PRIVATE)
        val savedStamp = prefs.getLong("bridge_stamp", -1L)
        if (!bridgeJar.isFile || bridgeJar.length() == 0L || savedStamp != expectedStamp || (assetSize > 0 && bridgeJar.length() != assetSize)) {
            runCatching {
                val tmp = File(bridgeDir, "$BRIDGE_JAR_NAME.tmp")
                appContext.assets.open("bridge/$BRIDGE_JAR_NAME").use { input ->
                    FileOutputStream(tmp).use { output -> input.copyTo(output) }
                }
                if (tmp.renameTo(bridgeJar)) {
                    prefs.edit().putLong("bridge_stamp", expectedStamp).apply()
                } else {
                    tmp.copyTo(bridgeJar, overwrite = true)
                    tmp.delete()
                }
            }
        }

        val requiredLibs = listOf("libsdl-arc.so", "libarc.so", "libarc-freetype.so", "libvmlrunner.so")
        val nativeLibDir = File(appContext.applicationInfo.nativeLibraryDir)
        val missingInNativeDir = requiredLibs.filter { !File(nativeLibDir, it).isFile }

        var resolvedJvmNativeDir = nativeLibDir.absolutePath
        var missing = missingInNativeDir

        if (missingInNativeDir.isNotEmpty()) {
            // Fallback: extract bundled .so files from the APK into filesDir/native_bridge/<abi>
            val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
            val fallbackDir = File(appContext.filesDir, "native_bridge/$primaryAbi").apply { mkdirs() }
            runCatching {
                ZipFile(appContext.applicationInfo.sourceDir).use { apk ->
                    for (lib in requiredLibs) {
                        val entry = apk.getEntry("lib/$primaryAbi/$lib")
                        val outFile = File(fallbackDir, lib)
                        if (entry != null && (!outFile.isFile || outFile.length() != entry.size)) {
                            val tmp = File(fallbackDir, "$lib.tmp")
                            apk.getInputStream(entry).use { input -> FileOutputStream(tmp).use { o -> input.copyTo(o) } }
                            tmp.renameTo(outFile)
                            outFile.setReadable(true, true)
                            outFile.setExecutable(true, true)
                        }
                    }
                }
            }
            missing = requiredLibs.filter { !File(fallbackDir, it).isFile }
            resolvedJvmNativeDir = fallbackDir.absolutePath
        }

        return BridgeStatus(
            bridgeJarPath = bridgeJar.absolutePath,
            bridgeJarReady = bridgeJar.isFile,
            nativeLibDirPath = nativeLibDir.absolutePath,
            nativeLibsOk = missing.isEmpty(),
            missingLibs = missing,
            resolvedNativeDirForJvm = resolvedJvmNativeDir
        )
    }

    suspend fun refreshBridgeOnly(): BridgeStatus = withContext(Dispatchers.IO) {
        val b = ensureBridgeReadyInternal()
        _state.value = _state.value.copy(bridge = b)
        b
    }

    companion object {
        val SUPPORTED_JAVA_VERSIONS = listOf(17, 21, 25)
        private const val RUNTIME_MARKER = "veimind-runtime.json"
        const val BRIDGE_JAR_NAME = "veimind-bridge.jar"

        private object ZipUtilsBytes {
            fun format(bytes: Long): String = io.github.veibai.vml.core.util.VersionUtil.formatBytes(bytes)
        }

        @Volatile private var instance: RuntimeManager? = null
        fun get(context: Context): RuntimeManager =
            instance ?: synchronized(this) {
                instance ?: RuntimeManager(context.applicationContext).also { instance = it }
            }
    }
}
