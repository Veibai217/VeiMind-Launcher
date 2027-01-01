@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import io.github.veibai.vml.ui.theme.VmlSwitch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.data.model.GameInstance
import io.github.veibai.vml.download.DownloadKind
import io.github.veibai.vml.ui.LauncherPage
import io.github.veibai.vml.ui.common.EmptyState
import io.github.veibai.vml.ui.common.SectionCard
import io.github.veibai.vml.ui.vm.LauncherViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LaunchScreen(
    vm: LauncherViewModel,
    onNavigate: (LauncherPage) -> Unit
) {
    val context = LocalContext.current
    val instances by vm.instances.collectAsState()
    val settings by vm.settings.collectAsState()
    val env by vm.runtimeEnv.collectAsState()
    val tasks by vm.downloadTasks.collectAsState()

    var selectedId by remember(settings.selectedInstanceId, instances.size) {
        mutableStateOf(
            settings.selectedInstanceId?.takeIf { id -> instances.any { it.id == id } }
                ?: instances.firstOrNull()?.id
        )
    }
    val selected = instances.firstOrNull { it.id == selectedId }

    val importJarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importLocalJarFromUri(uri)
    }

    val runtimeTask = tasks.firstOrNull { it.kind == DownloadKind.RUNTIME && it.isActive }
    val hasAnyRuntime = env.runtimes.values.any { it.installed }

    if (instances.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(
                    title = stringResource(R.string.launch_no_versions),
                    subtitle = stringResource(R.string.launch_no_versions_desc),
                    actionLabel = stringResource(R.string.home_go_download),
                    onAction = { onNavigate(LauncherPage.VERSIONS) }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { importJarLauncher.launch(arrayOf("*/*")) }) {
                        Text(stringResource(R.string.launch_pick_version))
                    }
                    OutlinedButton(onClick = { onNavigate(LauncherPage.ENV) }) {
                        Text(stringResource(R.string.home_env_manage))
                    }
                }
            }
        }
        return
    }

    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Left pane: version selection list
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxHeight().width(280.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.launch_select_instance) + " (${instances.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onNavigate(LauncherPage.VERSIONS) }) {
                        Text(stringResource(R.string.versions_title), style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(instances, key = { it.id }) { inst ->
                        val isSelected = inst.id == selected?.id
                        val jarExists = inst.jarFile(context).isFile
                        OutlinedCard(
                            onClick = {
                                selectedId = inst.id
                                vm.instanceRepo.selectInstance(inst.id)
                            },
                            colors = CardDefaults.outlinedCardColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = inst.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${inst.tagName} • " + (if (jarExists) stringResource(R.string.enabled) else "JAR missing"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { importJarLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.launch_pick_version))
                }
            }
        }

        // Right pane: selected instance launch configuration
        val current = selected
        if (current != null) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Environment banner when missing
                if (!hasAnyRuntime) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.launch_env_not_ready),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (runtimeTask != null) {
                                    Text(
                                        text = runtimeTask.title + " • " + if (runtimeTask.totalBytes > 0) "${(runtimeTask.fraction * 100).toInt()}%" else stringResource(R.string.loading),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                            Button(onClick = { vm.installDefaultRuntime() }, enabled = runtimeTask == null) {
                                Text(stringResource(R.string.launch_install_env_first))
                            }
                        }
                    }
                }

                SectionCard(
                    title = current.displayName,
                    subtitle = "${current.tagName}  •  JRE ${current.javaVersion}"
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        val timeText = if (current.lastPlayedAt > 0) {
                            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(current.lastPlayedAt))
                        } else stringResource(R.string.launch_never_played)
                        Text(
                            text = stringResource(R.string.launch_last_played, timeText),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = stringResource(R.string.launch_play_time, VersionUtil.formatDuration(current.playTimeSeconds)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    // RAM chips
                    Text(stringResource(R.string.launch_ram), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        val ramOptions = listOf(0 to context.getString(R.string.all), 512 to "512M", 1024 to "1G", 1536 to "1.5G", 2048 to "2G", 3072 to "3G", 4096 to "4G")
                        for ((value, label) in ramOptions) {
                            val labelText = if (value == 0) context.getString(R.string.set_theme_system) else label
                            FilterChip(
                                selected = current.ramMb == value,
                                onClick = { vm.instanceRepo.updateInstance(current.id) { it.copy(ramMb = value) } },
                                label = { Text(labelText, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    val effectiveRam = if (current.ramMb in 256..8192) current.ramMb else settings.defaultRamMb
                    if (effectiveRam >= 2048) {
                        Text(
                            text = stringResource(R.string.launch_ram_high_warning),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    } else {
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Button(
                        onClick = { vm.launchInstance(current, onNeedEnv = { onNavigate(LauncherPage.ENV) }) },
                        modifier = Modifier.fillMaxWidth().height(58.dp),
                        shape = RoundedCornerShape(18.dp),
                        enabled = current.jarFile(context).isFile
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(26.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.launch_start) + "  (${effectiveRam} MB)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                SectionCard(title = stringResource(R.string.launch_advanced)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.launch_audio), style = MaterialTheme.typography.bodyMedium)
                        }
                        VmlSwitch(
                            checked = !current.disableAudio,
                            onCheckedChange = { enabled -> vm.instanceRepo.updateInstance(current.id) { it.copy(disableAudio = !enabled) } }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.launch_mobile_ui), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(R.string.launch_mobile_ui_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        VmlSwitch(
                            checked = current.useMobileUi,
                            onCheckedChange = { v -> vm.instanceRepo.updateInstance(current.id) { it.copy(useMobileUi = v) } }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    var gameArgsInput by remember(current.id, current.gameArgs) { mutableStateOf(current.gameArgs) }
                    var jvmArgsInput by remember(current.id, current.jvmArgs) { mutableStateOf(current.jvmArgs) }

                    LaunchedEffect(gameArgsInput) {
                        if (gameArgsInput != current.gameArgs) {
                            delay(500)
                            vm.instanceRepo.updateInstance(current.id) { it.copy(gameArgs = gameArgsInput) }
                        }
                    }
                    LaunchedEffect(jvmArgsInput) {
                        if (jvmArgsInput != current.jvmArgs) {
                            delay(500)
                            vm.instanceRepo.updateInstance(current.id) { it.copy(jvmArgs = jvmArgsInput) }
                        }
                    }

                    OutlinedTextField(
                        value = gameArgsInput,
                        onValueChange = { gameArgsInput = it },
                        label = { Text(stringResource(R.string.launch_game_args)) },
                        placeholder = { Text(stringResource(R.string.launch_custom_args_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = jvmArgsInput,
                        onValueChange = { jvmArgsInput = it },
                        label = { Text(stringResource(R.string.launch_jvm_args)) },
                        placeholder = { Text(stringResource(R.string.launch_custom_args_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.launch_custom_java_warn),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
