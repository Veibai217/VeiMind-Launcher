package io.github.veibai.vml.ui.notify

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import io.github.veibai.vml.core.prefs.VmlMotionSpec
import io.github.veibai.vml.ui.theme.LocalVmlVisual
import io.github.veibai.vml.ui.theme.vmlGlassDecoration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import io.github.veibai.vml.R
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Top-right custom notification cards (non-download notifications, NO Toast).
 *
 * Behavior:
 * - Slides out from top-right corner.
 * - Bottom progress bar fills over ~2 seconds; once full the card retracts.
 * - Clicking the card expands it to show the full message and pauses the countdown so
 *   the user can actually read/copy long error details; collapsing resumes countdown.
 */
@Composable
fun NoticeHost(modifier: Modifier = Modifier) {
    val notices by UiNotifier.notices.collectAsState()
    val insets = WindowInsets.displayCutout.union(WindowInsets.safeDrawing)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(insets)
            .padding(top = 12.dp, end = 14.dp),
        contentAlignment = Alignment.TopEnd
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (notice in notices) {
                NoticeCardItem(key = notice.id, notice = notice)
            }
        }
    }
}

@Composable
private fun NoticeCardItem(key: Long, notice: AppNotice) {
    var visible by remember(notice.id) { mutableStateOf(true) }
    var expanded by remember(notice.id) { mutableStateOf(false) }
    var progress by remember(notice.id) { mutableFloatStateOf(0f) }
    val clipboard = LocalClipboardManager.current

    // Frame-driven progress bar: 0 -> 100% over durationMs when not expanded
    LaunchedEffect(notice.id, visible, expanded) {
        if (!visible || expanded) return@LaunchedEffect
        var lastFrame = 0L
        while (visible && progress < 1f) {
            val frame = withFrameMillis { it }
            if (lastFrame == 0L) lastFrame = frame
            val dt = (frame - lastFrame).coerceIn(0L, 120L)
            lastFrame = frame
            progress = (progress + dt.toFloat() / notice.durationMs.toFloat()).coerceAtMost(1f)
            if (progress >= 1f) {
                visible = false
            }
        }
    }

    LaunchedEffect(visible) {
        if (!visible) {
            delay(260) // allow exit transition to complete before removing from list
            UiNotifier.dismiss(notice.id)
        }
    }

    val levelColor = when (notice.level) {
        NoticeLevel.INFO -> MaterialTheme.colorScheme.primary
        NoticeLevel.SUCCESS -> Color(0xFF2E9E5B)
        NoticeLevel.WARNING -> Color(0xFFD98B00)
        NoticeLevel.ERROR -> MaterialTheme.colorScheme.error
    }

    val levelIcon = when (notice.level) {
        NoticeLevel.INFO -> Icons.Default.Info
        NoticeLevel.SUCCESS -> Icons.Default.CheckCircle
        NoticeLevel.WARNING -> Icons.Default.Warning
        NoticeLevel.ERROR -> Icons.Default.Close
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(
            animationSpec = spring(dampingRatio = VmlMotionSpec.INTERACTIVE_DAMPING, stiffness = 460f),
            initialOffsetX = { fullWidth -> fullWidth / 2 }
        ) + fadeIn(animationSpec = spring(dampingRatio = 1f, stiffness = 500f)),
        exit = slideOutHorizontally(
            animationSpec = spring(dampingRatio = 0.9f, stiffness = 500f),
            targetOffsetX = { fullWidth -> fullWidth }
        ) + fadeOut(animationSpec = tween(160))
    ) {
        val visual = LocalVmlVisual.current
        val shape = RoundedCornerShape(if (visual.iosStyle || visual.legacyMaterial) visual.cardCornerDp else 20.dp)
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            shadowElevation = if (visual.hasTranslucency) 0.dp else 8.dp,
            border = if (visual.hasTranslucency) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier
                .widthIn(min = 270.dp, max = if (expanded) 460.dp else 320.dp)
                .animateContentSize(animationSpec = spring(dampingRatio = VmlMotionSpec.STANDARD_DAMPING, stiffness = VmlMotionSpec.STANDARD_STIFFNESS))
                .vmlGlassDecoration(shape)
        ) {
            Column(
                modifier = Modifier
                    .clip(shape)
                    .clickable { expanded = !expanded }
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = if (notice.message.isBlank()) 10.dp else 12.dp, end = 8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = levelIcon,
                        contentDescription = null,
                        tint = levelColor,
                        modifier = Modifier.size(22.dp).padding(top = 1.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = notice.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = if (expanded) 4 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (notice.message.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = notice.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (expanded) 30 else 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (expanded && notice.message.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row {
                                TextButton(onClick = {
                                    clipboard.setText(AnnotatedString(notice.title + (if (notice.message.isNotBlank()) "\n" + notice.message else "")))
                                    UiNotifier.success("Copied", durationMs = 1400)
                                }) {
                                    Text(stringResource(R.string.copy))
                                }
                                TextButton(onClick = { visible = false }) {
                                    Text(stringResource(R.string.close))
                                }
                            }
                        }
                    }
                    IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (expanded) stringResource(R.string.collapse) else stringResource(R.string.expand),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Countdown progress bar at the bottom of the notification card
                Box(modifier = Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .height(4.dp)
                            .background(levelColor)
                    )
                }
            }
        }
    }
}
