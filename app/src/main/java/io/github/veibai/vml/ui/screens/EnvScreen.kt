@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.veibai.vml.R
import io.github.veibai.vml.core.net.NetworkProfile
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.download.DownloadKind
import io.github.veibai.vml.ui.common.SectionCard
import io.github.veibai.vml.ui.notify.UiNotifier
import io.github.veibai.vml.ui.vm.LauncherViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun EnvScreen(vm: LauncherViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsState()
    val env by vm.runtimeEnv.collectAsState()
    val tasks by vm.downloadTasks.collectAsState()
    val probe by vm.mirrorProbe.collectAsState()

    var prefixInput by remember(settings.customMirrorPrefix) { mutableStateOf(settings.customMirrorPrefix) }
    var probing by remember { mutableStateOf(false) }
    var importingRuntime by remember { mutableStateOf(false) }
    var removeRuntimeTarget by remember { mutableStateOf<Int?>(null) }

    val activeRuntimeTasks = tasks.filter { it.kind == DownloadKind.RUNTIME && it.isActive }

    val importJreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                importingRuntime = true
                try {
                    val rawName = io.github.veibai.vml.data.InstanceFileService.queryDisplayName(context, uri) ?: "jre.zip"
                    val ext = when {
                        rawName.endsWith(".tar.xz", true) -> ".tar.xz"
                        rawName.endsWith(".tar.gz", true) -> ".tar.gz"
                        rawName.endsWith(".xz", true) -> ".xz"
                        else -> ".zip"
                    }
                    val localFile = withContext(Dispatchers.IO) {
                        val f = File(context.cacheDir, "imported_jre_${System.currentTimeMillis()}$ext")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            f.outputStream().use { out -> input.copyTo(out) }
                        } ?: throw IllegalStateException("Cannot read selected file")
                        f
                    }
                    val res = vm.runtimeManager.importLocalRuntimeArchive(settings.defaultJavaVersion, localFile)
                    localFile.delete()
                    if (res.isFailure) {
                        UiNotifier.error(
                            context.getString(R.string.runtime_install_failed, res.exceptionOrNull()?.message ?: "")
                        )
                    }
                } catch (t: Throwable) {
                    UiNotifier.error(context.getString(R.string.runtime_install_failed, t.message ?: ""))
                } finally {
                    importingRuntime = false
                }
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Left column: Java runtimes
        Column(modifier = Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard(title = stringResource(R.string.env_java_runtimes), subtitle = stringResource(R.string.set_java_version_desc)) {
                for (jv in RuntimeManagerVersions.ordered) {
                    val info = env.runtimes[jv]
                    val installed = info?.installed == true
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (installed) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = if (installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("OpenJDK $jv", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Spacer(modifier = Modifier.width(8.dp))
                                FilterChip(
                                    selected = settings.defaultJavaVersion == jv,
                                    onClick = { vm.settingsStore.update { it.copy(defaultJavaVersion = jv) } },
                                    label = { Text(stringResource(R.string.common_default_label), style = MaterialTheme.typography.labelSmall) }
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                OutlinedButton(
                                    onClick = { vm.runtimeManager.installRuntime(jv) },
                                    enabled = activeRuntimeTasks.none { it.title.contains("OpenJDK $jv") },
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        stringResource(if (installed) R.string.env_reinstall_jre else R.string.env_install_jre),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                if (installed) {
                                    TextButton(onClick = { removeRuntimeTarget = jv }) {
                                        Text(stringResource(R.string.env_remove_jre), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                            Text(
                                text = if (installed) "${stringResource(R.string.env_jre_installed)} • ${VersionUtil.formatBytes(info!!.sizeBytes)}" else stringResource(R.string.env_jre_not_installed),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (installed) {
                                Text(
                                    text = info!!.jreHomePath,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (activeRuntimeTasks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    for (task in activeRuntimeTasks) {
                        Text("${task.title} • ${if (task.totalBytes > 0) "${(task.fraction * 100).toInt()}%" else stringResource(R.string.loading)} ${task.stageText}", style = MaterialTheme.typography.labelSmall)
                        Spacer(modifier = Modifier.height(3.dp))
                        if (task.totalBytes > 0 && task.status == io.github.veibai.vml.download.DownloadStatus.RUNNING) {
                            LinearProgressIndicator(progress = { task.fraction }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { vm.installDefaultRuntime() }) {
                        Text(stringResource(R.string.env_auto_install_missing))
                    }
                    OutlinedButton(onClick = { importJreLauncher.launch(arrayOf("*/*")) }, enabled = !importingRuntime) {
                        if (importingRuntime) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(stringResource(R.string.env_import_jre), maxLines = 1)
                    }
                }
            }
        }

        // Right column: bridge status + mirror acceleration settings
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard(title = stringResource(R.string.env_bridge_components)) {
                val bridge = env.bridge
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (bridge?.nativeLibsOk == true && bridge.bridgeJarReady) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (bridge?.nativeLibsOk == true && bridge.bridgeJarReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (bridge?.nativeLibsOk == true && bridge.bridgeJarReady) stringResource(R.string.env_bridge_ok)
                        else stringResource(R.string.env_bridge_missing, bridge?.missingLibs?.joinToString() ?: "bridge.jar"),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(stringResource(R.string.env_bridge_bundled_tip), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(8.dp))
                Text(stringResource(R.string.env_abi_info) + ": " + Build.SUPPORTED_ABIS.joinToString(), style = MaterialTheme.typography.labelMedium)
                Text(stringResource(R.string.env_storage_free) + ": " + VersionUtil.formatBytes(context.filesDir.usableSpace), style = MaterialTheme.typography.labelMedium)
            }

            SectionCard(title = stringResource(R.string.env_mirror_mode)) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val modes = listOf(
                        "auto" to stringResource(R.string.env_mirror_auto),
                        "direct" to stringResource(R.string.env_mirror_direct),
                        "ghproxy" to stringResource(R.string.env_mirror_ghproxy),
                        "custom" to stringResource(R.string.env_mirror_custom)
                    )
                    for ((id, label) in modes) {
                        FilterChip(
                            selected = settings.mirrorMode == id,
                            onClick = { vm.setMirrorMode(id) },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                if (settings.mirrorMode == "custom") {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = prefixInput,
                        onValueChange = { prefixInput = it },
                        label = { Text(stringResource(R.string.env_mirror_custom_prefix)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Button(onClick = { vm.setMirrorMode("custom", prefixInput.trim()) }) {
                        Text(stringResource(R.string.apply))
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(stringResource(R.string.env_network_status), style = MaterialTheme.typography.labelLarge)
                Text(
                    text = when (probe.profile) {
                        NetworkProfile.DIRECT_FAST -> stringResource(R.string.env_net_direct_fast)
                        NetworkProfile.CN_MIRROR_RECOMMENDED -> stringResource(R.string.env_net_cn_slow)
                        else -> stringResource(R.string.env_net_offline)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "GitHub: ${if (probe.githubRttMs > 0) "${probe.githubRttMs}ms" else "-"}  •  Proxy: ${if (probe.proxyRttMs > 0) "${probe.proxyRttMs}ms" else "-"}  •  CN: ${if (probe.domesticRttMs > 0) "${probe.domesticRttMs}ms" else "-"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(onClick = {
                    if (!probing) {
                        probing = true
                        scope.launch {
                            try { vm.mirrorManager.probeNetwork() } finally { probing = false }
                        }
                    }
                }, enabled = !probing) {
                    if (probing) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(stringResource(if (probing) R.string.env_mirror_detecting else R.string.env_mirror_detect), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }

    removeRuntimeTarget?.let { jv ->
        AlertDialog(
            onDismissRequest = { removeRuntimeTarget = null },
            title = { Text(stringResource(R.string.env_remove_jre)) },
            text = { Text(stringResource(R.string.env_uninstall_confirm) + "\nOpenJDK $jv") },
            confirmButton = {
                Button(onClick = {
                    removeRuntimeTarget = null
                    scope.launch { vm.runtimeManager.removeRuntime(jv) }
                }) { Text(stringResource(R.string.env_remove_jre)) }
            },
            dismissButton = {
                TextButton(onClick = { removeRuntimeTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

private object RuntimeManagerVersions {
    val ordered = listOf(17, 21, 25)
}
