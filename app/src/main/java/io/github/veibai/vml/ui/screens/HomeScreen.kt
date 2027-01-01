@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.veibai.vml.BuildConfig
import io.github.veibai.vml.ui.common.VmlCard
import io.github.veibai.vml.R
import io.github.veibai.vml.download.DownloadKind
import io.github.veibai.vml.ui.LauncherPage
import io.github.veibai.vml.ui.common.BrandLogo
import io.github.veibai.vml.ui.common.CompactActionButton
import io.github.veibai.vml.ui.vm.LauncherViewModel

/**
 * Redesigned Home: clean left "command deck" + right "readiness checklist" layout.
 * Two independent columns (no nested scroll mismatch), unified spacing, clear visual hierarchy.
 */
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
    val settings by vm.settings.collectAsState()
    val selectedInst = instances.firstOrNull { it.id == settings.selectedInstanceId } ?: instances.firstOrNull()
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
    val permTickVal = permTick

    val notifGranted = permTickVal.let {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
    }
    val installGranted = permTickVal.let { context.packageManager.canRequestPackageInstalls() }
    val allFilesGranted = permTickVal.let {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true
    }
    val batteryGranted = permTickVal.let {
        runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(true)
    }

    val envReady = env.defaultJavaVersionInstalled
    val coreReady = envReady && notifGranted

    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ================= LEFT: Brand bar + Hero launch card + Quick actions =================
        Column(
            modifier = Modifier.weight(1.25f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Compact brand row (not a bulky card)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                BrandLogo(size = 38.dp, settingsStore = vm.settingsStore)
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = BuildConfig.VERSION_NAME,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                CompactActionButton(
                    text = stringResource(R.string.home_github),
                    onClick = { onOpenUrl("https://github.com/Veibai217/") },
                    primary = false,
                    height = 32.dp
                )
            }

            // 2. Hero launch card (primary visual focus)
            VmlCard(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.home_selected_instance),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        // Status badge (env)
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (envReady) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)
                        ) {
                            Text(
                                text = stringResource(if (envReady) R.string.home_status_ready else R.string.home_status_needs_setup),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = selectedInst?.displayName ?: stringResource(R.string.home_no_instance_hint),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (selectedInst != null) {
                            "${stringResource(R.string.versions_name_label)}: ${selectedInst.tagName}  •  JRE ${selectedInst.javaVersion}"
                        } else {
                            stringResource(R.string.home_pick_or_download)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        when {
                            selectedInst != null && envReady -> {
                                CompactActionButton(
                                    text = stringResource(R.string.launch_start),
                                    onClick = { vm.launchInstance(selectedInst, onNeedEnv = { onNavigate(LauncherPage.ENV) }) },
                                    height = 38.dp,
                                    leadingIcon = Icons.Default.PlayArrow
                                )
                                CompactActionButton(
                                    text = stringResource(R.string.home_switch_short),
                                    onClick = { onNavigate(LauncherPage.LAUNCH) },
                                    primary = false,
                                    height = 38.dp
                                )
                            }
                            selectedInst == null -> {
                                CompactActionButton(
                                    text = stringResource(R.string.home_go_download),
                                    onClick = { onNavigate(LauncherPage.VERSIONS) },
                                    height = 38.dp
                                )
                                CompactActionButton(
                                    text = stringResource(R.string.launch_pick_version),
                                    onClick = { onNavigate(LauncherPage.LAUNCH) },
                                    primary = false,
                                    height = 38.dp
                                )
                            }
                            else -> {
                                CompactActionButton(
                                    text = stringResource(R.string.home_env_install),
                                    onClick = { vm.installDefaultRuntime() },
                                    enabled = runtimeTask == null,
                                    height = 38.dp
                                )
                                CompactActionButton(
                                    text = stringResource(R.string.home_open_launch),
                                    onClick = { onNavigate(LauncherPage.LAUNCH) },
                                    primary = false,
                                    height = 38.dp
                                )
                            }
                        }
                    }

                    if (!envReady) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (runtimeTask != null) "${runtimeTask.title} · ${(runtimeTask.fraction * 100).toInt()}%"
                            else stringResource(R.string.home_env_need_first),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        if (runtimeTask != null && runtimeTask.totalBytes > 0) {
                            Spacer(modifier = Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { runtimeTask.fraction },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // 3. Quick actions 4-grid (equal size, aligned)
            Text(
                text = stringResource(R.string.home_quick_actions_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                QuickTile(
                    icon = Icons.Default.Add,
                    title = stringResource(R.string.nav_versions),
                    onClick = { onNavigate(LauncherPage.VERSIONS) },
                    modifier = Modifier.weight(1f)
                )
                QuickTile(
                    icon = Icons.Default.Star,
                    title = stringResource(R.string.nav_mods),
                    onClick = { onNavigate(LauncherPage.MODS) },
                    modifier = Modifier.weight(1f)
                )
                QuickTile(
                    icon = Icons.Default.List,
                    title = stringResource(R.string.nav_instances),
                    onClick = { onNavigate(LauncherPage.INSTANCES) },
                    modifier = Modifier.weight(1f)
                )
                QuickTile(
                    icon = Icons.Default.Build,
                    title = stringResource(R.string.nav_env),
                    onClick = { onNavigate(LauncherPage.ENV) },
                    modifier = Modifier.weight(1f)
                )
            }

            // 4. Feature highlights as compact single-line pills (no wall of text)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val feats = listOf(
                    stringResource(R.string.home_feature_pill_runtime),
                    stringResource(R.string.home_feature_pill_isolation),
                    stringResource(R.string.home_feature_pill_mods),
                    stringResource(R.string.home_feature_pill_mirror)
                )
                for (f in feats) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = f,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(vertical = 5.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // ================= RIGHT: Unified readiness checklist + Help card =================
        Column(
            modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            VmlCard(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.home_ready_check_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (coreReady) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                text = stringResource(if (coreReady) R.string.home_status_ready else R.string.home_status_needs_setup),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (coreReady) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Java runtime row (shows all installed JRE versions inline)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        StatusDot(ok = envReady)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Java Runtime", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            val installedList = listOf(17, 21, 25).filter { env.isVersionInstalled(it) }.joinToString(", ")
                            Text(
                                text = if (installedList.isNotEmpty()) "OpenJDK $installedList" else stringResource(R.string.env_jre_not_installed),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        CompactActionButton(
                            text = if (envReady) stringResource(R.string.home_env_manage) else stringResource(R.string.home_env_install),
                            onClick = {
                                if (envReady) onNavigate(LauncherPage.ENV)
                                else vm.installDefaultRuntime()
                            },
                            primary = !envReady,
                            height = 30.dp,
                            enabled = !(!envReady && runtimeTask != null)
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    PermissionCompactRow(
                        label = stringResource(R.string.home_perm_notifications),
                        granted = notifGranted,
                        optional = false,
                        onGrant = onRequestNotificationPermission
                    )
                    PermissionCompactRow(
                        label = stringResource(R.string.home_perm_install_short),
                        granted = installGranted,
                        optional = false,
                        onGrant = { onOpenPermissionSettings("install_apk") }
                    )
                    PermissionCompactRow(
                        label = stringResource(R.string.home_perm_battery_short),
                        granted = batteryGranted,
                        optional = false,
                        onGrant = { onOpenPermissionSettings("battery") }
                    )
                    PermissionCompactRow(
                        label = stringResource(R.string.home_perm_storage_all),
                        granted = allFilesGranted,
                        optional = true,
                        onGrant = { onOpenPermissionSettings("all_files") }
                    )

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.home_perm_tip),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Community & support card
            VmlCard(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(
                        text = stringResource(R.string.home_tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactActionButton(
                            text = stringResource(R.string.home_github),
                            onClick = { onOpenUrl("https://github.com/Veibai217/") },
                            primary = false,
                            height = 32.dp
                        )
                        CompactActionButton(
                            text = stringResource(R.string.home_about_feedback_logs),
                            onClick = { onNavigate(LauncherPage.LOGS) },
                            primary = false,
                            height = 32.dp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTile(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatusDot(ok: Boolean) {
    Icon(
        imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
        contentDescription = null,
        tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
        modifier = Modifier.size(18.dp)
    )
}

@Composable
private fun PermissionCompactRow(
    label: String,
    granted: Boolean,
    optional: Boolean,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).height(30.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusDot(ok = granted)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label + if (optional) "（" + stringResource(R.string.home_not_required) + "）" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(6.dp))
        if (granted) {
            Text(
                text = stringResource(R.string.home_perm_granted),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            CompactActionButton(
                text = stringResource(R.string.home_perm_grant),
                onClick = onGrant,
                primary = !optional,
                height = 26.dp
            )
        }
    }
}
