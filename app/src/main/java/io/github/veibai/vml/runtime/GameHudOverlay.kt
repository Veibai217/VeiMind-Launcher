package io.github.veibai.vml.runtime

import android.content.SharedPreferences
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.veibai.vml.R
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val OverlayBg = Color(0xEB12151D)
private val OverlayInnerBg = Color(0xF20A0D14)
private val OverlayOnDark = Color(0xFFF3F4F8)
private val OverlaySubtle = Color(0xFF9AA4B5)
private val OverlayAccent = Color(0xFF82B1FF)
private val OverlayOk = Color(0xFF69F0AE)
private val OverlayErr = Color(0xFFFF8A80)

/**
 * Draggable/dismissible HUD overlay rendered on top of GameSurfaceView.
 *
 * Interaction contract:
 * - Collapsed: a single tiny floating pill ("Menu" + status dot). Tap opens the log/control card;
 *   drag moves it, release snaps to the nearest left/right safe edge.
 * - Expanded: compact live-log + control card. Clicking outside does NOT close it and touches
 *   pass straight through to the game. Drag its header to move it; drag to the lower-middle of
 *   the screen (or fling down) and release to fold it back into the floating bubble.
 * - Errors force the card open so crash diagnostics are immediately reachable.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun GameHudOverlay(
    session: GameSession,
    instanceName: String,
    onShowSoftKeyboard: () -> Unit,
    onHideSoftKeyboard: () -> Unit
) {
    val logs by session.logs.collectAsState()
    val status by session.statusText.collectAsState()
    val booting by session.booting.collectAsState()
    val lastError by session.lastError.collectAsState()
    val cardOpen by session.cardOpen.collectAsState()

    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("vml_hud_overlay", android.content.Context.MODE_PRIVATE) }

    var showForceQuitConfirm by remember { mutableStateOf(false) }

    CompositionLocalProvider(LocalOverscrollConfiguration provides null) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.systemBars))
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val containerW = constraints.maxWidth.toFloat()
            val containerH = constraints.maxHeight.toFloat()

            if (!cardOpen) {
                FloatingBubble(
                    booting = booting,
                    hasError = lastError != null,
                    containerW = containerW,
                    containerH = containerH,
                    prefs = prefs,
                    onClick = { session.setCardOpen(true) }
                )
            } else {
                ExpandedLogCard(
                    session = session,
                    instanceName = instanceName,
                    logs = logs,
                    status = status,
                    booting = booting,
                    lastError = lastError,
                    containerW = containerW,
                    containerH = containerH,
                    maxWidthDp = maxWidth,
                    maxHeightDp = maxHeight,
                    prefs = prefs,
                    onCollapse = { session.setCardOpen(false) },
                    onShowKeyboard = onShowSoftKeyboard,
                    onHideKeyboard = onHideSoftKeyboard,
                    onForceQuitRequest = { showForceQuitConfirm = true }
                )
            }
        }
    }

    if (showForceQuitConfirm) {
        // Inline confirmation inside the same software-canvas composition tree (no Dialog window, no shadow layers)
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0x88000000)),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xF2181C26),
                shadowElevation = OverlayRenderPolicy.SHADOW_ELEVATION_DP.dp,
                tonalElevation = OverlayRenderPolicy.TONAL_ELEVATION_DP.dp,
                border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                modifier = Modifier.width(360.dp).padding(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.game_hud_force_quit), color = OverlayOnDark, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(stringResource(R.string.game_hud_quit_confirm), color = OverlaySubtle, fontSize = 12.sp)
                    Spacer(modifier = Modifier.size(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { showForceQuitConfirm = false },
                            elevation = zeroButtonElevation(),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text(stringResource(R.string.cancel), fontSize = 12.sp, color = OverlayOnDark) }
                        Button(
                            onClick = {
                                showForceQuitConfirm = false
                                session.forceStopProcess()
                            },
                            elevation = zeroButtonElevation(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) { Text(stringResource(R.string.game_hud_force_quit), fontSize = 12.sp) }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun zeroButtonElevation() = ButtonDefaults.buttonElevation(
    defaultElevation = OverlayRenderPolicy.BUTTON_SHADOW_ELEVATION_DP.dp,
    pressedElevation = OverlayRenderPolicy.BUTTON_SHADOW_ELEVATION_DP.dp,
    focusedElevation = OverlayRenderPolicy.BUTTON_SHADOW_ELEVATION_DP.dp,
    hoveredElevation = OverlayRenderPolicy.BUTTON_SHADOW_ELEVATION_DP.dp,
    disabledElevation = OverlayRenderPolicy.BUTTON_SHADOW_ELEVATION_DP.dp
)

@Composable
private fun FloatingBubble(
    booting: Boolean,
    hasError: Boolean,
    containerW: Float,
    containerH: Float,
    prefs: SharedPreferences,
    onClick: () -> Unit
) {
    val density = LocalDensity.current
    val marginPx = with(density) { 10.dp.toPx() }
    var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
    var pos by remember { mutableStateOf<Offset?>(null) }

    val dotColor = when {
        hasError -> OverlayErr
        booting -> OverlayAccent
        else -> OverlayOk
    }
    val pulseAlpha by if (booting) {
        val transition = rememberInfiniteTransition(label = "bootDotPulse")
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(animation = tween(650), repeatMode = RepeatMode.Reverse),
            label = "bootDotAlpha"
        )
    } else {
        remember { mutableStateOf(1f) }
    }

    LaunchedEffect(containerW, containerH, bubbleSize) {
        if (containerW <= 0f || containerH <= 0f || bubbleSize.width <= 0 || bubbleSize.height <= 0) return@LaunchedEffect
        val fx = prefs.getFloat("bubble_fx", -1f)
        val fy = prefs.getFloat("bubble_fy", -1f)
        val rawX = if (pos == null) {
            if (fx >= 0f) fx * containerW else containerW - bubbleSize.width - marginPx
        } else pos!!.x
        val rawY = if (pos == null) {
            if (fy >= 0f) fy * containerH else marginPx * 1.2f
        } else pos!!.y
        val snapped = OverlayGeometry.snapBubblePosition(
            x = rawX,
            y = rawY,
            bubbleW = bubbleSize.width.toFloat(),
            bubbleH = bubbleSize.height.toFloat(),
            containerW = containerW,
            containerH = containerH,
            edgeMargin = marginPx
        )
        pos = Offset(snapped.first, snapped.second)
    }

    val currentPos = pos
    Surface(
        color = Color(0xD6141822),
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, if (hasError) Color(0x88FF8A80) else Color(0x33FFFFFF)),
        shadowElevation = OverlayRenderPolicy.SHADOW_ELEVATION_DP.dp,
        modifier = Modifier
            .onSizeChanged { bubbleSize = it }
            .offset {
                if (currentPos != null) IntOffset(currentPos.x.roundToInt(), currentPos.y.roundToInt())
                else IntOffset((containerW - 160f).coerceAtLeast(0f).roundToInt(), marginPx.roundToInt())
            }
            .pointerInput(containerW, containerH, bubbleSize) {
                detectFloatingTapAndDrag(
                    onDragBy = { dx, dy ->
                        val p = pos ?: Offset.Zero
                        val nx = (p.x + dx).coerceIn(0f, (containerW - bubbleSize.width).coerceAtLeast(0f))
                        val ny = (p.y + dy).coerceIn(0f, (containerH - bubbleSize.height).coerceAtLeast(0f))
                        pos = Offset(nx, ny)
                    },
                    onDragEnd = { _ ->
                        val p = pos ?: return@detectFloatingTapAndDrag
                        val snapped = OverlayGeometry.snapBubblePosition(
                            x = p.x,
                            y = p.y,
                            bubbleW = bubbleSize.width.toFloat(),
                            bubbleH = bubbleSize.height.toFloat(),
                            containerW = containerW,
                            containerH = containerH,
                            edgeMargin = marginPx
                        )
                        pos = Offset(snapped.first, snapped.second)
                        if (containerW > 0f && containerH > 0f) {
                            prefs.edit()
                                .putFloat("bubble_fx", snapped.first / containerW)
                                .putFloat("bubble_fy", snapped.second / containerH)
                                .apply()
                        }
                    },
                    onClick = onClick
                )
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dotColor.copy(alpha = pulseAlpha), CircleShape)
            )
            Spacer(modifier = Modifier.size(7.dp))
            Text(
                text = stringResource(R.string.game_hud_open),
                color = OverlayOnDark,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ExpandedLogCard(
    session: GameSession,
    instanceName: String,
    logs: String,
    status: String,
    booting: Boolean,
    lastError: String?,
    containerW: Float,
    containerH: Float,
    maxWidthDp: Dp,
    maxHeightDp: Dp,
    prefs: SharedPreferences,
    onCollapse: () -> Unit,
    onShowKeyboard: () -> Unit,
    onHideKeyboard: () -> Unit,
    onForceQuitRequest: () -> Unit
) {
    val density = LocalDensity.current
    val clipboard = LocalClipboardManager.current
    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    var pos by remember { mutableStateOf<Offset?>(null) }
    var autoScroll by remember { mutableStateOf(true) }
    var copied by remember { mutableStateOf(false) }
    var headerDragging by remember { mutableStateOf(false) }
    var keyboardRequested by remember { mutableStateOf(false) }

    val cardMaxW = minOf(maxWidthDp * 0.60f, 560.dp).coerceAtLeast(minOf(270.dp, maxWidthDp))
    val cardMaxH = minOf(maxHeightDp * 0.68f, 330.dp).coerceAtLeast(minOf(170.dp, maxHeightDp))
    val cardW = if (cardSize.width > 0) cardSize.width.toFloat() else with(density) { cardMaxW.toPx() }
    val cardH = if (cardSize.height > 0) cardSize.height.toFloat() else with(density) { cardMaxH.toPx() }

    var lastContainerW by remember { mutableStateOf(-1f) }
    var lastContainerH by remember { mutableStateOf(-1f) }

    LaunchedEffect(containerW, containerH, cardSize, cardMaxW, cardMaxH) {
        if (containerW <= 0f || containerH <= 0f) return@LaunchedEffect
        val containerChanged = lastContainerW != containerW || lastContainerH != containerH
        lastContainerW = containerW
        lastContainerH = containerH
        if (pos == null) {
            val fx = prefs.getFloat("card_fx", -1f)
            val fy = prefs.getFloat("card_fy", -1f)
            val init = if (fx >= 0f && fy >= 0f) {
                OverlayGeometry.clampCardPosition(
                    fx * containerW, fy * containerH,
                    containerW, containerH, cardW, cardH
                )
            } else {
                OverlayGeometry.initialCardPosition(containerW, containerH, cardW, cardH)
            }
            pos = Offset(init.first, init.second)
        } else if (containerChanged || cardSize.width > 0) {
            val clamped = OverlayGeometry.clampCardPosition(pos!!.x, pos!!.y, containerW, containerH, cardW, cardH)
            pos = Offset(clamped.first, clamped.second)
        }
    }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    val curPos = pos ?: run {
        val init = OverlayGeometry.initialCardPosition(containerW, containerH, cardW, cardH)
        Offset(init.first, init.second)
    }
    val cardCenterY = curPos.y + cardH * 0.5f
    val inDropZone = OverlayGeometry.isInBottomCollapseZone(cardCenterY, containerH)
    val showDropFeedback = inDropZone && headerDragging

    Box(modifier = Modifier.fillMaxSize()) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = OverlayBg,
            tonalElevation = OverlayRenderPolicy.TONAL_ELEVATION_DP.dp,
            shadowElevation = OverlayRenderPolicy.SHADOW_ELEVATION_DP.dp,
            border = BorderStroke(if (inDropZone && headerDragging) 2.dp else 1.dp, if (inDropZone && headerDragging) OverlayAccent else Color(0x26FFFFFF)),
            modifier = Modifier
                .offset { IntOffset(curPos.x.roundToInt(), curPos.y.roundToInt()) }
                .width(cardMaxW)
                .height(cardMaxH)
                .onSizeChanged { cardSize = it }
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                // Header: drag handle (drag to move; release in bottom zone hides card to bubble)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .pointerInput(containerW, containerH, cardSize) {
                            val headerH = with(density) { 36.dp.toPx() }
                            detectFloatingTapAndDrag(
                                onDragStart = { headerDragging = true },
                                onDragBy = { dx, dy ->
                                    val p = pos ?: Offset(curPos.x, curPos.y)
                                    val nx = (p.x + dx).coerceIn(-cardW * 0.35f, (containerW - cardW * 0.65f).coerceAtLeast(0f))
                                    val ny = (p.y + dy).coerceIn(0f, (containerH - headerH).coerceAtLeast(0f))
                                    pos = Offset(nx, ny)
                                },
                                onDragEnd = { velocityY ->
                                    headerDragging = false
                                    val p = pos ?: return@detectFloatingTapAndDrag
                                    val centerY = p.y + cardH * 0.5f
                                    if (OverlayGeometry.shouldCollapseOnRelease(centerY, containerH, velocityY)) {
                                        onCollapse()
                                    } else {
                                        val clamped = OverlayGeometry.clampCardPosition(p.x, p.y, containerW, containerH, cardW, cardH)
                                        pos = Offset(clamped.first, clamped.second)
                                        if (containerW > 0f && containerH > 0f) {
                                            prefs.edit()
                                                .putFloat("card_fx", clamped.first / containerW)
                                                .putFloat("card_fy", clamped.second / containerH)
                                                .apply()
                                        }
                                    }
                                }
                            )
                        }
                ) {
                    Text("⋮⋮", color = OverlaySubtle, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.game_overlay_title),
                        color = OverlayOnDark,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    StatusTag(booting = booting, hasError = lastError != null)

                    Spacer(modifier = Modifier.weight(1f))

                    TextButton(
                        onClick = { autoScroll = !autoScroll },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.game_overlay_auto_scroll),
                            color = if (autoScroll) OverlayAccent else OverlaySubtle,
                            fontSize = 11.sp
                        )
                    }
                    TextButton(
                        onClick = {
                            val textToCopy = session.logs.value.ifBlank { logs }
                            clipboard.setText(AnnotatedString(textToCopy))
                            copied = true
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text(
                            text = if (copied) stringResource(R.string.game_overlay_copied) else stringResource(R.string.logs_copy_all),
                            color = if (copied) OverlayOk else OverlayAccent,
                            fontSize = 11.sp
                        )
                    }
                    TextButton(
                        onClick = onCollapse,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.game_overlay_collapse),
                            color = OverlayOnDark,
                            fontSize = 11.sp
                        )
                    }
                }

                if (booting && lastError == null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            color = OverlayAccent,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = status,
                            color = OverlaySubtle,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(5.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = OverlayAccent
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                } else {
                    Spacer(modifier = Modifier.height(4.dp))
                }

                if (lastError != null) {
                    Surface(
                        color = Color(0x2EFF5252),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = stringResource(R.string.game_hud_boot_failed),
                                color = OverlayErr,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = lastError,
                                color = Color(0xFFFFCCBC),
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                val scrollState = rememberScrollState()
                val displayLogs = remember(logs) {
                    if (logs.length > 60_000) "…\n" + logs.takeLast(60_000) else logs
                }
                LaunchedEffect(displayLogs, autoScroll) {
                    if (autoScroll) scrollState.scrollTo(scrollState.maxValue)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(OverlayInnerBg, RoundedCornerShape(10.dp))
                ) {
                    Text(
                        text = displayLogs.ifBlank { stringResource(R.string.loading) },
                        color = Color(0xFFD5DCE8),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .padding(8.dp)
                    )
                }

                Spacer(modifier = Modifier.height(7.dp))

                if (lastError != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        Button(
                            elevation = zeroButtonElevation(),
                            onClick = {
                                clipboard.setText(AnnotatedString(session.buildDiagnosticReport(instanceName)))
                                copied = true
                            },
                            modifier = Modifier.height(32.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) { Text(stringResource(R.string.game_overlay_copy_diagnostics), fontSize = 11.sp) }

                        OutlinedButton(
                            onClick = { session.forceStopProcess() },
                            modifier = Modifier.height(32.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) { Text(stringResource(R.string.game_hud_back_launcher), fontSize = 11.sp, color = OverlayOnDark) }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        Button(
                            elevation = zeroButtonElevation(),
                            onClick = onCollapse,
                            modifier = Modifier.height(32.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) { Text(stringResource(R.string.game_hud_resume), fontSize = 11.sp) }

                        OutlinedButton(
                            onClick = {
                                if (keyboardRequested) {
                                    onHideKeyboard()
                                    keyboardRequested = false
                                } else {
                                    onShowKeyboard()
                                    keyboardRequested = true
                                }
                            },
                            modifier = Modifier.height(32.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) { Text(stringResource(R.string.game_overlay_soft_keyboard), fontSize = 11.sp, color = OverlayOnDark) }

                        OutlinedButton(
                            onClick = {
                                onCollapse()
                                session.requestGracefulQuit()
                            },
                            modifier = Modifier.height(32.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) { Text(stringResource(R.string.game_overlay_quit_short), fontSize = 11.sp, color = OverlayOnDark) }

                        OutlinedButton(
                            onClick = onForceQuitRequest,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = OverlayErr),
                            border = BorderStroke(1.dp, Color(0x55FF8A80)),
                            modifier = Modifier.height(32.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) { Text(stringResource(R.string.game_overlay_force_short), fontSize = 11.sp) }
                    }
                }
            }
        }

        if (showDropFeedback) {
            Surface(
                color = Color(0xE61E3560),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, Color(0x6682B1FF)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
            ) {
                Text(
                    text = stringResource(R.string.game_overlay_drop_to_collapse),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
                )
            }
        }
    }
}

@Composable
private fun StatusTag(booting: Boolean, hasError: Boolean) {
    val text = when {
        hasError -> stringResource(R.string.game_overlay_error_tag)
        booting -> stringResource(R.string.game_overlay_booting_tag)
        else -> stringResource(R.string.game_overlay_running)
    }
    val color = when {
        hasError -> OverlayErr
        booting -> OverlayAccent
        else -> OverlayOk
    }
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(text = text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * Unified tap-or-drag gesture handler that never competes with itself:
 * - Movement below touchSlop followed by release fires [onClick] (when provided).
 * - Movement beyond touchSlop enters drag mode, consumes moves and reports deltas;
 *   release reports a smoothed vertical fling velocity in px/s.
 */
