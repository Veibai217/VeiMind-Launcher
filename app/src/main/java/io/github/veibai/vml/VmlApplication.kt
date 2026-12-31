package io.github.veibai.vml

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import io.github.veibai.vml.core.prefs.SettingsStore
import io.github.veibai.vml.core.util.LauncherLogBuffer
import io.github.veibai.vml.data.repo.InstanceRepository
import io.github.veibai.vml.download.DownloadManager
import io.github.veibai.vml.download.DownloadService
import io.github.veibai.vml.runtime.RuntimeManager
import java.io.File

class VmlApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        createChannels()

        // Eagerly initialize state stores so Compose first frame has consistent data.
        SettingsStore.get(this)
        InstanceRepository.get(this)
        RuntimeManager.get(this)
        DownloadManager.get(this)

        cleanupStaleStaging()

        LauncherLogBuffer.i("App", "Started ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), pkg=$packageName")
        LauncherLogBuffer.i("Env", "nativeLibraryDir=$applicationInfo.nativeLibraryDir")
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    DownloadService.CHANNEL_DOWNLOADS,
                    getString(R.string.notif_channel_downloads),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.notif_channel_downloads_desc)
                    enableVibration(false)
                    setShowBadge(false)
                }
            )
        }
    }

    private fun cleanupStaleStaging() {
        Thread {
            runCatching {
                val root = File(cacheDir, "downloads")
                val cutoff = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
                root.listFiles()?.forEach { f ->
                    if (f.lastModified() < cutoff) f.deleteRecursively()
                }
            }
        }.start()
    }
}
