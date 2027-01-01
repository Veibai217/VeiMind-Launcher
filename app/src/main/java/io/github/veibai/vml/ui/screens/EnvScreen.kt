@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.veibai.vml.R
import io.github.veibai.vml.core.net.NetworkProfile
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.download.DownloadKind
import io.github.veibai.vml.ui.common.CompactActionButton
import io.github.veibai.vml.ui.common.SectionCard
import io.github.veibai.vml.ui.notify.UiNotifier

import io.github.veibai.vml.ui.theme.LocalVmlVisual
import io.github.veibai.vml.ui.theme.vmlBouncyClickable
import io.github.veibai.vml.ui.vm.LauncherViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fixed-metric buttons ensure strict vertical alignment across rows.
 */
@Composable
private fun FixedEnvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    height: Int = 30,
    fontSize: Float = 11.5f
) {
    val container = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        primary -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fg = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        primary -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = modifier.height(height.dp),
        shape = RoundedCornerShape(9.dp),
        color = container
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .vmlBouncyClickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                fontSize = fontSize.sp,
                fontWeight = FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FixedEnvPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Int = 30
) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = modifier.height(height.dp),
        shape = RoundedCornerShape(9.dp),
        color = bg
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .vmlBouncyClickable(enabled = true, onClick = onClick)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun EnvScreen(vm: LauncherViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsState()
    val env by vm.runtimeEnv.collectAsState()
    val probe by vm.mirrorProbe.collectAsState()
    val tasks by vm.downloadTasks.collectAsState()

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
                    }.let { e -> if (e.startsWith(".")) e else ".$e" }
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
                        UiNotifier.error(context.getString(R.string.runtime_install_failed, res.exceptionOrNull()?.message ?: ""))
                    }
                } catch (t: Throwable) {
                    UiNotifier.error(context.getString(R.string.runtime_install_failed, t.message ?: ""))
                } finally {
                    importingRuntime = false
                }
            }
        }
    }

    val visual = LocalVmlVisual.current
    val itemShape = RoundedCornerShape(if (visual.iosStyle || visual.legacyMaterial) 12.dp else 14.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            // ================= LEFT: Java Runtimes (strict aligned rows) =================
            SectionCard(
                modifier = Modifier.weight(1.08f),
                title = stringResource(R.string.env_java_runtimes),
                subtitle = stringResource(R.string.set_java_version_desc)
            ) {
                for (jv in listOf(17, 21, 25)) {
                    val info = env.runtimes[jv]
                    val installed = info?.installed == true
                    val isDefault = settings.defaultJavaVersion == jv
                    val busy = activeRuntimeTasks.any { it.title.contains("OpenJDK $jv") }

                    Surface(
                        shape = itemShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (visual.hasTranslucency) 0.55f else 1f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .height(84.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Row 1: Icon + title (fixed width) + 3 fixed-width buttons aligned in columns
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    imageVector = if (installed) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = if (installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "OpenJDK $jv",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.width(78.dp),
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                FixedEnvPill(
                                    text = stringResource(if (isDefault) R.string.env_default_short else R.string.env_set_default_short),
                                    selected = isDefault,
                                    onClick = { vm.settingsStore.update { it.copy(defaultJavaVersion = jv) } },
                                    modifier = Modifier.width(66.dp),
                                    height = 28
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                FixedEnvButton(
                                    text = stringResource(if (installed) R.string.env_reinstall_short else R.string.env_install_short),
                                    onClick = { vm.runtimeManager.installRuntime(jv) },
                                    primary = true,
                                    enabled = !busy,
                                    modifier = Modifier.width(64.dp),
                                    height = 28,
                                    fontSize = 11.5f
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                FixedEnvButton(
                                    text = stringResource(R.string.env_remove_short),
                                    onClick = { removeRuntimeTarget = jv },
                                    primary = false,
                                    enabled = installed,
                                    modifier = Modifier.width(52.dp),
                                    height = 28,
                                    fontSize = 11.5f
                                )
                            }
                            // Row 2: size/status (always present, fixed 1-line height)
                            Text(
                                text = if (installed) {
                                    "${stringResource(R.string.env_jre_installed)} • ${VersionUtil.formatBytes(info!!.sizeBytes)}"
                                } else stringResource(R.string.env_jre_not_installed),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                            // Row 3: path (always present to keep identical card heights)
                            Text(
                                text = if (installed) info!!.jreHomePath else "Java $jv — " + stringResource(R.string.env_jre_not_installed),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Active download progress section
                if (activeRuntimeTasks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    for (task in activeRuntimeTasks) {
                        Text(
                            "${task.title} • ${if (task.totalBytes > 0) "${(task.fraction * 100).toInt()}%" else stringResource(R.string.loading)} ${task.stageText}",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        if (task.totalBytes > 0 && task.status == io.github.veibai.vml.download.DownloadStatus.RUNNING) {
                            LinearProgressIndicator(progress = { task.fraction }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FixedEnvButton(
                        text = stringResource(R.string.env_auto_install_missing),
                        onClick = { vm.installDefaultRuntime() },
                        primary = true,
                        modifier = Modifier.weight(1.1f),
                        height = 34,
                        fontSize = 12f
                    )
                    FixedEnvButton(
                        text = stringResource(R.string.env_import_jre),
                        onClick = { importJreLauncher.launch(arrayOf("*/*")) },
                        primary = false,
                        enabled = !importingRuntime,
                        modifier = Modifier.weight(1f),
                        height = 34,
                        fontSize = 12f
                    )
                }
            }

            // ================= RIGHT: Bridge status + Mirror settings =================
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SectionCard(title = stringResource(R.string.env_bridge_components)) {
                    val bridge = env.bridge
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val ok = bridge?.nativeLibsOk == true && bridge.bridgeJarReady
                        Icon(
                            imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (ok) stringResource(R.string.env_bridge_ok)
                            else stringResource(R.string.env_bridge_missing, bridge?.missingLibs?.joinToString() ?: "bridge.jar"),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.env_bridge_bundled_tip),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.env_abi_info) + ": " + Build.SUPPORTED_ABIS.joinToString(),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stringResource(R.string.env_storage_free) + ": " + VersionUtil.formatBytes(context.filesDir.usableSpace),
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                SectionCard(title = stringResource(R.string.env_mirror_mode)) {
                    // 2x2 equal-width grid for the 4 mirror modes: never clips or overflows card bounds
                    val modes = listOf(
                        Triple("auto", stringResource(R.string.env_mirror_auto_short), R.string.env_mirror_auto_short),
                        Triple("direct", stringResource(R.string.env_mirror_direct_short), R.string.env_mirror_direct_short),
                        Triple("ghproxy", stringResource(R.string.env_mirror_ghproxy_short), R.string.env_mirror_ghproxy_short),
                        Triple("custom", stringResource(R.string.env_mirror_custom_short), R.string.env_mirror_custom_short)
                    )
                    for (rowIdx in 0..1) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (colIdx in 0..1) {
                                val m = modes[rowIdx * 2 + colIdx]
                                FixedEnvPill(
                                    text = m.second,
                                    selected = settings.mirrorMode == m.first,
                                    onClick = { vm.setMirrorMode(m.first) },
                                    modifier = Modifier.weight(1f),
                                    height = 30
                                )
                            }
                        }
                    }

                    if (settings.mirrorMode == "custom") {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = prefixInput,
                                onValueChange = { prefixInput = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall,
                                placeholder = { Text("https://...", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.weight(1f)
                            )
                            FixedEnvButton(
                                text = stringResource(R.string.apply),
                                onClick = { vm.setMirrorMode("custom", prefixInput.trim()) },
                                primary = true,
                                modifier = Modifier.width(56.dp),
                                height = 36
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = stringResource(R.string.env_network_status) + ": " + when (probe.profile) {
                            NetworkProfile.DIRECT_FAST -> stringResource(R.string.env_net_direct_fast)
                            NetworkProfile.CN_MIRROR_RECOMMENDED -> stringResource(R.string.env_net_cn_slow)
                            else -> stringResource(R.string.env_net_offline)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "GitHub: ${if (probe.githubRttMs > 0) "${probe.githubRttMs}ms" else "-"}  •  Proxy: ${if (probe.proxyRttMs > 0) "${probe.proxyRttMs}ms" else "-"}  •  CN: ${if (probe.domesticRttMs > 0) "${probe.domesticRttMs}ms" else "-"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(modifier = Modifier.fillMaxWidth()) {
                        FixedEnvButton(
                            text = stringResource(R.string.env_detect_short),
                            onClick = {
                                if (!probing) {
                                    probing = true
                                    scope.launch {
                                        try { vm.mirrorManager.probeNetwork() } finally { probing = false }
                                    }
                                }
                            },
                            primary = false,
                            enabled = !probing,
                            modifier = Modifier.fillMaxWidth(),
                            height = 34,
                            fontSize = 12f
                        )
                    }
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
