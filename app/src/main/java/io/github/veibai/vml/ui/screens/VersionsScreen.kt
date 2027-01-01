@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.veibai.vml.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.veibai.vml.ui.common.VmlCard
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.GameCompatibility
import io.github.veibai.vml.core.util.Fuzzy
import io.github.veibai.vml.core.util.Pagination
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.data.model.GameRelease
import io.github.veibai.vml.ui.common.CompactActionButton
import io.github.veibai.vml.ui.common.CompactFilterPill
import io.github.veibai.vml.ui.common.CompactSearchField
import io.github.veibai.vml.ui.common.EmptyState
import io.github.veibai.vml.ui.common.PagerBar
import io.github.veibai.vml.ui.vm.LauncherViewModel

/**
 * Compact landscape-first version browser.
 * Optimized for ~390dp tall phone screens: fixed-height controls, 1-line filter row and
 * adaptive compact cards / compact list rows so far more versions are visible per screen.
 */
@Composable
fun VersionsScreen(vm: LauncherViewModel) {
    val listState by vm.versionList.collectAsState()
    val query by vm.versionQuery.collectAsState()
    val filter by vm.versionFilter.collectAsState()
    val page by vm.versionPage.collectAsState()
    val pageSize by vm.versionPageSize.collectAsState()
    val gridView by vm.versionGridView.collectAsState()
    val instances by vm.instances.collectAsState()
    val tasks by vm.downloadTasks.collectAsState()

    var detailFor by remember { mutableStateOf<GameRelease?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importLocalJarFromUri(uri)
    }

    val installedTags = remember(instances) {
        instances.flatMap { listOf(it.tagName.lowercase(), it.tagName.removePrefix("v").lowercase()) }.toSet()
    }

    val filtered = remember(listState.releases, query, filter, installedTags) {
        val base = when (filter) {
            "compatible" -> listState.releases.filter { GameCompatibility.isReleaseTagSupported(it.tagName) }
            "stable" -> listState.releases.filter { it.isStableTag }
            "beta" -> listState.releases.filter { !it.isStableTag || it.prerelease }
            "installed" -> listState.releases.filter { r ->
                installedTags.contains(r.tagName.lowercase()) || installedTags.contains(r.tagName.removePrefix("v").lowercase())
            }
            else -> listState.releases
        }
        Fuzzy.filterAndRank(query, base) { r ->
            "${r.tagName} ${r.name} ${VersionUtil.extractBuildNumber(r.tagName)?.toString()?.replace(".", "") ?: ""}"
        }
    }

    val pageResult = remember(filtered, page, pageSize) { Pagination.paginate(filtered, page, pageSize) }
    LaunchedEffect(pageResult.pageIndex, page) {
        if (pageResult.pageIndex != page) vm.versionPage.value = pageResult.pageIndex
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
        // Row 1: 40.dp search field + import + refresh + view toggle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            CompactSearchField(
                value = query,
                onValueChange = { vm.versionQuery.value = it; vm.versionPage.value = 0 },
                placeholder = stringResource(R.string.versions_search_hint),
                modifier = Modifier.weight(1f)
            )
            CompactActionButton(
                text = stringResource(R.string.versions_import_local_jar),
                onClick = { importLauncher.launch(arrayOf("*/*", "application/java-archive")) },
                primary = false,
                height = 36.dp
            )
            CompactIconBox(onClick = { vm.versionGridView.value = !gridView }) {
                Icon(
                    if (gridView) Icons.Default.List else Icons.Default.Menu,
                    contentDescription = stringResource(if (gridView) R.string.view_list else R.string.view_grid),
                    modifier = Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            CompactIconBox(onClick = { vm.refreshVersions() }) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.versions_refresh),
                    modifier = Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Row 2: compact filter pills + inline counter / status (single 28.dp line)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().height(28.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val filters = listOf(
                    "compatible" to stringResource(R.string.versions_filter_compatible),
                    "all" to stringResource(R.string.versions_filter_all),
                    "stable" to stringResource(R.string.versions_filter_stable),
                    "beta" to stringResource(R.string.versions_filter_beta),
                    "installed" to stringResource(R.string.versions_filter_installed)
                )
                for ((id, label) in filters) {
                    CompactFilterPill(
                        selected = filter == id,
                        onClick = { vm.versionFilter.value = id; vm.versionPage.value = 0 },
                        label = label
                    )
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
            val statusHint = when {
                listState.loading -> stringResource(R.string.loading)
                listState.usingCache -> stringResource(R.string.mods_cache_used)
                listState.error != null -> stringResource(R.string.error_network)
                else -> null
            }
            Text(
                text = stringResource(R.string.versions_found_count, filtered.size) +
                    " · " + stringResource(R.string.versions_installed_count, instances.size) +
                    if (statusHint != null) " · $statusHint" else "",
                style = MaterialTheme.typography.labelSmall,
                color = if (listState.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (listState.loading && filtered.isEmpty()) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.4f))
                Spacer(modifier = Modifier.height(8.dp))
                Text(stringResource(R.string.loading), style = MaterialTheme.typography.labelMedium)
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
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val widthDp = maxWidth.value
                if (gridView) {
                    // >=900dp -> 4 columns, >=600dp -> 3 columns, else 2 columns
                    val columns = when {
                        widthDp >= 960f -> 4
                        widthDp >= 600f -> 3
                        else -> 2
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 4.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(pageResult.items, key = { it.tagName + "_" + it.htmlUrl.hashCode() }) { release ->
                            val activeTask = tasks.firstOrNull {
                                it.kind == io.github.veibai.vml.download.DownloadKind.GAME_JAR &&
                                    it.title == "Mindustry ${release.tagName}" && it.isActive
                            }
                            val alreadyInstalled = installedTags.contains(release.tagName.lowercase()) ||
                                installedTags.contains(release.tagName.removePrefix("v").lowercase())
                            VersionCompactCard(
                                release = release,
                                installed = alreadyInstalled,
                                downloading = activeTask != null,
                                onDownload = { vm.installVersion(release) },
                                onClickInfo = { detailFor = release }
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        contentPadding = PaddingValues(bottom = 4.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(pageResult.items, key = { it.tagName + "_" + it.htmlUrl.hashCode() }) { release ->
                            val activeTask = tasks.firstOrNull {
                                it.kind == io.github.veibai.vml.download.DownloadKind.GAME_JAR &&
                                    it.title == "Mindustry ${release.tagName}" && it.isActive
                            }
                            val alreadyInstalled = installedTags.contains(release.tagName.lowercase()) ||
                                installedTags.contains(release.tagName.removePrefix("v").lowercase())
                            VersionCompactRow(
                                release = release,
                                installed = alreadyInstalled,
                                downloading = activeTask != null,
                                onDownload = { vm.installVersion(release) },
                                onClick = { detailFor = release }
                            )
                        }
                    }
                }
            }
        }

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

    val detail = detailFor
    if (detail != null) {
        val assetSize = detail.jarAsset?.size ?: 0L
        AlertDialog(
            onDismissRequest = { detailFor = null },
            title = {
                Text(detail.tagName + " · " + stringResource(if (detail.isStableTag) R.string.versions_stable else R.string.versions_prerelease))
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (!GameCompatibility.isReleaseTagSupported(detail.tagName)) {
                        Text(
                            text = stringResource(R.string.versions_incompat_dialog_msg),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    Text(
                        text = VersionUtil.formatIsoShort(detail.publishedAt) +
                            (if (assetSize > 0) "  •  ${VersionUtil.formatBytes(assetSize)}" else "") +
                            (if (detail.name.isNotBlank() && detail.name != detail.tagName) "\n${detail.name}" else ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = detail.body.ifBlank { stringResource(R.string.versions_official_source) },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                CompactActionButton(
                    text = stringResource(if (GameCompatibility.isReleaseTagSupported(detail.tagName)) R.string.versions_download_jar else R.string.versions_unsupported_short),
                    enabled = GameCompatibility.isReleaseTagSupported(detail.tagName),
                    onClick = { vm.installVersion(detail); detailFor = null },
                    modifier = Modifier.padding(end = 4.dp)
                )
            },
            dismissButton = {
                TextButton(onClick = { detailFor = null }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}

@Composable
private fun CompactIconBox(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.size(36.dp),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box(
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) { content() }
    }
}

@Composable
private fun StableBadge(stable: Boolean) {
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = if (stable) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = stringResource(if (stable) R.string.versions_stable else R.string.versions_prerelease),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = if (stable) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            maxLines = 1
        )
    }
}


@Composable
private fun IncompatBadge() {
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
    ) {
        Text(
            text = stringResource(R.string.versions_unsupported_short),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            maxLines = 1
        )
    }
}

/** ~84dp compact version card for 3~4 column landscape grids. */
@Composable
private fun VersionCompactCard(
    release: GameRelease,
    installed: Boolean,
    downloading: Boolean,
    onDownload: () -> Unit,
    onClickInfo: () -> Unit
) {
    VmlCard(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (installed) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            else MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth(),
        onClick = onClickInfo
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = release.tagName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(4.dp))
                if (!GameCompatibility.isReleaseTagSupported(release.tagName)) {
                    IncompatBadge()
                } else {
                    if (GameCompatibility.isReleaseTagSupported(release.tagName)) {
                StableBadge(release.isStableTag)
            } else {
                IncompatBadge()
            }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            val assetSize = release.jarAsset?.size ?: 0L
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = (if (assetSize > 0) VersionUtil.formatBytes(assetSize) + " · " else "") + VersionUtil.formatIsoShort(release.publishedAt),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(4.dp))
                if (downloading) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                } else {
                    val supported = GameCompatibility.isReleaseTagSupported(release.tagName)
                    CompactActionButton(
                        text = stringResource(if (supported) R.string.download else R.string.versions_unsupported_short),
                        onClick = onDownload,
                        enabled = supported,
                        primary = supported,
                        height = 30.dp,
                        modifier = Modifier
                    )
                }
            }
        }
    }
}

/** ~44dp compact list row showing 5+ versions per screen. */
@Composable
private fun VersionCompactRow(
    release: GameRelease,
    installed: Boolean,
    downloading: Boolean,
    onDownload: () -> Unit,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (installed) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp).height(32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = release.tagName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(88.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            StableBadge(release.isStableTag)
            val assetSize = release.jarAsset?.size ?: 0L
            Text(
                text = VersionUtil.formatIsoShort(release.publishedAt) + (if (assetSize > 0) " · ${VersionUtil.formatBytes(assetSize)}" else "") +
                    (if (release.name.isNotBlank() && release.name != release.tagName) "  •  ${release.name}" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (release.body.isNotBlank()) {
                IconButton(onClick = onClick, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Info, contentDescription = stringResource(R.string.versions_view_changelog), modifier = Modifier.size(16.dp))
                }
            }
            if (downloading) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            } else {
                val supported = GameCompatibility.isReleaseTagSupported(release.tagName)
                CompactActionButton(
                    text = stringResource(if (supported) R.string.download else R.string.versions_unsupported_short),
                    onClick = onDownload,
                    enabled = supported,
                    primary = supported,
                    height = 30.dp
                )
            }
        }
    }
}
