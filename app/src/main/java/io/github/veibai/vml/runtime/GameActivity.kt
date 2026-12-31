package io.github.veibai.vml.runtime

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.SdlKeycodes
import io.github.veibai.vml.ui.theme.VmlTheme

/**
 * Game host Activity running inside the isolated `:game` Android process.
 *
 * Renders Mindustry into a SurfaceView via the pure-C "vml" SDL video driver and shows
 * lightweight Compose overlays (boot progress, HUD control menu, live log viewer).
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
                session.setHudOpen(!session.hudOpen.value)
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
        val instanceName = remember { intent.getStringExtra(GameSession.EXTRA_INSTANCE_NAME).orEmpty() }
        val logs by session.logs.collectAsState()
        val status by session.statusText.collectAsState()
        val booting by session.booting.collectAsState()
        val lastError by session.lastError.collectAsState()
        val showLogs by session.showLogs.collectAsState()
        val hudOpen by session.hudOpen.collectAsState()

        var showForceQuitConfirm by remember { mutableStateOf(false) }
        val clipboard = LocalClipboardManager.current
        val darkCard = Color(0xE6161820)
        val onDark = Color(0xFFF3F4F8)

        BackHandler { session.setHudOpen(!hudOpen) }

        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(factory = { surfaceView }, modifier = Modifier.fillMaxSize())

            if (booting || lastError != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xCC0C0E14))
                        .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.safeDrawing)),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = darkCard),
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .widthIn(min = 360.dp, max = 680.dp)
                    ) {
                        var copiedHint by remember { mutableStateOf(false) }
                        val crashReport by session.crashReport.collectAsState()
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 16.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleMedium,
                                color = onDark,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(text = instanceName, color = Color(0xFFAAB2C0), fontSize = 12.sp)

                            if (booting && lastError == null) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        progress = { 0.45f },
                                        color = Color(0xFF82B1FF),
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.5.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(status, color = onDark, style = MaterialTheme.typography.bodyMedium)
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                LinearProgressIndicator(
                                    progress = { 0.45f },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = Color(0xFF82B1FF)
                                )
                            }

                            if (lastError != null) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = stringResource(R.string.game_hud_boot_failed),
                                    color = Color(0xFFFF8A80),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                SelectionContainer {
                                    Text(
                                        text = lastError ?: "",
                                        color = Color(0xFFFFCCBC),
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }

                            if (!crashReport.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "HotSpot Crash Report (hs_err / vm_stdout):",
                                    color = Color(0xFFFF8A80),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF0D1017),
                                    modifier = Modifier.fillMaxWidth().height(140.dp)
                                ) {
                                    SelectionContainer {
                                        Text(
                                            text = crashReport!!,
                                            color = Color(0xFFB0BEC5),
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.padding(8.dp).verticalScroll(rememberScrollState())
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            val tail = logs.lines().filter { it.isNotBlank() }.takeLast(5).joinToString("\n")
                            SelectionContainer {
                                Text(
                                    text = tail.ifBlank { stringResource(R.string.loading) },
                                    color = Color(0xFF9AA4B5),
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 5,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (lastError != null) {
                                    Button(
                                        onClick = {
                                            val fullDiag = buildString {
                                                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} Android ${Build.VERSION.RELEASE} (${Build.SUPPORTED_ABIS.joinToString()})")
                                                appendLine("App version: ${io.github.veibai.vml.BuildConfig.VERSION_NAME}")
                                                appendLine("Instance: $instanceName")
                                                appendLine("Error: ${session.lastError.value}")
                                                if (!crashReport.isNullOrBlank()) appendLine(crashReport)
                                                appendLine("--- Full session logs ---")
                                                appendLine(session.logs.value)
                                            }
                                            clipboard.setText(AnnotatedString(fullDiag))
                                            copiedHint = true
                                        },
                                        contentPadding = ButtonDefaults.ContentPadding
                                    ) {
                                        Text(stringResource(R.string.logs_copy_all), fontSize = 12.sp)
                                    }
                                    TextButton(onClick = { session.forceStopProcess() }) {
                                        Text(stringResource(R.string.game_hud_back_launcher))
                                    }
                                    if (copiedHint) {
                                        Text("已复制", color = Color(0xFF80CBC4), fontSize = 12.sp)
                                    }
                                } else {
                                    OutlinedButton(onClick = { session.toggleLogs() }) {
                                        Text(stringResource(R.string.game_hud_logs), fontSize = 12.sp)
                                    }
                                    TextButton(onClick = { session.forceStopProcess() }) {
                                        Text(stringResource(R.string.launch_stop))
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.safeDrawing))
                        .padding(top = 10.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(color = Color(0xAA14161C), shape = RoundedCornerShape(50), shadowElevation = 4.dp) {
                        Text(
                            text = stringResource(R.string.game_hud_open),
                            color = onDark,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { session.setHudOpen(true) }
                                .padding(horizontal = 16.dp, vertical = 9.dp)
                        )
                    }
                }
            }

            if (hudOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x66000000))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { session.setHudOpen(false) }
                        .windowInsetsPadding(WindowInsets.safeDrawing),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = darkCard,
                        tonalElevation = 8.dp,
                        modifier = Modifier
                            .widthIn(min = 380.dp, max = 640.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                enabled = false,
                                onClick = {}
                            )
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                text = instanceName.ifBlank { stringResource(R.string.app_name) },
                                color = onDark,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(status, color = Color(0xFFAEB6C4), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(modifier = Modifier.height(14.dp))
                            HorizontalDivider(color = Color(0x26FFFFFF))
                            Spacer(modifier = Modifier.height(14.dp))

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(onClick = { session.setHudOpen(false) }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.game_hud_resume))
                                }
                                FilledTonalButton(
                                    onClick = {
                                        session.setHudOpen(false)
                                        session.requestGracefulQuit()
                                    },
                                    modifier = Modifier.weight(1.3f)
                                ) { Text(stringResource(R.string.game_hud_quit_graceful)) }
                                OutlinedButton(
                                    onClick = { showForceQuitConfirm = true },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                                    modifier = Modifier.weight(1f)
                                ) { Text(stringResource(R.string.game_hud_force_quit)) }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        session.setHudOpen(false)
                                        showSoftKeyboard()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text(stringResource(R.string.game_hud_keyboard)) }

                                OutlinedButton(
                                    onClick = { session.toggleLogs() },
                                    modifier = Modifier.weight(1f)
                                ) { Text(stringResource(R.string.game_hud_logs)) }
                            }

                            Spacer(modifier = Modifier.height(14.dp))
                            Text(text = stringResource(R.string.game_hud_touch_help), color = Color(0xFF9AA4B5), fontSize = 12.sp)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(text = stringResource(R.string.game_hud_quit_confirm), color = Color(0xFFFFCC80), fontSize = 12.sp)
                        }
                    }
                }
            }

            if (showLogs) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x88000000))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { session.setShowLogs(false) },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xF212141B),
                        modifier = Modifier
                            .fillMaxWidth(0.86f)
                            .fillMaxHeight(0.82f)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = false, onClick = {})
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.logs_title),
                                    color = onDark,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { clipboard.setText(AnnotatedString(logs)) }) {
                                    Text(stringResource(R.string.logs_copy_all), color = Color(0xFF82B1FF))
                                }
                                TextButton(onClick = { session.setShowLogs(false) }) {
                                    Text(stringResource(R.string.close), color = onDark)
                                }
                            }
                            val scroll = rememberScrollState()
                            LaunchedEffect(logs.length) { scroll.scrollTo(scroll.maxValue) }
                            SelectionContainer {
                                Text(
                                    text = logs,
                                    color = Color(0xFFD5DCE8),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    modifier = Modifier.fillMaxSize().verticalScroll(scroll)
                                )
                            }
                        }
                    }
                }
            }

            if (showForceQuitConfirm) {
                AlertDialog(
                    onDismissRequest = { showForceQuitConfirm = false },
                    title = { Text(stringResource(R.string.game_hud_force_quit)) },
                    text = { Text(stringResource(R.string.game_hud_quit_confirm)) },
                    confirmButton = {
                        Button(
                            onClick = {
                                showForceQuitConfirm = false
                                session.forceStopProcess()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) { Text(stringResource(R.string.game_hud_force_quit)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showForceQuitConfirm = false }) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                )
            }
        }
    }
}
