@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import io.github.veibai.vml.ui.theme.VmlSwitch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import io.github.veibai.vml.core.util.SettingsBin
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.data.InstanceFileCategory
import io.github.veibai.vml.data.InstanceFileItem
import io.github.veibai.vml.data.InstanceFileService
import io.github.veibai.vml.data.model.DataDirPolicy
import io.github.veibai.vml.data.model.GameInstance
import io.github.veibai.vml.runtime.RunningGameTracker
import io.github.veibai.vml.ui.common.EmptyState
import io.github.veibai.vml.ui.common.SectionCard
import io.github.veibai.vml.ui.notify.UiNotifier
import io.github.veibai.vml.ui.vm.LauncherViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun InstancesScreen(vm: LauncherViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val instances by vm.instances.collectAsState()
    val settings by vm.settings.collectAsState()

    var selectedId by remember(settings.selectedInstanceId, instances.size) {
        mutableStateOf(
            settings.selectedInstanceId?.takeIf { id -> instances.any { it.id == id } }
                ?: instances.firstOrNull()?.id
        )
    }
    val instance = instances.firstOrNull { it.id == selectedId }

    val importJarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importLocalJarFromUri(uri)
    }

    // Deletion dialog state
    var deleteTarget by remember { mutableStateOf<GameInstance?>(null) }
    var deleteDataToo by remember { mutableStateOf(true) }
    var renameTarget by remember { mutableStateOf<GameInstance?>(null) }
    var renameText by remember { mutableStateOf("") }

    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Left pane: local instances
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxHeight().width(258.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                Text(
                    text = stringResource(R.string.inst_pick_left, instances.size),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                if (instances.isEmpty()) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.home_no_instance_hint), style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(instances, key = { it.id }) { inst ->
                            val isSel = inst.id == selectedId
                            OutlinedCard(
                                onClick = {
                                    selectedId = inst.id
                                    vm.instanceRepo.selectInstance(inst.id)
                                },
                                colors = CardDefaults.outlinedCardColors(
                                    containerColor = if (isSel) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = inst.displayName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = {
                                                renameTarget = inst
                                                renameText = inst.displayName
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.inst_rename), modifier = Modifier.size(15.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                deleteTarget = inst
                                                deleteDataToo = true
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Text(
                                        text = inst.tagName + " • JRE " + inst.javaVersion,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { importJarLauncher.launch(arrayOf("*/*", "application/java-archive")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.inst_new_from_jar), maxLines = 1)
                }
            }
        }

        // Right detail pane
        val current = instance
        if (current == null) {
            Box(modifier = Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    title = stringResource(R.string.inst_no_selected),
                    subtitle = stringResource(R.string.launch_no_versions_desc),
                    actionLabel = stringResource(R.string.inst_new_from_jar),
                    onAction = { importJarLauncher.launch(arrayOf("*/*")) }
                )
            }
        } else {
            InstanceDetailPane(vm = vm, instance = current, modifier = Modifier.weight(1f))
        }
    }

    // Rename dialog
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.inst_rename)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text(stringResource(R.string.inst_display_name)) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (renameText.isNotBlank()) {
                        vm.instanceRepo.updateInstance(target.id) { it.copy(displayName = renameText.trim()) }
                    }
                    renameTarget = null
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // Delete dialog
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.confirm_delete_title)) },
            text = {
                Column {
                    Text(target.displayName + "\n" + stringResource(R.string.inst_delete_confirm), style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteDataToo, onCheckedChange = { deleteDataToo = it })
                        Text(stringResource(R.string.inst_delete_data_too), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.instanceRepo.deleteInstance(target.id, deleteDataToo)
                        deleteTarget = null
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun InstanceDetailPane(vm: LauncherViewModel, instance: GameInstance, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tabIndex by remember(instance.id) { mutableStateOf(0) }
    val categories = listOf(
        InstanceFileCategory.MODS,
        InstanceFileCategory.SAVES,
        InstanceFileCategory.MAPS,
        InstanceFileCategory.SCHEMATICS
    )
    val activeCategory = if (tabIndex < categories.size) categories[tabIndex] else null
    val dataDir = instance.resolveDataDir(context)

    var items by remember { mutableStateOf<List<InstanceFileItem>>(emptyList()) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reloadCounter by remember { mutableStateOf(0) }
    var runningInstanceId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(instance.id, tabIndex, reloadCounter) {
        selectedPaths = emptySet()
        if (activeCategory != null) {
            items = vm.fileService.listItems(dataDir, activeCategory)
        }
    }

    LaunchedEffect(instance.id, tabIndex) {
        while (true) {
            runningInstanceId = RunningGameTracker.currentRunningInstanceId(context)
            delay(2000)
        }
    }

    val isTargetRunning = runningInstanceId == instance.id

    // SAF import into current category
    val importFilesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && activeCategory != null) {
            scope.launch {
                val n = vm.fileService.importUris(dataDir, activeCategory, uris)
                reloadCounter++
                UiNotifier.success(context.getString(R.string.file_imported, n))
            }
        }
    }

    // Export selected
    var pendingExport by remember { mutableStateOf<Pair<List<InstanceFileItem>, InstanceFileCategory>?>(null) }
    val exportMime = remember(pendingExport) {
        pendingExport?.let { (itm, cat) -> InstanceFileService.guessMime(vm.fileService.exportDisplayName(itm, cat)) }
            ?: "application/zip"
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(exportMime)) { uri: Uri? ->
        val pending = pendingExport
        pendingExport = null
        if (uri != null && pending != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("Cannot open output")
                        out.use { vm.fileService.exportItems(pending.first, pending.second, it) }
                    }
                    UiNotifier.success(context.getString(R.string.file_exported))
                } catch (t: Throwable) {
                    UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
                }
            }
        }
    }

    // Backup export / restore
    val backupExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("Cannot open output")
                        out.use { vm.fileService.exportBackupZip(dataDir, it) }
                    }
                    UiNotifier.success(context.getString(R.string.file_exported))
                } catch (t: Throwable) {
                    UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
                }
            }
        }
    }

    var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
    val backupRestoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingRestoreUri = uri
    }

    val replaceJarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = vm.fileService.importJarAsReplacement(instance.jarFile(context), uri)
                if (ok) {
                    vm.instanceRepo.updateInstance(instance.id) { it }
                    UiNotifier.success(context.getString(R.string.operation_success))
                } else {
                    UiNotifier.error(context.getString(R.string.operation_failed, "JAR import error"))
                }
            }
        }
    }

    var confirmDeleteItems by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxHeight()) {
        // Tab bar
        TabRow(selectedTabIndex = tabIndex) {
            val titles = listOf(
                stringResource(R.string.inst_tab_mods),
                stringResource(R.string.inst_tab_saves),
                stringResource(R.string.inst_tab_maps),
                stringResource(R.string.inst_tab_schematics),
                stringResource(R.string.inst_tab_info)
            )
            titles.forEachIndexed { idx, title ->
                Tab(
                    selected = tabIndex == idx,
                    onClick = { tabIndex = idx },
                    text = { Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (activeCategory != null) {
            // Action row
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { importFilesLauncher.launch(arrayOf("*/*")) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) { Text(stringResource(R.string.inst_import_files), maxLines = 1) }

                OutlinedButton(
                    onClick = {
                        val selectedItems = items.filter { selectedPaths.contains(it.relativePath) }
                        if (selectedItems.isNotEmpty()) {
                            pendingExport = Pair(selectedItems, activeCategory)
                            exportLauncher.launch(vm.fileService.exportDisplayName(selectedItems, activeCategory))
                        }
                    },
                    enabled = selectedPaths.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(stringResource(R.string.inst_export_selected, selectedPaths.size), maxLines = 1)
                }

                TextButton(
                    onClick = { confirmDeleteItems = true },
                    enabled = selectedPaths.isNotEmpty()
                ) { Text(stringResource(R.string.inst_delete_selected, selectedPaths.size), maxLines = 1) }

                FilterChip(
                    selected = items.isNotEmpty() && selectedPaths.size == items.size,
                    onClick = {
                        selectedPaths = if (selectedPaths.size == items.size) emptySet()
                        else items.map { it.relativePath }.toSet()
                    },
                    label = { Text(stringResource(R.string.select_all)) }
                )

                if (activeCategory == InstanceFileCategory.MODS) {
                    val enabledCount = items.count { it.enabled }
                    Text(
                        text = stringResource(R.string.inst_installed_mods_count, items.size, enabledCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (activeCategory == InstanceFileCategory.MODS) {
                Text(
                    text = stringResource(R.string.inst_enable_mod_tip),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            if (items.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val msgRes = when (activeCategory) {
                        InstanceFileCategory.MODS -> R.string.inst_mods_empty
                        InstanceFileCategory.SAVES -> R.string.inst_saves_empty
                        InstanceFileCategory.MAPS -> R.string.inst_maps_empty
                        InstanceFileCategory.SCHEMATICS -> R.string.inst_schematics_empty
                    }
                    Text(stringResource(msgRes), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(items, key = { it.relativePath }) { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selectedPaths.contains(item.relativePath)) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = selectedPaths.contains(item.relativePath),
                                    onCheckedChange = { checked ->
                                        selectedPaths = if (checked) selectedPaths + item.relativePath
                                        else selectedPaths - item.relativePath
                                    }
                                )

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subtitle = if (activeCategory == InstanceFileCategory.MODS) {
                                        val m = item.modMeta
                                        listOfNotNull(
                                            m?.version?.takeIf { it.isNotBlank() }?.let { "v$it" },
                                            m?.author?.takeIf { it.isNotBlank() },
                                            if (m?.isJava == true) stringResource(R.string.inst_mod_type_java) else stringResource(R.string.inst_mod_type_script),
                                            VersionUtil.formatBytes(item.sizeBytes)
                                        ).joinToString(" • ")
                                    } else {
                                        VersionUtil.formatBytes(item.sizeBytes) + " • " +
                                            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(item.lastModified))
                                    }
                                    Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }

                                if (activeCategory == InstanceFileCategory.MODS) {
                                    VmlSwitch(
                                        checked = item.enabled,
                                        onCheckedChange = { enabled ->
                                            scope.launch {
                                                vm.fileService.setModEnabled(dataDir, item, enabled)
                                                reloadCounter++
                                                UiNotifier.info(context.getString(R.string.mod_enabled_changed), durationMs = 1600)
                                            }
                                        },
                                        enabled = !isTargetRunning
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = dataDir.absolutePath,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            // INFO TAB: profile, data dir policy, backup
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                InstanceInfoTab(
                    vm = vm,
                    instance = instance,
                    onSaveProfile = { name, uuid ->
                        scope.launch {
                            vm.fileService.writeProfile(dataDir, name, uuid)
                            UiNotifier.success(context.getString(R.string.profile_saved))
                        }
                    },
                    onExportBackup = { backupExportLauncher.launch("${instance.id}-backup-${System.currentTimeMillis() / 1000}.zip") },
                    onImportBackup = { backupRestoreLauncher.launch(arrayOf("*/*")) },
                    onReplaceJar = { replaceJarLauncher.launch(arrayOf("*/*", "application/java-archive")) }
                )
            }
        }
    }

    if (confirmDeleteItems) {
        AlertDialog(
            onDismissRequest = { confirmDeleteItems = false },
            title = { Text(stringResource(R.string.inst_delete_title)) },
            text = { Text(stringResource(R.string.inst_delete_selected, selectedPaths.size)) },
            confirmButton = {
                Button(onClick = {
                    val toDelete = items.filter { selectedPaths.contains(it.relativePath) }
                    scope.launch {
                        vm.fileService.deleteItems(toDelete)
                        reloadCounter++
                        confirmDeleteItems = false
                        UiNotifier.success(context.getString(R.string.file_deleted))
                    }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteItems = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    pendingRestoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestoreUri = null },
            title = { Text(stringResource(R.string.inst_import_backup)) },
            text = { Text(stringResource(R.string.inst_restore_confirm)) },
            confirmButton = {
                Button(onClick = {
                    pendingRestoreUri = null
                    scope.launch {
                        try {
                            vm.fileService.restoreBackupZip(dataDir, uri)
                            reloadCounter++
                            UiNotifier.success(context.getString(R.string.file_imported, 1))
                        } catch (t: Throwable) {
                            UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
                        }
                    }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreUri = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun InstanceInfoTab(
    vm: LauncherViewModel,
    instance: GameInstance,
    onSaveProfile: (String, String) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onReplaceJar: () -> Unit
) {
    val context = LocalContext.current
    val dataDir = instance.resolveDataDir(context)

    var nameField by remember(instance.id) { mutableStateOf("") }
    var uuidField by remember(instance.id) { mutableStateOf("") }
    var policy by remember(instance.id, instance.dataPolicy) { mutableStateOf(instance.dataPolicy) }
    var customPath by remember(instance.id, instance.customDataDir) {
        mutableStateOf(instance.customDataDir.ifBlank { context.getExternalFilesDir("custom-data")?.absolutePath.orEmpty() })
    }

    LaunchedEffect(instance.id, dataDir.absolutePath) {
        val p = vm.fileService.readProfile(dataDir)
        nameField = p.name
        uuidField = p.uuid.ifBlank { UUID.randomUUID().toString() }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        // Profile card
        SectionCard(title = stringResource(R.string.inst_profile_title), modifier = Modifier.weight(1f)) {
            OutlinedTextField(
                value = nameField,
                onValueChange = { nameField = it },
                label = { Text(stringResource(R.string.inst_player_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = uuidField,
                onValueChange = { uuidField = it },
                label = { Text(stringResource(R.string.inst_player_uuid)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onSaveProfile(nameField, uuidField) }) { Text(stringResource(R.string.inst_save_profile)) }
                OutlinedButton(onClick = { uuidField = UUID.randomUUID().toString() }) {
                    Text(stringResource(R.string.inst_reset_uuid))
                }
            }
        }

        // Directory policy card
        SectionCard(title = stringResource(R.string.inst_data_dir), modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.inst_data_policy_isolated), style = MaterialTheme.typography.bodySmall)
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                val opts = listOf(
                    DataDirPolicy.ISOLATED to stringResource(R.string.inst_data_policy_isolated),
                    DataDirPolicy.GLOBAL to stringResource(R.string.inst_data_policy_global),
                    DataDirPolicy.CUSTOM to stringResource(R.string.inst_data_policy_custom)
                )
                for ((p, label) in opts) {
                    FilterChip(
                        selected = policy == p,
                        onClick = { policy = p },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
            if (policy == DataDirPolicy.CUSTOM) {
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = customPath,
                    onValueChange = { customPath = it },
                    label = { Text(stringResource(R.string.inst_data_custom_path)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = {
                vm.instanceRepo.updateInstance(instance.id) {
                    it.copy(dataPolicy = policy, customDataDir = if (policy == DataDirPolicy.CUSTOM) customPath.trim() else it.customDataDir)
                }
                UiNotifier.success(context.getString(R.string.data_dir_changed))
            }) { Text(stringResource(R.string.inst_change_data_dir)) }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.inst_data_dir_warning),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    SectionCard(title = stringResource(R.string.inst_backup_restore_title)) {
        SelectionContainer {
            Text(text = dataDir.absolutePath, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Button(onClick = onExportBackup) { Text(stringResource(R.string.inst_export_backup)) }
            OutlinedButton(onClick = onImportBackup) { Text(stringResource(R.string.inst_import_backup)) }
            OutlinedButton(onClick = onReplaceJar) { Text(stringResource(R.string.inst_set_jar)) }
        }
    }
}
