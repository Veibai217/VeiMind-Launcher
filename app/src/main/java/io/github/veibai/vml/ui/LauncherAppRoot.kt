@file:Suppress("DEPRECATION")

package io.github.veibai.vml.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.veibai.vml.BuildConfig
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.ui.common.BrandLogo
import io.github.veibai.vml.ui.island.DownloadIslandHost
import io.github.veibai.vml.ui.notify.NoticeHost
import io.github.veibai.vml.ui.screens.EnvScreen
import io.github.veibai.vml.ui.screens.HomeScreen
import io.github.veibai.vml.ui.screens.InstancesScreen
import io.github.veibai.vml.ui.screens.LaunchScreen
import io.github.veibai.vml.ui.screens.LogsScreen
import io.github.veibai.vml.ui.screens.ModsScreen
import io.github.veibai.vml.ui.screens.SettingsScreen
import io.github.veibai.vml.ui.screens.VersionsScreen
import io.github.veibai.vml.ui.vm.LauncherViewModel
import kotlinx.coroutines.launch

enum class LauncherPage(
    val id: String,
    val titleRes: Int,
    val icon: ImageVector
) {
    HOME("home", R.string.nav_home, Icons.Default.Home),
    LAUNCH("launch", R.string.nav_launch, Icons.Default.PlayArrow),
    VERSIONS("versions", R.string.nav_versions, Icons.Default.AddCircle),
    MODS("mods", R.string.nav_mods, Icons.Default.Star),
    INSTANCES("instances", R.string.nav_instances, Icons.Default.List),
    ENV("env", R.string.nav_env, Icons.Default.Build),
    LOGS("logs", R.string.nav_logs, Icons.Default.Info),
    SETTINGS("settings", R.string.nav_settings, Icons.Default.Settings)
}

/**
 * Root MD3 shell: modal side-sliding navigation drawer + compact landscape header + page content,
 * with global overlays for Download Island, top-right notifications and update dialog.
 */
@Composable
fun LauncherAppRoot(
    viewModel: LauncherViewModel,
    onOpenUrl: (String) -> Unit,
    onOpenPermissionSettings: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var currentPage by rememberSaveable { mutableStateOf(LauncherPage.HOME) }

    val instances by viewModel.instances.collectAsState()
    val selectedInstanceId by viewModel.settingsStore.state.collectAsState()
    val selectedInst = instances.firstOrNull { it.id == selectedInstanceId.selectedInstanceId }
        ?: viewModel.instanceRepo.selectedInstance()

    val updateState by viewModel.updateState.collectAsState()
    val pendingSafMod by viewModel.pendingSafModDownload.collectAsState()

    // SAF CreateDocument contract for saving mod to arbitrary phone location
    val pendingMime = remember(pendingSafMod?.suggestedFileName) {
        val n = pendingSafMod?.suggestedFileName.orEmpty().lowercase()
        when {
            n.endsWith(".jar") -> "application/java-archive"
            n.endsWith(".zip") -> "application/zip"
            else -> "application/octet-stream"
        }
    }
    val createDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(pendingMime)
    ) { uri ->
        viewModel.completeSafModDownload(uri)
    }

    LaunchedEffect(pendingSafMod) {
        val pending = pendingSafMod
        if (pending != null) {
            runCatching { createDocLauncher.launch(pending.suggestedFileName) }
                .onFailure { viewModel.consumeSafModCancel() }
        }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            io.github.veibai.vml.ui.notify.UiNotifier.success(context.getString(R.string.home_perm_granted))
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = true,
            drawerContent = {
                ModalDrawerSheet(
                    drawerContainerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.width(268.dp)
                ) {
                    val sheetScroll = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .verticalScroll(sheetScroll)
                            .windowInsetsPadding(WindowInsets.displayCutout)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp, top = 4.dp)
                        ) {
                            BrandLogo(size = 40.dp, settingsStore = viewModel.settingsStore)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = BuildConfig.VERSION_NAME,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Spacer(modifier = Modifier.height(6.dp))

                        for (page in LauncherPage.entries) {
                            NavigationDrawerItem(
                                label = {
                                    Text(
                                        stringResource(page.titleRes),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                selected = currentPage == page,
                                onClick = {
                                    currentPage = page
                                    scope.launch { drawerState.close() }
                                },
                                icon = { Icon(page.icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                                modifier = Modifier.padding(vertical = 2.dp),
                                colors = NavigationDrawerItemDefaults.colors()
                            )
                        }
                    }
                }
            }
        ) {
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    SlimHeaderBar(
                        page = currentPage,
                        selectedInstanceName = selectedInst?.displayName,
                        downloadCount = 0,
                        onMenuClick = { scope.launch { drawerState.open() } },
                        onJumpLaunch = if (currentPage != LauncherPage.LAUNCH && selectedInst != null) {
                            { currentPage = LauncherPage.LAUNCH }
                        } else null
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .windowInsetsPadding(WindowInsets.displayCutout)
                ) {
                    when (currentPage) {
                        LauncherPage.HOME -> HomeScreen(
                            vm = viewModel,
                            onNavigate = { currentPage = it },
                            onOpenUrl = onOpenUrl,
                            onOpenPermissionSettings = onOpenPermissionSettings,
                            onRequestNotificationPermission = {
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onOpenPermissionSettings("app_details")
                                }
                            }
                        )
                        LauncherPage.LAUNCH -> LaunchScreen(vm = viewModel, onNavigate = { currentPage = it })
                        LauncherPage.VERSIONS -> VersionsScreen(vm = viewModel)
                        LauncherPage.MODS -> ModsScreen(vm = viewModel)
                        LauncherPage.INSTANCES -> InstancesScreen(vm = viewModel)
                        LauncherPage.ENV -> EnvScreen(vm = viewModel)
                        LauncherPage.LOGS -> LogsScreen(vm = viewModel)
                        LauncherPage.SETTINGS -> SettingsScreen(
                            vm = viewModel,
                            onOpenPermissionSettings = onOpenPermissionSettings,
                            onRequestNotificationPermission = {
                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                } else onOpenPermissionSettings("app_details")
                            }
                        )
                    }
                }
            }
        }

        // Global overlays (drawn above drawer & page content)
        DownloadIslandHost(
            downloadManager = viewModel.downloadManager,
            modifier = Modifier.align(Alignment.TopCenter)
        )
        NoticeHost(modifier = Modifier.align(Alignment.TopEnd))

        if (updateState.dialogOpen && updateState.lastResult != null) {
            val info = updateState.lastResult!!
            AlertDialog(
                onDismissRequest = { viewModel.updateChecker.dismissDialog(false) },
                title = { Text(stringResource(R.string.set_update_available) + " • " + info.tagName) },
                text = {
                    Column {
                        Text(info.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(modifier = Modifier.verticalScroll(rememberScrollState()).height(180.dp)) {
                            Text(
                                text = info.body.ifBlank { stringResource(R.string.set_update_notes) },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { viewModel.startUpdateDownload(info) }) {
                        Text(stringResource(R.string.set_update_now))
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { viewModel.updateChecker.dismissDialog(true) }) {
                            Text(stringResource(R.string.set_update_later))
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun SlimHeaderBar(
    page: LauncherPage,
    selectedInstanceName: String?,
    downloadCount: Int,
    onMenuClick: () -> Unit,
    onJumpLaunch: (() -> Unit)?
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onMenuClick, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.menu), modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(page.titleRes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (!selectedInstanceName.isNullOrBlank() && onJumpLaunch != null) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.clickable { onJumpLaunch() }
                ) {
                    Text(
                        text = selectedInstanceName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}
