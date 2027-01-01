@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.veibai.vml.BuildConfig
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.BugReportBuilder
import io.github.veibai.vml.core.util.LauncherLogBuffer
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.data.repo.PublicDataStorage
import io.github.veibai.vml.runtime.RunningGameTracker
import io.github.veibai.vml.ui.common.CompactActionButton
import io.github.veibai.vml.ui.common.CompactFilterPill
import io.github.veibai.vml.ui.common.CompactSearchField
import io.github.veibai.vml.ui.notify.UiNotifier
import io.github.veibai.vml.ui.theme.LocalVmlVisual
import io.github.veibai.vml.ui.theme.VmlSwitch
import io.github.veibai.vml.ui.vm.LauncherViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class LogFileEntry(
    val id: String,
    val label: String,
    val file: File,
    val size: Long
)

@Composable
fun LogsScreen(vm: LauncherViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val visual = LocalVmlVisual.current
    val instances by vm.instances.collectAsState()
    val liveLogs by LauncherLogBuffer.logs.collectAsState()

    var reloadCounter by remember { mutableStateOf(0) }
    val uncleanExit = remember(reloadCounter) { RunningGameTracker.peekUncleanExit(context) }
    val uncleanReport = remember(uncleanExit, reloadCounter) {
        uncleanExit?.let { RunningGameTracker.buildCrashReportFromDisk(it.dataDir) }
    }
    var showUncleanCard by remember { mutableStateOf(uncleanExit != null) }
    var selectedFilePath by remember { mutableStateOf<String?>(null) }
    var fileContent by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var autoScroll by remember { mutableStateOf(true) }

    // Multi-selection state for log management & developer report
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }

    // Dialog states
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var reportDialogOpen by remember { mutableStateOf(false) }

    val logFiles = remember(instances, reloadCounter) {
        collectLogFiles(instances, context)
    }

    LaunchedEffect(selectedFilePath, reloadCounter) {
        val path = selectedFilePath
        if (path != null) {
            fileContent = withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(path)
                    if (!f.isFile) return@runCatching ""
                    val length = f.length()
                    val start = (length - 400_000L).coerceAtLeast(0L)
                    f.inputStream().use { ins ->
                        ins.skip(start)
                        String(ins.readBytes(), Charsets.UTF_8)
                    }
                }.getOrElse { e -> "Error reading log: ${e.message}" }
            }
        }
    }

    val rawText = if (selectedFilePath == null) liveLogs.joinToString("\n") else fileContent
    val displayText = remember(rawText, filter) {
        if (filter.isBlank()) rawText
        else rawText.lineSequence().filter { it.contains(filter, ignoreCase = true) }.take(4000).joinToString("\n")
    }

    var exportContent by remember { mutableStateOf("") }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(exportContent.toByteArray(Charsets.UTF_8)) }
                    launch(Dispatchers.Main) { UiNotifier.success(context.getString(R.string.logs_exported)) }
                } catch (t: Throwable) {
                    launch(Dispatchers.Main) { UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: "")) }
                }
            }
        }
    }

    LaunchedEffect(logFiles.isNotEmpty()) {
        if (selectedFilePath == null && logFiles.isNotEmpty()) {
            val newest = logFiles.firstOrNull { it.label.contains("crash", true) || it.label.contains("hs_err", true) }
            if (newest != null && System.currentTimeMillis() - newest.file.lastModified() < 30 * 60_000L) {
                selectedFilePath = newest.id
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
        if (showUncleanCard && uncleanExit != null && uncleanReport != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.unclean_exit_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(uncleanReport))
                            UiNotifier.success(context.getString(R.string.logs_copied), durationMs = 1500)
                        }, modifier = Modifier.height(28.dp)) { Text(stringResource(R.string.logs_copy_all), style = MaterialTheme.typography.labelSmall) }
                        TextButton(onClick = {
                            exportContent = uncleanReport
                            exportLauncher.launch("veimind-crash-report-${System.currentTimeMillis()}.txt")
                        }, modifier = Modifier.height(28.dp)) { Text(stringResource(R.string.logs_export), style = MaterialTheme.typography.labelSmall) }
                        TextButton(onClick = {
                            showUncleanCard = false
                            RunningGameTracker.clearLastReport()
                        }, modifier = Modifier.height(28.dp)) { Text(stringResource(R.string.close), style = MaterialTheme.typography.labelSmall) }
                    }
                    Text(stringResource(R.string.unclean_exit_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = uncleanReport.take(600),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Left: log file list + management toolbar
            Surface(
                shape = RoundedCornerShape(if (visual.iosStyle || visual.legacyMaterial) visual.cardCornerDp else 18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxHeight().width(296.dp)
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(
                            stringResource(R.string.logs_instance_logs),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 1
                        )
                        IconButton(onClick = { reloadCounter++ }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh), modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item(key = "live") {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selectedFilePath == null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth().clickable { selectedFilePath = null }
                            ) {
                                Text(
                                    stringResource(R.string.logs_live),
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                        items(logFiles, key = { it.id }) { entry ->
                            val checked = selectedPaths.contains(entry.id)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = when {
                                    selectedFilePath == entry.id -> MaterialTheme.colorScheme.primaryContainer
                                    checked -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                                    else -> MaterialTheme.colorScheme.surface
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 2.dp, end = 8.dp, top = 2.dp, bottom = 2.dp)
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { c ->
                                            selectedPaths = if (c) selectedPaths + entry.id else selectedPaths - entry.id
                                        },
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { selectedFilePath = entry.id }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Text(entry.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${VersionUtil.formatBytes(entry.size)} • ${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(entry.file.lastModified()))}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)

                    // Management controls
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                    ) {
                        CompactFilterPill(
                            selected = false,
                            onClick = { selectedPaths = logFiles.map { it.id }.toSet() },
                            label = stringResource(R.string.logs_select_all)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        CompactFilterPill(
                            selected = false,
                            onClick = { selectedPaths = emptySet() },
                            label = stringResource(R.string.logs_select_none)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            stringResource(R.string.logs_selected_count, selectedPaths.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(5.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        CompactActionButton(
                            text = stringResource(R.string.logs_delete_selected),
                            onClick = { if (selectedPaths.isNotEmpty()) confirmDeleteSelected = true },
                            enabled = selectedPaths.isNotEmpty(),
                            primary = false,
                            height = 30.dp,
                            modifier = Modifier.weight(1f)
                        )
                        CompactActionButton(
                            text = stringResource(R.string.logs_clear_all_files),
                            onClick = { confirmClearAll = true },
                            enabled = logFiles.isNotEmpty() || liveLogs.isNotEmpty(),
                            primary = false,
                            height = 30.dp,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    CompactActionButton(
                        text = stringResource(R.string.logs_report_developer),
                        onClick = { reportDialogOpen = true },
                        primary = true,
                        height = 34.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Right log viewer
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactSearchField(
                        value = filter,
                        onValueChange = { filter = it },
                        placeholder = stringResource(R.string.logs_filter_hint),
                        modifier = Modifier.weight(1f)
                    )
                    CompactActionButton(
                        text = stringResource(R.string.logs_copy_all),
                        onClick = {
                            clipboard.setText(AnnotatedString(displayText))
                            UiNotifier.success(context.getString(R.string.logs_copied), durationMs = 1500)
                        },
                        primary = false,
                        height = 34.dp
                    )
                    CompactActionButton(
                        text = stringResource(R.string.logs_export),
                        onClick = {
                            exportContent = displayText
                            exportLauncher.launch("veimind-log-${System.currentTimeMillis()}.txt")
                        },
                        primary = false,
                        height = 34.dp
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    VmlSwitch(checked = autoScroll, onCheckedChange = { autoScroll = it })
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.logs_auto_scroll), style = MaterialTheme.typography.labelSmall)
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        stringResource(R.string.logs_public_dir_hint, PublicDataStorage.publicDataRootPathString(context)),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(2f, fill = false)
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = androidx.compose.ui.graphics.Color(0xFF11141B),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    val scroll = rememberScrollState()
                    LaunchedEffect(displayText.length, autoScroll) {
                        if (autoScroll) scroll.scrollTo(scroll.maxValue)
                    }
                    Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        SelectionContainer {
                            Text(
                                text = displayText.ifBlank { stringResource(R.string.logs_empty) },
                                color = androidx.compose.ui.graphics.Color(0xFFDCE3EE),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                modifier = Modifier.fillMaxSize().verticalScroll(scroll)
                            )
                        }
                    }
                }
            }
        }
    }

    // Confirm delete selected
    if (confirmDeleteSelected) {
        AlertDialog(
            onDismissRequest = { confirmDeleteSelected = false },
            title = { Text(stringResource(R.string.logs_delete_confirm_title)) },
            text = { Text(stringResource(R.string.logs_delete_confirm_msg, selectedPaths.size)) },
            confirmButton = {
                Button(onClick = {
                    val targets = selectedPaths.toSet()
                    confirmDeleteSelected = false
                    scope.launch(Dispatchers.IO) {
                        var deleted = 0
                        for (p in targets) {
                            val f = File(p)
                            runCatching { if (f.isFile && f.delete()) deleted++ }
                        }
                        withContext(Dispatchers.Main) {
                            selectedPaths = emptySet()
                            if (selectedFilePath != null && selectedFilePath in targets) selectedFilePath = null
                            reloadCounter++
                            UiNotifier.success(context.getString(R.string.logs_deleted_done, deleted))
                        }
                    }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteSelected = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    // Confirm clear all logs
    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text(stringResource(R.string.logs_clear_all_files)) },
            text = { Text(stringResource(R.string.logs_clear_all_confirm_msg)) },
            confirmButton = {
                Button(onClick = {
                    val targets = logFiles.map { it.file }
                    confirmClearAll = false
                    scope.launch(Dispatchers.IO) {
                        for (f in targets) runCatching { if (f.isFile) f.delete() }
                        withContext(Dispatchers.Main) {
                            LauncherLogBuffer.clear()
                            RunningGameTracker.clearLastReport()
                            showUncleanCard = false
                            selectedPaths = emptySet()
                            selectedFilePath = null
                            reloadCounter++
                            UiNotifier.success(context.getString(R.string.logs_cleared_done))
                        }
                    }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirmClearAll = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    // Report to developer dialog
    if (reportDialogOpen) {
        ReportDeveloperDialog(
            vm = vm,
            logFiles = logFiles,
            initialSelectedPaths = selectedPaths,
            currentViewingPath = selectedFilePath,
            onDismiss = { reportDialogOpen = false }
        )
    }
}

@Composable
private fun ReportDeveloperDialog(
    vm: LauncherViewModel,
    logFiles: List<LogFileEntry>,
    initialSelectedPaths: Set<String>,
    currentViewingPath: String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var checkedIds by remember {
        mutableStateOf(
            when {
                initialSelectedPaths.isNotEmpty() -> initialSelectedPaths
                currentViewingPath != null && logFiles.any { it.id == currentViewingPath } -> setOf(currentViewingPath)
                else -> logFiles.filter { it.label.contains("vm_stdout") || it.label.contains("last_log") }.take(2).map { it.id }.toSet()
            }
        )
    }
    var description by remember { mutableStateOf("") }
    var building by remember { mutableStateOf(false) }

    // Generated result state
    var generatedZip by remember { mutableStateOf<File?>(null) }
    var publicCopyPath by remember { mutableStateOf<String?>(null) }

    val selectedFiles = logFiles.filter { it.id in checkedIds }
    val totalBytes = selectedFiles.sumOf { it.size }

    AlertDialog(
        onDismissRequest = { if (!building) onDismiss() },
        title = {
            Text(stringResource(R.string.report_dialog_title) + if (generatedZip != null) " • ✓" else "")
        },
        text = {
            Column(modifier = Modifier.widthIn(min = 420.dp, max = 580.dp)) {
                if (generatedZip == null) {
                    // Step 1: select files & write description
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.report_select_files_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        CompactFilterPill(selected = false, onClick = { checkedIds = logFiles.map { it.id }.toSet() }, label = stringResource(R.string.logs_select_all))
                        Spacer(Modifier.width(6.dp))
                        CompactFilterPill(selected = false, onClick = { checkedIds = emptySet() }, label = stringResource(R.string.logs_select_none))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${stringResource(R.string.logs_selected_count, checkedIds.size)} • ${stringResource(R.string.report_total_size)}: ${VersionUtil.formatBytes(totalBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        LazyColumn(modifier = Modifier.heightIn(max = 140.dp).padding(horizontal = 6.dp)) {
                            items(logFiles, key = { it.id }) { entry ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        checkedIds = if (checkedIds.contains(entry.id)) checkedIds - entry.id else checkedIds + entry.id
                                    }
                                ) {
                                    Checkbox(
                                        checked = checkedIds.contains(entry.id),
                                        onCheckedChange = { c -> checkedIds = if (c) checkedIds + entry.id else checkedIds - entry.id },
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Text(entry.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Spacer(Modifier.width(6.dp))
                                    Text(VersionUtil.formatBytes(entry.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            item {
                                Text(
                                    "• ${stringResource(R.string.logs_live)} (LauncherLogBuffer, auto included)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 4.dp, horizontal = 6.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text(stringResource(R.string.report_desc_label)) },
                        placeholder = { Text(stringResource(R.string.report_desc_hint), style = MaterialTheme.typography.labelSmall) },
                        minLines = 3,
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    // Step 2: packaged result -> send via share or GitHub
                    val zipFile = generatedZip!!
                    Text(
                        text = stringResource(R.string.report_pack_and_share) + " ✓  (${VersionUtil.formatBytes(zipFile.length())})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.report_saved_at, publicCopyPath ?: zipFile.absolutePath),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactActionButton(
                            text = stringResource(R.string.copy),
                            onClick = {
                                clipboard.setText(AnnotatedString(publicCopyPath ?: zipFile.absolutePath))
                                UiNotifier.success(context.getString(R.string.logs_copied), durationMs = 1500)
                            },
                            primary = false,
                            height = 30.dp
                        )
                        CompactActionButton(
                            text = stringResource(R.string.report_copy_email),
                            onClick = {
                                clipboard.setText(AnnotatedString(BugReportBuilder.DEVELOPER_EMAIL))
                                UiNotifier.success(context.getString(R.string.report_email_copied, BugReportBuilder.DEVELOPER_EMAIL))
                            },
                            primary = false,
                            height = 30.dp
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "• 开发者邮箱：" + BugReportBuilder.DEVELOPER_EMAIL + "\n• 通过 QQ / 微信 / 邮箱发送 zip 给开发者；或点下方 GitHub 按钮在网页附件区上传该 zip。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (generatedZip == null) {
                    Button(
                        enabled = !building,
                        onClick = {
                            if (building) return@Button
                            building = true
                            scope.launch(Dispatchers.IO) {
                                try {
                                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                    val zipName = "veimind-report-$stamp.zip"
                                    val cacheZip = File(context.cacheDir, "reports/$zipName")
                                    val deviceInfo = buildString {
                                        appendLine("Launcher version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                                        appendLine("Package: ${context.packageName}")
                                        appendLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                                        appendLine("Android SDK: ${android.os.Build.VERSION.SDK_INT} (${android.os.Build.VERSION.RELEASE})")
                                        appendLine("Supported ABIs: ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
                                        appendLine("Instances count: ${vm.instances.value.size}")
                                        appendLine("Selected files count: ${selectedFiles.size}")
                                    }
                                    val filesToPack = ArrayList<Pair<String, File>>()
                                    for (entry in selectedFiles) {
                                        filesToPack.add(Pair(entry.label, entry.file))
                                    }
                                    // Also include current in-memory launcher log buffer snapshot
                                    val memLog = File(context.cacheDir, "reports/launcher-memory-log-${stamp}.txt")
                                    runCatching {
                                        memLog.writeText(vmLogsSnapshot(context), Charsets.UTF_8)
                                        if (memLog.length() > 0L) {
                                            filesToPack.add(Pair("launcher_live_buffer.log", memLog))
                                        }
                                    }

                                    BugReportBuilder.buildReportZip(cacheZip, description, deviceInfo, filesToPack)

                                    // Copy zip to public external app dir so user can find it in file manager easily
                                    val pubRoot = copyReportZipToPublicDir(context, zipName, cacheZip)
                                    publicCopyPath = pubRoot ?: cacheZip.absolutePath

                                    withContext(Dispatchers.Main) {
                                        generatedZip = cacheZip
                                        building = false
                                    }
                                } catch (t: Throwable) {
                                    withContext(Dispatchers.Main) {
                                        building = false
                                        UiNotifier.error(context.getString(R.string.operation_failed, t.message ?: ""))
                                    }
                                }
                            }
                        }
                    ) { Text(if (building) stringResource(R.string.report_building) else stringResource(R.string.report_pack_and_share)) }
                } else {
                    val zipFile = generatedZip!!
                    OutlinedButton(onClick = {
                        // Open GitHub issue page pre-filled with description
                        val url = BugReportBuilder.buildIssueUrl(description)
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                        }
                    }) { Text(stringResource(R.string.report_pack_github)) }

                    Button(onClick = {
                        // System share sheet via FileProvider with user description & zip attachment
                        runCatching {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zipFile)
                            clipboard.setText(AnnotatedString(BugReportBuilder.DEVELOPER_EMAIL))
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "application/zip"
                                putExtra(Intent.EXTRA_SUBJECT, "VeiMind Bug Report - ${BuildConfig.VERSION_NAME}")
                                putExtra(Intent.EXTRA_TEXT, stringResourcePlain(context, description))
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(send, context.getString(R.string.logs_report_developer)))
                            UiNotifier.success(context.getString(R.string.report_packed_share_tip, BugReportBuilder.DEVELOPER_EMAIL), durationMs = 6000L)
                        }.onFailure { e ->
                            UiNotifier.error(context.getString(R.string.operation_failed, e.message ?: ""))
                        }
                    }) { Text(stringResource(R.string.report_share_via_app)) }
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !building, onClick = onDismiss) {
                Text(stringResource(if (generatedZip != null) R.string.close else R.string.cancel))
            }
        }
    )
}

private fun stringResourcePlain(context: android.content.Context, desc: String): String =
    "问题描述:\n${desc.trim().ifBlank { "(see zip)" }}\n\n开发者邮箱: ${BugReportBuilder.DEVELOPER_EMAIL}"

private fun vmLogsSnapshot(context: android.content.Context): String = LauncherLogBuffer.logs.value.joinToString("\n")
private fun copyReportZipToPublicDir(context: android.content.Context, zipName: String, srcZip: File): String? {
    return runCatching {
        val root = PublicDataStorage.publicAppRoot(context) ?: return null
        val reportsDir = File(root, "reports").apply { mkdirs() }
        val dest = File(reportsDir, zipName)
        srcZip.copyTo(dest, overwrite = true)
        dest.absolutePath
    }.getOrNull()
}

private fun collectLogFiles(instances: List<io.github.veibai.vml.data.model.GameInstance>, context: android.content.Context): List<LogFileEntry> {
    val result = ArrayList<LogFileEntry>()
    for (inst in instances) {
        val dataDir = inst.resolveDataDir(context)
        val candidates = mutableListOf(
            File(dataDir, "vm_stdout.log"),
            File(dataDir, "last_log.txt"),
            File(dataDir, ".local/share/Mindustry/last_log.txt")
        )
        dataDir.listFiles { f -> f.isFile && f.name.startsWith("hs_err_pid") && f.name.endsWith(".log") }
            ?.sortedByDescending { it.lastModified() }?.take(3)?.let { candidates.addAll(it) }
        File(dataDir, "crashes").listFiles()?.filter { it.isFile && it.extension.equals("txt", true) }
            ?.sortedByDescending { it.lastModified() }?.take(6)?.let { candidates.addAll(it) }
        val mindLocalDir = File(dataDir, ".local/share/Mindustry")
        mindLocalDir.listFiles { f -> f.isFile && f.name.startsWith("crash_") && f.extension.equals("txt", true) }
            ?.sortedByDescending { it.lastModified() }?.take(3)?.let { candidates.addAll(it) }
        File(mindLocalDir, "crashes").listFiles { f -> f.isFile && f.extension.equals("txt", true) }
            ?.sortedByDescending { it.lastModified() }?.take(3)?.let { candidates.addAll(it) }
        for (f in candidates.distinctBy { it.absolutePath }) {
            if (f.isFile) {
                result.add(
                    LogFileEntry(
                        id = f.absolutePath,
                        label = "${inst.displayName} • " + when (f.parentFile?.name) {
                            "crashes" -> "crashes/${f.name}"
                            "Mindustry" -> ".local/share/Mindustry/${f.name}"
                            else -> f.name
                        },
                        file = f,
                        size = f.length()
                    )
                )
            }
        }
    }
    return result.sortedByDescending { it.file.lastModified() }
}

