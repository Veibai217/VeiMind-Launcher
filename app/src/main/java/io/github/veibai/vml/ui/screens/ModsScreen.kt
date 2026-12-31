@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.veibai.vml.R
import io.github.veibai.vml.core.util.ModFilter
import io.github.veibai.vml.core.util.Pagination
import io.github.veibai.vml.core.util.VersionUtil
import io.github.veibai.vml.data.model.ModCategory
import io.github.veibai.vml.data.model.ModListing
import io.github.veibai.vml.data.model.ModQuery
import io.github.veibai.vml.ui.common.EmptyState
import io.github.veibai.vml.ui.common.PagerBar
import io.github.veibai.vml.ui.common.SimpleDropdown
import io.github.veibai.vml.ui.vm.LauncherViewModel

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

    val queryModel = remember(text, category, selectedTag, compatibleOnly, targetBuild) {
        ModQuery(
            text = text,
            category = category,
            selectedTag = selectedTag,
            compatibleOnly = compatibleOnly,
            targetBuild = targetBuild
        )
    }
    val filtered = remember(indexState.mods, queryModel) { ModFilter.apply(indexState.mods, queryModel) }
    val topTags = remember(indexState.mods) { ModFilter.topTags(indexState.mods, limit = 12) }
    val pageResult = remember(filtered, page, pageSize) { Pagination.paginate(filtered, page, pageSize) }

    LaunchedPageClamp(pageResult.pageIndex, page) { vm.modPage.value = it }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp)) {
        // Search row
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { vm.modQuery.value = it; vm.modPage.value = 0 },
                placeholder = { Text(stringResource(R.string.mods_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (text.isNotEmpty()) {
                        IconButton(onClick = { vm.modQuery.value = ""; vm.modPage.value = 0 }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.clear))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { vm.refreshMods() }) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.mods_refresh))
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Category chips row
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val cats = listOf(
                Triple(ModCategory.ALL, null, stringResource(R.string.versions_filter_all)),
                Triple(ModCategory.JAVA, null, stringResource(R.string.mods_filter_java)),
                Triple(ModCategory.SCRIPT, null, stringResource(R.string.mods_filter_script)),
                Triple(ModCategory.CONTENT, null, stringResource(R.string.mods_filter_content)),
                Triple(ModCategory.POPULAR, null, stringResource(R.string.mods_filter_popular))
            )
            for ((cat, tag, label) in cats) {
                FilterChip(
                    selected = category == cat && selectedTag == tag,
                    onClick = { vm.modCategory.value = cat; vm.modSelectedTag.value = tag; vm.modPage.value = 0 },
                    label = { Text(label) }
                )
            }
            for ((tag, count) in topTags) {
                FilterChip(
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
                    label = { Text("$tag ($count)", style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Destination row (target version or custom SAF location)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(stringResource(R.string.mods_target_label) + ":", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilterChip(
                selected = !toSaf,
                onClick = { vm.modDownloadToSaf.value = false },
                label = { Text(stringResource(R.string.mods_target_version), style = MaterialTheme.typography.labelSmall) }
            )
            FilterChip(
                selected = toSaf,
                onClick = { vm.modDownloadToSaf.value = true },
                label = { Text(stringResource(R.string.mods_target_custom_saf), style = MaterialTheme.typography.labelSmall) }
            )

            if (!toSaf && instances.isNotEmpty()) {
                SimpleDropdown(
                    label = null,
                    options = instances,
                    selected = targetInst ?: instances.first(),
                    optionLabel = { "${it.displayName} (${it.tagName})" },
                    onSelect = { vm.modTargetInstanceId.value = it.id; vm.instanceRepo.selectInstance(it.id) },
                    modifier = Modifier.width(230.dp)
                )
                FilterChip(
                    selected = compatibleOnly,
                    onClick = { vm.modCompatibleOnly.value = !compatibleOnly },
                    enabled = targetBuild != null,
                    label = { Text(stringResource(R.string.mods_filter_compatible_only), style = MaterialTheme.typography.labelSmall) }
                )
            } else if (toSaf) {
                Text(
                    text = stringResource(R.string.mods_target_picked_saf),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Text(
                text = stringResource(R.string.items_count, filtered.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (indexState.error != null || indexState.usingCache) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (indexState.usingCache) stringResource(R.string.mods_cache_used) else stringResource(R.string.mods_load_failed),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (indexState.loading && filtered.isEmpty()) {
            Column(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.5f))
                Spacer(modifier = Modifier.height(8.dp))
                Text(stringResource(R.string.loading))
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
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                items(pageResult.items, key = { it.repo }) { mod ->
                    ModCardItem(
                        mod = mod,
                        vm = vm,
                        resolving = resolvingId == mod.internalName,
                        onDownload = { vm.startModDownload(mod) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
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
}

@Composable
private fun LaunchedPageClamp(pageIndex: Int, requestedPage: Int, onFix: (Int) -> Unit) {
    androidx.compose.runtime.LaunchedEffect(pageIndex, requestedPage) {
        if (pageIndex != requestedPage) onFix(pageIndex)
    }
}

@Composable
private fun ModCardItem(
    mod: ModListing,
    vm: LauncherViewModel,
    resolving: Boolean,
    onDownload: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val iconBitmap by vm.imageLoader.rememberBitmap(mod.iconUrls)

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.clickable { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                mod.displayName.firstOrNull()?.uppercase() ?: "M",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    if (iconBitmap != null) {
                        Image(
                            bitmap = iconBitmap!!,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mod.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "★ ${mod.stars}  •  ${mod.author.ifBlank { mod.repo }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (resolving) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                } else {
                    androidx.compose.material3.Button(
                        onClick = { onDownload() },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(stringResource(R.string.mods_download), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (mod.hasJava) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = if (mod.hasJava) stringResource(R.string.mods_java_label) else stringResource(R.string.mods_script_label),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.mods_min_version) + ": ${mod.minGameVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = mod.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) 10 else 2,
                overflow = TextOverflow.Ellipsis
            )
            if (expanded) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = mod.repo + (if (mod.tags.isNotEmpty()) "  •  " + mod.tags.joinToString(", ") else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
