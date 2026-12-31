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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.LauncherLogBuffer
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.ui.notify.UiNotifier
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
    val instances by vm.instances.collectAsState()
    val liveLogs by LauncherLogBuffer.logs.collectAsState()

    var reloadCounter by remember { mutableStateOf(0) }
    val uncleanExit = remember(reloadCounter) { io.github.veibai.vml.runtime.RunningGameTracker.peekUncleanExit(context) }
    val uncleanReport = remember(uncleanExit, reloadCounter) {
        uncleanExit?.let { io.github.veibai.vml.runtime.RunningGameTracker.buildCrashReportFromDisk(it.dataDir) }
    }
    var showUncleanCard by remember { mutableStateOf(uncleanExit != null) }
    var selectedFilePath by remember {
        mutableStateOf<String?>(null)
    }
    var fileContent by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("") }
    var autoScroll by remember { mutableStateOf(true) }

    val logFiles = remember(instances, reloadCounter) {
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
            val crashDir = File(dataDir, "crashes")
            crashDir.listFiles()?.filter { it.isFile && it.extension.equals("txt", true) }?.sortedByDescending { it.lastModified() }?.take(6)?.let {
                candidates.addAll(it)
            }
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
        result.sortedByDescending { it.file.lastModified() }
    }

    LaunchedEffect(selectedFilePath, reloadCounter) {
        val path = selectedFilePath
        if (path != null) {
            fileContent = withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(path)
                    if (!f.isFile) return@runCatching ""
                    // Read last 400 KB to keep rendering smooth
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

    // Auto-select newest crash log if present on first entry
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
                        io.github.veibai.vml.runtime.RunningGameTracker.clearLastReport()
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
        // Left source selector
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxHeight().width(290.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.logs_instance_logs), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = { reloadCounter++ }) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item(key = "live") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selectedFilePath == null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().clickable { selectedFilePath = null }
                        ) {
                            Text(
                                stringResource(R.string.logs_live),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    items(logFiles, key = { it.id }) { entry ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selectedFilePath == entry.id) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().clickable { selectedFilePath = entry.id }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(entry.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${VersionUtil.formatBytes(entry.size)} • ${SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(entry.file.lastModified()))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Right log viewer
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    placeholder = { Text(stringResource(R.string.logs_filter_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = {
                    clipboard.setText(AnnotatedString(displayText))
                    UiNotifier.success(context.getString(R.string.logs_copied), durationMs = 1500)
                }) { Text(stringResource(R.string.logs_copy_all)) }

                OutlinedButton(onClick = {
                    exportContent = displayText
                    exportLauncher.launch("veimind-log-${System.currentTimeMillis()}.txt")
                }) { Text(stringResource(R.string.logs_export)) }

                TextButton(onClick = {
                    if (selectedFilePath == null) LauncherLogBuffer.clear() else fileContent = ""
                }) { Text(stringResource(R.string.logs_clear)) }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = autoScroll, onCheckedChange = { autoScroll = it })
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.logs_auto_scroll), style = MaterialTheme.typography.labelSmall)
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = { reloadCounter++ }) { Text(stringResource(R.string.logs_refresh)) }
            }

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
}    }

