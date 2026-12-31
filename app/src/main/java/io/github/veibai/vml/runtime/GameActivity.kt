package io.github.veibai.vml.runtime

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.veibai.vml.core.util.SdlKeycodes
import io.github.veibai.vml.ui.theme.VmlTheme

/**
 * Game host Activity running inside the isolated `:game` Android process.
 *
 * Renders Mindustry into a SurfaceView via the pure-C "vml" SDL video driver and overlays
 * a non-blocking floating bubble + draggable live-log card (GameHudOverlay).
 */
class GameActivity : ComponentActivity() {

    private lateinit var session: GameSession
    private lateinit var surfaceView: GameSurfaceView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.clearFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        applyImmersiveMode()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        RunningGameTracker.markRunning(this, intent.getStringExtra(GameSession.EXTRA_INSTANCE_ID).orEmpty(), android.os.Process.myPid())
        session = GameSession(this)
        surfaceView = GameSurfaceView(this, session)
        session.initBridgeAndSurfaceReadyWait()

        setContent {
            VmlTheme(forceDark = true) {
                GameScreenContent(session = session, surfaceView = surfaceView)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveMode()
        session.onResumeLifecycle()
    }

    override fun onPause() {
        session.onPauseLifecycle()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    override fun onDestroy() {
        session.onDestroySession()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(event)
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                session.toggleCard()
            }
            return true
        }
        val consumed = handleHardwareKey(event.keyCode, event.action, event)
        return if (consumed) true else super.dispatchKeyEvent(event)
    }

    fun handleHardwareKey(keyCode: Int, action: Int, event: KeyEvent?): Boolean {
        val scancode = SdlKeycodes.toScancode(keyCode) ?: return false
        val down = action == KeyEvent.ACTION_DOWN
        val repeat = if (down && (event?.repeatCount ?: 0) > 0) 1 else 0
        runCatching {
            NativeVmBridge.nativeSendInput(NativeVmBridge.MSG_KEY, scancode, if (down) 1 else 0, repeat, 0, null)
        }
        if (down && repeat == 0) {
            val ctrlOrAlt = event?.isCtrlPressed == true || event?.isAltPressed == true
            val uni = event?.unicodeChar ?: 0
            if (!ctrlOrAlt && uni != 0) {
                val ch = uni.toChar()
                if (SdlKeycodes.isPrintableCharacter(ch)) {
                    runCatching { NativeVmBridge.nativeSendInput(NativeVmBridge.MSG_TEXT, 0, 0, 0, 0, ch.toString()) }
                }
            }
        }
        return true
    }

    fun showSoftKeyboard() {
        runOnUiThread {
            surfaceView.requestFocus()
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(surfaceView, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun hideSoftKeyboard() {
        runOnUiThread {
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.hideSoftInputFromWindow(surfaceView.windowToken, 0)
        }
    }

    fun applyImmersiveMode() {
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
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
    }

    @Composable
    private fun GameScreenContent(session: GameSession, surfaceView: GameSurfaceView) {
        val instanceName = androidx.compose.runtime.remember {
            intent.getStringExtra(GameSession.EXTRA_INSTANCE_NAME).orEmpty()
        }

        BackHandler { session.toggleCard() }

        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(factory = { surfaceView }, modifier = Modifier.fillMaxSize())

            GameHudOverlay(
                session = session,
                instanceName = instanceName,
                onShowSoftKeyboard = { showSoftKeyboard() },
                onHideSoftKeyboard = { hideSoftKeyboard() }
            )
        }
    }
}