private suspend fun PointerInputScope.detectFloatingTapAndDrag(
    onDragStart: () -> Unit = {},
    onDragBy: (dx: Float, dy: Float) -> Unit,
    onDragEnd: (velocityY: Float) -> Unit = {},
    onClick: (() -> Unit)? = null
) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val pointerId = down.id
        var dragging = false
        var totalDx = 0f
        var totalDy = 0f
        val samples = ArrayDeque<Pair<Long, Float>>()

        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == pointerId }
                ?: event.changes.firstOrNull()
                ?: break
            if (!change.pressed) break

            val dx = change.position.x - change.previousPosition.x
            val dy = change.position.y - change.previousPosition.y

            if (!dragging) {
                totalDx += dx
                totalDy += dy
                if (sqrt(totalDx * totalDx + totalDy * totalDy) > touchSlop) {
                    dragging = true
                    onDragStart()
                    onDragBy(totalDx, totalDy)
                    change.consume()
                    samples.clear()
                    samples.addLast(change.uptimeMillis to change.position.y)
                }
            } else {
                onDragBy(dx, dy)
                change.consume()
                samples.addLast(change.uptimeMillis to change.position.y)
                while (samples.size > 2 && change.uptimeMillis - samples.first().first > 100L) {
                    samples.removeFirst()
                }
            }
        }

        if (dragging) {
            var velocityY = 0f
            if (samples.size >= 2) {
                val dtMs = samples.last().first - samples.first().first
                if (dtMs > 8L) {
                    velocityY = ((samples.last().second - samples.first().second) / dtMs) * 1000f
                }
            }
            onDragEnd(velocityY)
        } else {
            onClick?.invoke()
        }
    }
}
