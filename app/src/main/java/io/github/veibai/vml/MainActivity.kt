package io.github.veibai.vml

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.veibai.vml.core.prefs.SettingsStore
import io.github.veibai.vml.core.util.LocaleHelper
import io.github.veibai.vml.data.repo.InstanceRepository
import io.github.veibai.vml.ui.LauncherAppRoot
import io.github.veibai.vml.ui.theme.VmlTheme
import io.github.veibai.vml.ui.vm.LauncherViewModel

/**
 * Launcher main activity. Locked landscape, immersive edge-to-edge including display cutouts.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: LauncherViewModel by viewModels()
    @Volatile private var lastUncleanAlertMs: Long = 0L

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        applyImmersiveLayout()

        setContent {
            VmlTheme {
                LauncherAppRoot(
                    viewModel = viewModel,
                    onOpenUrl = ::openExternalUrl,
                    onOpenPermissionSettings = ::openSystemPermissionSetting
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveLayout()
        InstanceRepository.get(this).syncSessionResults()
        checkUncleanGameExit()
    }

    private fun checkUncleanGameExit() {
        try {
            val ev = io.github.veibai.vml.runtime.RunningGameTracker.checkAndConsumeUncleanExit(this) ?: return
            // Only alert once per minute to avoid duplicate cards
            val now = System.currentTimeMillis()
            if (now - lastUncleanAlertMs < 60_000L) return
            lastUncleanAlertMs = now
            val summary = io.github.veibai.vml.runtime.RunningGameTracker.buildCrashReportFromDisk(ev.dataDir)
            val brief = summary.lineSequence().filter { it.isNotBlank() }.take(12).joinToString("\n").take(950)
            io.github.veibai.vml.ui.notify.UiNotifier.error(
                title = getString(R.string.unclean_exit_title),
                message = brief + "\n\n" + getString(R.string.unclean_exit_hint),
                durationMs = 12_000L
            )
        } catch (_: Throwable) {}
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveLayout()
    }

    fun applyImmersiveLayout() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            window.attributes = lp
        }
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
    }

    fun openExternalUrl(url: String) {
        try {
            val uri = Uri.parse(url)
            if (uri.scheme.isNullOrBlank()) return
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: Exception) {
            io.github.veibai.vml.ui.notify.UiNotifier.warning(
                getString(R.string.error_no_handler),
                url
            )
        }
    }

    fun openSystemPermissionSetting(which: String) {
        try {
            val intent: Intent = when (which) {
                "install_apk" -> Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")
                )
                "all_files" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                    } else {
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                    }
                }
                "battery" -> Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
                else -> Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            }
            startActivity(intent)
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } catch (_: Throwable) {
                io.github.veibai.vml.ui.notify.UiNotifier.warning(getString(R.string.error_no_handler))
            }
        }
    }
}
