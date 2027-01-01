package io.github.veibai.vml.ui.island

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import io.github.veibai.vml.core.prefs.VmlMotionSpec
import io.github.veibai.vml.ui.theme.LocalVmlVisual
import io.github.veibai.vml.ui.theme.vmlGlassDecoration
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.download.DownloadManager
import io.github.veibai.vml.download.DownloadStatus
import io.github.veibai.vml.download.DownloadTask
import kotlinx.coroutines.delay

/**
 * Dynamic Island ("灵动岛") style floating download notification host.
 *
 * Renders a floating capsule at top-center (just below camera cutout) while downloads
 * run. Tap to expand into a task list with individual progress bars and controls.
 */
@Composable
fun DownloadIslandHost(
    downloadManager: DownloadManager,
    modifier: Modifier = Modifier
) {
    val allTasks by downloadManager.tasks.collectAsState()
    var tick by remember { mutableStateOf(0L) }

    // Periodic tick so recently finished tasks disappear smoothly from island after 3.5s
    val hasFinished = allTasks.any { !it.isActive }
    LaunchedEffect(hasFinished) {
        if (hasFinished) {
            while (true) {
                delay(700)
                tick = System.currentTimeMillis()
                val recent = allTasks.any { !it.isActive && System.currentTimeMillis() - it.finishedAt < 3500L }
                if (!recent) break
            }
        }
    }
    tick.let { _ -> } // read tick to recompose

    val now = System.currentTimeMillis()
    val visibleTasks = allTasks.filter { it.isActive || (now - it.finishedAt) < 3500L }.take(10)

    var expanded by remember { mutableStateOf(false) }
    val activeCount = visibleTasks.count { it.isActive }

    // Auto-collapse shortly after all tasks finish
    LaunchedEffect(activeCount) {
        if (activeCount == 0 && expanded) {
            delay(2000)
            expanded = false
        }
    }

    if (visibleTasks.isEmpty()) return

    val insets = WindowInsets.displayCutout.union(WindowInsets.statusBars)
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val expandedWidth = (screenWidth - 96.dp).coerceIn(320.dp, 620.dp)

    val visual = LocalVmlVisual.current
    val capsuleColor = if (visual.hasTranslucency) Color(0xB814161E) else Color(0xF214151A)
    val onCapsule = Color(0xFFF2F4F8)
    val mutedOnCapsule = Color(0xFFB4BAC8)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(insets)
            .padding(top = 6.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        val islandShape = RoundedCornerShape(if (expanded) visual.sheetCornerDp else 50.dp)
        Surface(
            shape = islandShape,
            color = capsuleColor,
            shadowElevation = if (visual.hasTranslucency) 0.dp else 12.dp,
            tonalElevation = 0.dp,
            modifier = Modifier
                .then(if (expanded) Modifier.width(expandedWidth) else Modifier.widthIn(min = 210.dp, max = 440.dp))
                .animateContentSize(animationSpec = spring(dampingRatio = VmlMotionSpec.INTERACTIVE_DAMPING, stiffness = 420f))
                .vmlGlassDecoration(islandShape)
        ) {
            if (!expanded) {
                val primary = visibleTasks.firstOrNull { it.status == DownloadStatus.RUNNING }
                    ?: visibleTasks.first()
                val others = (visibleTasks.size - 1).coerceAtLeast(0)

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50.dp))
                        .clickable { expanded = true }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (primary.isActive && primary.status != DownloadStatus.POST_PROCESSING && primary.totalBytes > 0L) {
                        CircularProgressIndicator(
                            progress = { primary.fraction.coerceIn(0f, 1f) },
                            color = Color(0xFF82B1FF),
                            trackColor = Color(0x33FFFFFF),
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(28.dp)
                        )
                    } else if (primary.isActive) {
                        CircularProgressIndicator(
                            color = Color(0xFF82B1FF),
                            strokeWidth = 3.dp,
                            modifier = Modifier.size(28.dp)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .background(
                                    if (primary.status == DownloadStatus.COMPLETED) Color(0xFF43A047) else Color(0xFFE53935),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (primary.status == DownloadStatus.COMPLETED) "✓" else "!",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f, fill = false)) {
                        Text(
                            text = primary.title,
                            color = onCapsule,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val detail = when {
                            primary.status == DownloadStatus.FAILED -> (primary.errorMessage ?: "Failed").take(36)
                            primary.status == DownloadStatus.COMPLETED -> stringResource(R.string.notif_download_done, "")
                            primary.status == DownloadStatus.POST_PROCESSING -> stringResource(R.string.loading)
                            primary.status == DownloadStatus.QUEUED -> "Queued"
                            else -> {
                                val pct = if (primary.totalBytes > 0) "${(primary.fraction * 100).toInt()}%" else "..."
                                "$pct • ${VersionUtil.formatBytes(primary.bytesPerSecond)}/s"
                            }
                        }
                        Text(
                            text = detail,
                            color = mutedOnCapsule,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (others > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = Color(0xFF2A2D36),
                            shape = CircleShape,
                            modifier = Modifier.size(22.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("+$others", color = onCapsule, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.notif_downloads_active, activeCount),
                            color = onCapsule,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (allTasks.any { !it.isActive }) {
                            IconButton(onClick = { downloadManager.dismissFinished() }, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.clear),
                                    tint = mutedOnCapsule,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(onClick = { expanded = false }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = stringResource(R.string.collapse),
                                tint = onCapsule,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.heightIn(0.dp, 8.dp))

                    LazyColumn(
                        modifier = Modifier.heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(visibleTasks, key = { it.id }) { task ->
                            IslandTaskRow(
                                task = task,
                                onCancel = { downloadManager.cancel(task.id) },
                                onRetry = { downloadManager.retry(task.id) },
                                onDismiss = { downloadManager.dismissTask(task.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IslandTaskRow(
    task: DownloadTask,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val onCapsule = Color(0xFFF2F4F8)
    val muted = Color(0xFFB4BAC8)
    val accent = when (task.status) {
        DownloadStatus.COMPLETED -> Color(0xFF66BB6A)
        DownloadStatus.FAILED -> Color(0xFFEF5350)
        else -> Color(0xFF82B1FF)
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    color = onCapsule,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val info = when (task.status) {
                    DownloadStatus.RUNNING -> {
                        val sizeStr = "${VersionUtil.formatBytes(task.downloadedBytes)} / ${
                            if (task.totalBytes > 0) VersionUtil.formatBytes(task.totalBytes) else "?"
                        }"
                        "$sizeStr  •  ${VersionUtil.formatBytes(task.bytesPerSecond)}/s"
                    }
                    DownloadStatus.POST_PROCESSING -> if (task.stageText.isNotBlank()) task.stageText else stringResource(R.string.loading)
                    DownloadStatus.QUEUED -> stringResource(R.string.loading)
                    DownloadStatus.COMPLETED -> stringResource(R.string.downloaded)
                    DownloadStatus.CANCELLED -> stringResource(R.string.cancel)
                    DownloadStatus.FAILED -> task.errorMessage ?: stringResource(R.string.operation_failed, "")
                }
                Text(text = info, color = muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            when (task.status) {
                DownloadStatus.QUEUED, DownloadStatus.RUNNING -> {
                    IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel), tint = onCapsule, modifier = Modifier.size(18.dp))
                    }
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                    IconButton(onClick = onRetry, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.retry), tint = onCapsule, modifier = Modifier.size(18.dp))
                    }
                }
                else -> Unit
            }
        }

        if (task.status == DownloadStatus.RUNNING || task.status == DownloadStatus.POST_PROCESSING) {
            Spacer(modifier = Modifier.heightIn(0.dp, 6.dp))
            if (task.totalBytes > 0 && task.status == DownloadStatus.RUNNING) {
                LinearProgressIndicator(
                    progress = { task.fraction.coerceIn(0f, 1f) },
                    color = accent,
                    trackColor = Color(0x26FFFFFF),
                    modifier = Modifier.fillMaxWidth().heightIn(0.dp, 4.dp)
                )
            } else {
                LinearProgressIndicator(
                    color = accent,
                    trackColor = Color(0x26FFFFFF),
                    modifier = Modifier.fillMaxWidth().heightIn(0.dp, 4.dp)
                )
            }
        }
    }
}
