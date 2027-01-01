@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.veibai.vml.ui.common.VmlCard
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.ModFilter
import io.github.veibai.vml.core.util.Pagination
import io.github.veibai.vml.data.model.ModCategory
import io.github.veibai.vml.data.model.ModListing
import io.github.veibai.vml.data.model.ModQuery
import io.github.veibai.vml.ui.common.CompactActionButton
import io.github.veibai.vml.ui.common.CompactFilterPill
import io.github.veibai.vml.ui.common.CompactSearchField
import io.github.veibai.vml.ui.common.EmptyState
import io.github.veibai.vml.ui.common.PagerBar
import io.github.veibai.vml.ui.vm.LauncherViewModel

/**
 * Compact landscape mod browser.
 * Combines destination selector into the search row, category pills into one scrollable 28.dp line,
 * and renders adaptive 3~4 column compact cards with a detail dialog (no inline expansion jumps).
 */
@Composable
fun ModsScreen(vm: LauncherViewModel) {
    val indexState by vm.modIndex.collectAsState()
    val instances by vm.instances.collectAsState()
    val text by vm.modQuery.collectAsState()
    val category by vm.modCategory.collectAsState()
    val selectedTag by vm.modSelectedTag.collectAsState()
    val compatibleOnly by vm.modCompatibleOnly.collectAsState()
    val page by vm.modPage.collectAsState()
    val pageSize by vm.modPageSize.collectAsState()
    val targetInstanceId by vm.modTargetInstanceId.collectAsState()
    val toSaf by vm.modDownloadToSaf.collectAsState()
    val resolvingId by vm.resolvingModId.collectAsState()

    val targetInst = instances.firstOrNull { it.id == targetInstanceId } ?: instances.firstOrNull()
    val targetBuild = targetInst?.buildNumber

    val queryModel = remember(text, category, selectedTag, compatibleOnly, targetBuild, toSaf) {
        ModQuery(
            text = text,
            category = category,
            selectedTag = selectedTag,
            compatibleOnly = compatibleOnly && !toSaf,
            targetBuild = targetBuild
        )
    }
    val filtered = remember(indexState.mods, queryModel) { ModFilter.apply(indexState.mods, queryModel) }
    val topTags = remember(indexState.mods) { ModFilter.topTags(indexState.mods, limit = 8) }
    val pageResult = remember(filtered, page, pageSize) { Pagination.paginate(filtered, page, pageSize) }

    LaunchedEffect(pageResult.pageIndex, page) {
        if (pageResult.pageIndex != page) vm.modPage.value = pageResult.pageIndex
    }

    var detailMod by remember { mutableStateOf<ModListing?>(null) }
    var targetMenuOpen by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
        // Row 1: search + compact target dropdown + refresh
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            CompactSearchField(
                value = text,
                onValueChange = { vm.modQuery.value = it; vm.modPage.value = 0 },
                placeholder = stringResource(R.string.mods_search_hint),
                modifier = Modifier.weight(1f)
            )

            Box {
                Surface(
                    modifier = Modifier.height(40.dp).width(248.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (toSaf) 1f else 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { targetMenuOpen = true }.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.mod_target_short) + ":",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (toSaf) stringResource(R.string.mod_save_to_other)
                            else (targetInst?.let { it.displayName } ?: stringResource(R.string.mods_target_version)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }

                DropdownMenu(
                    expanded = targetMenuOpen,
                    onDismissRequest = { targetMenuOpen = false },
                    modifier = Modifier.heightIn(max = 320.dp)
                ) {
                    Text(
                        text = stringResource(R.string.mods_target_version),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                    for (inst in instances) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "${inst.displayName} (${inst.tagName})",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (!toSaf && targetInst?.id == inst.id) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                vm.modDownloadToSaf.value = false
                                vm.modTargetInstanceId.value = inst.id
                                vm.instanceRepo.selectInstance(inst.id)
                                targetMenuOpen = false
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.mods_target_custom_saf),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (toSaf) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            vm.modDownloadToSaf.value = true
                            targetMenuOpen = false
                        }
                    )
                }
            }

            Surface(
                modifier = Modifier.size(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { vm.refreshMods() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.mods_refresh), modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Row 2: category pills + optional tag pills + compat filter + count
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(28.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val cats = listOf(
                    ModCategory.ALL to stringResource(R.string.versions_filter_all),
                    ModCategory.JAVA to stringResource(R.string.mods_filter_java),
                    ModCategory.SCRIPT to stringResource(R.string.mods_filter_script),
                    ModCategory.CONTENT to stringResource(R.string.mods_filter_content),
                    ModCategory.POPULAR to stringResource(R.string.mods_filter_popular)
                )
                for ((cat, label) in cats) {
                    CompactFilterPill(
                        selected = category == cat && selectedTag == null,
                        onClick = { vm.modCategory.value = cat; vm.modSelectedTag.value = null; vm.modPage.value = 0 },
                        label = label
                    )
                }
                for ((tag, count) in topTags.take(6)) {
                    CompactFilterPill(
                        selected = category == ModCategory.TAG && selectedTag == tag,
                        onClick = {
                            if (category == ModCategory.TAG && selectedTag == tag) {
                                vm.modSelectedTag.value = null
                                vm.modCategory.value = ModCategory.ALL
                            } else {
                                vm.modSelectedTag.value = tag
                                vm.modCategory.value = ModCategory.TAG
                            }
                            vm.modPage.value = 0
                        },
                        label = "$tag ($count)"
                    )
                }
                if (!toSaf && targetBuild != null) {
                    CompactFilterPill(
                        selected = compatibleOnly,
                        onClick = { vm.modCompatibleOnly.value = !compatibleOnly; vm.modPage.value = 0 },
                        label = stringResource(R.string.mods_filter_compatible_only)
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.items_count, filtered.size) +
                    if (indexState.usingCache || indexState.error != null) " · " + stringResource(R.string.mods_cache_used) else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (indexState.loading && filtered.isEmpty()) {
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
                    title = stringResource(R.string.mods_empty),
                    subtitle = stringResource(R.string.mods_empty_desc),
                    actionLabel = stringResource(R.string.mods_refresh),
                    onAction = { vm.refreshMods() }
                )
            }
        } else {
            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val widthDp = maxWidth.value
                val columns = when {
                    widthDp >= 1040f -> 4
                    widthDp >= 620f -> 3
                    else -> 2
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(pageResult.items, key = { it.repo }) { mod ->
                        ModCompactCard(
                            mod = mod,
                            vm = vm,
                            resolving = resolvingId == mod.internalName,
                            onDownload = { vm.startModDownload(mod) },
                            onClick = { detailMod = mod }
                        )
                    }
                }
            }
        }

        PagerBar(
            pageInfoText = stringResource(R.string.mods_page_info, pageResult.currentPageNumber, pageResult.totalPages, pageResult.totalItems),
            hasPrevious = pageResult.hasPrevious,
            hasNext = pageResult.hasNext,
            currentPageZeroBased = pageResult.pageIndex,
            totalPages = pageResult.totalPages,
            onPrev = { vm.modPage.value = (pageResult.pageIndex - 1).coerceAtLeast(0) },
            onNext = { vm.modPage.value = (pageResult.pageIndex + 1).coerceAtMost((pageResult.totalPages - 1).coerceAtLeast(0)) },
            onJumpPage = { p -> vm.modPage.value = p },
            pageSize = pageSize,
            onPageSizeChange = { sz -> vm.modPageSize.value = sz; vm.modPage.value = 0 }
        )
    }

    detailMod?.let { mod ->
        val uriHandler = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = { detailMod = null },
            title = { Text(mod.displayName + "  ★ ${mod.stars}") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "${stringResource(R.string.mods_repo)}: ${mod.repo}\n" +
                            "${stringResource(R.string.mods_min_version)}: ${mod.minGameVersion}  •  " +
                            "${stringResource(R.string.mods_last_updated)}: ${mod.lastUpdated.take(10)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(mod.description.ifBlank { "-" }, style = MaterialTheme.typography.bodySmall)
                    if (mod.tags.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(mod.tags.joinToString("  •  "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        runCatching { uriHandler.openUri("https://github.com/${mod.repo}") }
                    }) { Text(stringResource(R.string.open_repo), style = MaterialTheme.typography.labelMedium) }
                    CompactActionButton(
                        text = stringResource(R.string.mods_download),
                        onClick = { vm.startModDownload(mod); detailMod = null },
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { detailMod = null }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}

/** ~96dp compact mod card for 3~4 column grids. */
@Composable
private fun ModCompactCard(
    mod: ModListing,
    vm: LauncherViewModel,
    resolving: Boolean,
    onDownload: () -> Unit,
    onClick: () -> Unit
) {
    val iconBitmap by vm.imageLoader.rememberBitmap(mod.iconUrls)

    VmlCard(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                mod.displayName.firstOrNull()?.uppercase() ?: "M",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    if (iconBitmap != null) {
                        Image(
                            bitmap = iconBitmap!!,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mod.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "★ ${mod.stars} · ${mod.author.ifBlank { mod.repo.substringAfter('/') }}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))
                if (resolving) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                } else {
                    CompactActionButton(
                        text = stringResource(R.string.mods_download),
                        onClick = onDownload,
                        height = 30.dp
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (mod.hasJava) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = if (mod.hasJava) stringResource(R.string.mods_java_label) else stringResource(R.string.mods_script_label),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = "${mod.minGameVersion}+ · ${mod.description}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
