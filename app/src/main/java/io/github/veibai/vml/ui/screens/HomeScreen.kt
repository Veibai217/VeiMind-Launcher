@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.veibai.vml.BuildConfig
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.download.DownloadKind
import io.github.veibai.vml.ui.LauncherPage
import io.github.veibai.vml.ui.common.BrandLogo
import io.github.veibai.vml.ui.common.SectionCard
import io.github.veibai.vml.ui.vm.LauncherViewModel

@Composable
fun HomeScreen(
    vm: LauncherViewModel,
    onNavigate: (LauncherPage) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenPermissionSettings: (String) -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    val context = LocalContext.current
    val instances by vm.instances.collectAsState()
    val selectedId by vm.settingsStore.state.collectAsState()
    val selectedInst = instances.firstOrNull { it.id == selectedId.selectedInstanceId }
        ?: instances.firstOrNull()
    val env by vm.runtimeEnv.collectAsState()
    val tasks by vm.downloadTasks.collectAsState()
    val runtimeTask = tasks.firstOrNull { it.kind == DownloadKind.RUNTIME && it.isActive }

    val lifecycleOwner = LocalLifecycleOwner.current
    var permTick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    permTick.let { }

    val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else true
    val installGranted = context.packageManager.canRequestPackageInstalls()
    val allFilesGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else true
    val batteryGranted = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(true)

    val ready = env.defaultJavaVersionInstalled

    Row(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Left main column
        Column(
            modifier = Modifier.weight(1.18f),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero welcome card
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BrandLogo(size = 54.dp, settingsStore = vm.settingsStore)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.home_welcome),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = BuildConfig.VERSION_NAME,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.home_tagline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { onOpenUrl("https://github.com/Veibai217/") }) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.home_github))
                        }
                        if (selectedInst != null) {
                            FilledTonalButton(onClick = {
                                vm.launchInstance(selectedInst, onNeedEnv = { onNavigate(LauncherPage.ENV) })
                            }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.home_quick_launch))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButtonClean(url = "https://github.com/Veibai217/", onOpenUrl = onOpenUrl)
                }
            }

            // Environment status + one-tap install guide
            SectionCard(
                title = stringResource(R.string.home_env_card_title)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (ready) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(if (ready) R.string.home_env_ready else R.string.home_env_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (jv in listOf(17, 21, 25)) {
                        val info = env.runtimes[jv]
                        AssistChip(
                            onClick = { onNavigate(LauncherPage.ENV) },
                            label = { Text("JRE $jv: " + if (info?.installed == true) "✓" else "—") }
                        )
                    }
                }

                if (runtimeTask != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${runtimeTask.title} • ${if (runtimeTask.totalBytes > 0) "${(runtimeTask.fraction * 100).toInt()}%" else stringResource(R.string.loading)}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    if (runtimeTask.totalBytes > 0) {
                        LinearProgressIndicator(
                            progress = { runtimeTask.fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!ready) {
                        Button(onClick = { vm.installDefaultRuntime() }, enabled = runtimeTask == null) {
                            Text(stringResource(R.string.home_env_install))
                        }
                    }
                    OutlinedButton(onClick = { onNavigate(LauncherPage.ENV) }) {
                        Text(stringResource(R.string.home_env_manage))
                    }
                }
            }

            // Permission status & guide card
            SectionCard(
                title = stringResource(R.string.home_perm_card_title)
            ) {
                PermissionRow(
                    label = stringResource(R.string.home_perm_notifications),
                    granted = notifGranted,
                    onGrant = onRequestNotificationPermission
                )
                PermissionRow(
                    label = stringResource(R.string.home_perm_install_apk),
                    granted = installGranted,
                    onGrant = { onOpenPermissionSettings("install_apk") }
                )
                PermissionRow(
                    label = stringResource(R.string.home_perm_storage_all),
                    granted = allFilesGranted,
                    onGrant = { onOpenPermissionSettings("all_files") }
                )
                PermissionRow(
                    label = stringResource(R.string.home_perm_battery),
                    granted = batteryGranted,
                    onGrant = { onOpenPermissionSettings("battery") }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.home_perm_tip),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Right secondary column: selected instance + feature intro
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionCard(title = stringResource(R.string.home_selected_instance)) {
                if (selectedInst == null) {
                    Text(stringResource(R.string.home_no_instance_hint), style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(onClick = { onNavigate(LauncherPage.VERSIONS) }) {
                        Text(stringResource(R.string.home_go_download))
                    }
                } else {
                    Text(selectedInst.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${stringResource(R.string.versions_name_label)}: ${selectedInst.tagName}  •  JRE ${selectedInst.javaVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val dataDir = selectedInst.resolveDataDir(context)
                    Text(
                        text = dataDir.absolutePath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            vm.launchInstance(selectedInst, onNeedEnv = { onNavigate(LauncherPage.ENV) })
                        }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.launch_start))
                        }
                        OutlinedButton(onClick = { onNavigate(LauncherPage.LAUNCH) }) {
                            Text(stringResource(R.string.home_open_launch))
                        }
                    }
                }
            }

            SectionCard(title = stringResource(R.string.home_features_title)) {
                FeatureBlock(stringResource(R.string.feat_runtime_title), stringResource(R.string.feat_runtime_desc))
                FeatureBlock(stringResource(R.string.feat_isolation_title), stringResource(R.string.feat_isolation_desc))
                FeatureBlock(stringResource(R.string.feat_mods_title), stringResource(R.string.feat_mods_desc))
                FeatureBlock(stringResource(R.string.feat_bridge_title), stringResource(R.string.feat_bridge_desc), last = true)
            }
        }
    }
}

@Composable
private fun TextButtonClean(url: String, onOpenUrl: (String) -> Unit) {
    Text(
        text = url,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(top = 4.dp)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.0f), RoundedCornerShape(4.dp))
    )
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onGrant: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Info,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (granted) {
            Text(
                text = stringResource(R.string.home_perm_granted),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            OutlinedButton(onClick = onGrant) {
                Text(stringResource(R.string.home_perm_grant), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun FeatureBlock(title: String, desc: String, last: Boolean = false) {
    Column {
        Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!last) Spacer(modifier = Modifier.height(10.dp))
    }
}
