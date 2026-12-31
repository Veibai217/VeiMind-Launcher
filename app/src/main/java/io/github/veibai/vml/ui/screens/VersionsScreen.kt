@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.veibai.vml.ui.screens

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.Fuzzy
import io.github.veibai.vml.core.util.Pagination
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.data.model.GameRelease
import io.github.veibai.vml.ui.common.EmptyState
import io.github.veibai.vml.ui.common.PagerBar
import io.github.veibai.vml.ui.vm.LauncherViewModel

@Composable
fun VersionsScreen(vm: LauncherViewModel) {
    val listState by vm.versionList.collectAsState()
    val query by vm.versionQuery.collectAsState()
    val filter by vm.versionFilter.collectAsState()
    val page by vm.versionPage.collectAsState()
    val pageSize by vm.versionPageSize.collectAsState()
    val instances by vm.instances.collectAsState()
    val tasks by vm.downloadTasks.collectAsState()

    var changelogFor by remember { mutableStateOf<GameRelease?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importLocalJarFromUri(uri)
    }

    val installedTags = remember(instances) { instances.map { it.tagName.lowercase() }.toSet() }

    val filtered = remember(listState.releases, query, filter, installedTags) {
        var base = listState.releases
        base = when (filter) {
            "stable" -> base.filter { it.isStableTag }
            "beta" -> base.filter { !it.isStableTag || it.prerelease }
            "installed" -> base.filter { r ->
                installedTags.contains(r.tagName.lowercase()) || installedTags.contains(r.tagName.removePrefix("v").lowercase())
            }
            else -> base
        }
        Fuzzy.filterAndRank(query, base) { r ->
            "${r.tagName} ${r.name} ${VersionUtil.extractBuildNumber(r.tagName)?.toString()?.replace(".", "") ?: ""}"
        }
    }

    val pageResult = remember(filtered, page, pageSize) { Pagination.paginate(filtered, page, pageSize) }
    LaunchedEffectSanitizePage(pageResult.pageIndex, page) { safePage -> vm.versionPage.value = safePage }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp)) {
        // Search + actions row
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.versionQuery.value = it; vm.versionPage.value = 0 },
                placeholder = { Text(stringResource(R.string.versions_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.versionQuery.value = "" }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*", "application/java-archive")) }) {
                Text(stringResource(R.string.versions_import_local_jar), maxLines = 1)
            }
            IconButton(onClick = { vm.refreshVersions() }) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.versions_refresh))
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Filter chips + count row
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val filters = listOf(
                "all" to stringResource(R.string.versions_filter_all),
                "stable" to stringResource(R.string.versions_filter_stable),
                "beta" to stringResource(R.string.versions_filter_beta),
                "installed" to stringResource(R.string.versions_filter_installed)
            )
            for ((id, label) in filters) {
                FilterChip(
                    selected = filter == id,
                    onClick = { vm.versionFilter.value = id; vm.versionPage.value = 0 },
                    label = { Text(label) }
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.versions_found_count, filtered.size) + "  •  " + stringResource(R.string.versions_installed_count, instances.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (listState.usingCache || listState.usingFallbackSource || listState.error != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = when {
                    listState.usingCache -> stringResource(R.string.mods_cache_used)
                    listState.usingFallbackSource -> stringResource(R.string.versions_official_source) + " (mirror/tag list)"
                    else -> listState.error.orEmpty()
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (listState.loading && filtered.isEmpty()) {
            Column(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.5f))
                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodyMedium)
            }
        } else if (pageResult.items.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(
                    title = stringResource(R.string.versions_empty),
                    subtitle = stringResource(R.string.versions_empty_desc),
                    actionLabel = stringResource(R.string.versions_refresh),
                    onAction = { vm.refreshVersions() }
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                items(pageResult.items, key = { it.tagName + "_" + it.htmlUrl.hashCode() }) { release ->
                    val activeTask = tasks.firstOrNull { it.kind == io.github.veibai.vml.download.DownloadKind.GAME_JAR && it.title == "Mindustry ${release.tagName}" && it.isActive }
                    val alreadyInstalled = installedTags.contains(release.tagName.lowercase()) || installedTags.contains(release.tagName.removePrefix("v").lowercase())
                    VersionCardItem(
                        release = release,
                        installed = alreadyInstalled,
                        downloading = activeTask != null,
                        onDownload = { vm.installVersion(release) },
                        onShowChangelog = { changelogFor = release }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        PagerBar(
            pageInfoText = stringResource(R.string.versions_page_info, pageResult.currentPageNumber, pageResult.totalPages, pageResult.totalItems),
            hasPrevious = pageResult.hasPrevious,
            hasNext = pageResult.hasNext,
            currentPageZeroBased = pageResult.pageIndex,
            totalPages = pageResult.totalPages,
            onPrev = { vm.versionPage.value = (pageResult.pageIndex - 1).coerceAtLeast(0) },
            onNext = { vm.versionPage.value = (pageResult.pageIndex + 1).coerceAtMost((pageResult.totalPages - 1).coerceAtLeast(0)) },
            onJumpPage = { p -> vm.versionPage.value = p },
            pageSize = pageSize,
            onPageSizeChange = { sz -> vm.versionPageSize.value = sz; vm.versionPage.value = 0 }
        )
    }

    val ch = changelogFor
    if (ch != null) {
        AlertDialog(
            onDismissRequest = { changelogFor = null },
            title = { Text(ch.tagName + " • " + ch.name) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(ch.body.ifBlank { ch.htmlUrl }, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = { vm.installVersion(ch); changelogFor = null }) {
                    Text(stringResource(R.string.versions_download_jar))
                }
            },
            dismissButton = {
                TextButton(onClick = { changelogFor = null }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}

@Composable
private fun LaunchedEffectSanitizePage(pageIndex: Int, requestedPage: Int, onFix: (Int) -> Unit) {
    androidx.compose.runtime.LaunchedEffect(pageIndex, requestedPage) {
        if (pageIndex != requestedPage) onFix(pageIndex)
    }
}

@Composable
private fun VersionCardItem(
    release: GameRelease,
    installed: Boolean,
    downloading: Boolean,
    onDownload: () -> Unit,
    onShowChangelog: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (installed) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = release.tagName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                AssistChip(
                    onClick = {},
                    enabled = false,
                    label = {
                        Text(
                            if (release.isStableTag) stringResource(R.string.versions_stable) else stringResource(R.string.versions_prerelease),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                )
            }
            Text(
                text = release.name.takeIf { it.isNotBlank() && it != release.tagName } ?: "Mindustry Java",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    val assetSize = release.jarAsset?.size ?: 0L
                    Text(
                        text = VersionUtil.formatIsoShort(release.publishedAt) +
                            if (assetSize > 0) " • ${VersionUtil.formatBytes(assetSize)}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (release.body.isNotBlank()) {
                    TextButton(onClick = onShowChangelog) {
                        Text(stringResource(R.string.versions_view_changelog), style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                Button(onClick = onDownload, enabled = !downloading) {
                    Text(
                        when {
                            downloading -> stringResource(R.string.loading)
                            installed -> stringResource(R.string.versions_redownload)
                            else -> stringResource(R.string.versions_download_jar)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
