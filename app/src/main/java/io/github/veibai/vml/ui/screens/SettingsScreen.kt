@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.veibai.vml.BuildConfig
import io.github.veibai.vml.R
import io.github.veibai.vml.ui.common.BrandLogo
import io.github.veibai.vml.ui.common.SectionCard
import io.github.veibai.vml.ui.common.findActivity
import io.github.veibai.vml.ui.notify.UiNotifier
import io.github.veibai.vml.ui.vm.LauncherViewModel
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    vm: LauncherViewModel,
    onOpenPermissionSettings: (String) -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsState()
    val updateState by vm.updateState.collectAsState()

    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importCustomLogo(uri)
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importCustomFont(uri)
    }

    var hexInput by remember { mutableStateOf(String.format("#%06X", settings.themeSeedColor and 0xFFFFFF)) }
    var updateRepoInput by remember(settings.updateRepo) { mutableStateOf(settings.updateRepo) }
    var fontScaleLocal by remember(settings.fontScale) { mutableStateOf(settings.fontScale) }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Left column
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Custom icon card
            SectionCard(title = stringResource(R.string.set_app_icon), subtitle = stringResource(R.string.set_app_icon_desc)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrandLogo(size = 54.dp, settingsStore = vm.settingsStore)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { iconPicker.launch(arrayOf("image/*")) }) {
                                Text(stringResource(R.string.set_import_icon), maxLines = 1)
                            }
                            OutlinedButton(onClick = { vm.resetCustomLogo() }) {
                                Text(stringResource(R.string.set_clear_custom_icon), maxLines = 1)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))

                Text(stringResource(R.string.set_preset_icons), style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val swatches = listOf(
                        Color(0xFFFFFFFF) to 0,
                        Color(0xFFDBEAFE) to 1,
                        Color(0xFFD1FAE5) to 2,
                        Color(0xFFEDE9FE) to 3,
                        Color(0xFFFEF3C7) to 4
                    )
                    for ((bg, idx) in swatches) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .border(
                                    width = if (settings.iconAliasIndex == idx) 2.5.dp else 1.dp,
                                    color = if (settings.iconAliasIndex == idx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { vm.selectPresetIcon(idx) },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color(0xFF1E293B))
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(onClick = { vm.pinCustomIconShortcut() }) {
                    Text(stringResource(R.string.set_pin_shortcut))
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.set_shortcut_tip),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Theme color card
            SectionCard(title = stringResource(R.string.set_theme_color)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.set_dynamic_color), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.set_dynamic_color_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.useDynamicColor,
                        onCheckedChange = { v -> vm.settingsStore.update { it.copy(useDynamicColor = v) } }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val modes = listOf("system" to R.string.set_theme_system, "light" to R.string.set_theme_light, "dark" to R.string.set_theme_dark)
                    for ((id, res) in modes) {
                        FilterChip(
                            selected = settings.darkMode == id,
                            onClick = { vm.settingsStore.update { it.copy(darkMode = id) } },
                            label = { Text(stringResource(res)) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(stringResource(R.string.set_seed_presets), style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    val seeds = listOf(0x3B5BDB, 0x7C4DFF, 0x00897B, 0x43A047, 0xF4511E, 0xE53935, 0xD81B60, 0x546E7A)
                    for (seed in seeds) {
                        val argb = 0xFF000000.toInt() or seed
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    width = if (settings.themeSeedColor == argb) 3.dp else 1.dp,
                                    color = if (settings.themeSeedColor == argb) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable {
                                    vm.settingsStore.update { it.copy(themeSeedColor = argb, useDynamicColor = false) }
                                    hexInput = String.format("#%06X", argb and 0xFFFFFF)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (settings.themeSeedColor == argb) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { hexInput = it },
                        label = { Text(stringResource(R.string.set_custom_hex)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        val cleaned = hexInput.trim().removePrefix("#")
                        val parsed = runCatching { AndroidColor.parseColor("#$cleaned") }.getOrNull()
                        if (parsed != null) {
                            vm.settingsStore.update { it.copy(themeSeedColor = parsed, useDynamicColor = false) }
                            UiNotifier.success(context.getString(R.string.set_icon_applied), durationMs = 1500)
                        }
                    }) { Text(stringResource(R.string.apply)) }
                }
            }

            // UI Scale card (new: scales whole launcher UI)
            SectionCard(
                title = stringResource(R.string.set_ui_scale),
                subtitle = stringResource(R.string.set_ui_scale_desc),
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${(settings.uiScale * 100).toInt()}%",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        TextButton(
                            onClick = { vm.settingsStore.update { it.copy(uiScale = 1.0f) } },
                            modifier = Modifier.height(30.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text(stringResource(R.string.reset), style = MaterialTheme.typography.labelMedium) }
                    }
                }
            ) {
                val scalePresets = listOf(
                    Triple(0.80f, stringResource(R.string.preset_compact), 80),
                    Triple(0.90f, stringResource(R.string.preset_small), 90),
                    Triple(1.00f, stringResource(R.string.preset_normal), 100),
                    Triple(1.10f, stringResource(R.string.preset_large), 110),
                    Triple(1.20f, stringResource(R.string.preset_xlarge), 120)
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for ((value, label, pct) in scalePresets) {
                        val selected = kotlin.math.abs(settings.uiScale - value) < 0.011f
                        io.github.veibai.vml.ui.common.CompactFilterPill(
                            selected = selected,
                            onClick = { vm.settingsStore.update { it.copy(uiScale = value) } },
                            label = "$label $pct%"
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Slider(
                    value = settings.uiScale.coerceIn(0.70f, 1.35f),
                    onValueChange = { v ->
                        val snapped = (kotlin.math.round(v * 20f) / 20f).coerceIn(0.70f, 1.35f)
                        vm.settingsStore.update { it.copy(uiScale = snapped) }
                    },
                    valueRange = 0.70f..1.35f,
                    steps = 12,
                    modifier = Modifier.height(36.dp)
                )
            }

            // Font card
            SectionCard(title = stringResource(R.string.set_font), subtitle = stringResource(R.string.set_font_desc)) {
                val fontName = settings.customFontPath?.let { java.io.File(it).name } ?: "悠哉.ttf (Youzai)"
                Text(stringResource(R.string.set_font_default, fontName), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { fontPicker.launch(arrayOf("*/*")) }) {
                        Text(stringResource(R.string.set_font_import), maxLines = 1)
                    }
                    OutlinedButton(onClick = { vm.resetDefaultFont() }, enabled = settings.customFontPath != null) {
                        Text(stringResource(R.string.set_font_reset), maxLines = 1)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(stringResource(R.string.set_font_scale) + "  ${String.format("%.2fx", fontScaleLocal)}", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = fontScaleLocal,
                    onValueChange = { fontScaleLocal = it },
                    onValueChangeFinished = {
                        vm.settingsStore.update { it.copy(fontScale = fontScaleLocal.coerceIn(0.85f, 1.25f)) }
                    },
                    valueRange = 0.85f..1.25f,
                    steps = 7
                )
            }

            // Language card
            SectionCard(title = stringResource(R.string.set_language)) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val locales = listOf(
                        "system" to stringResource(R.string.set_lang_system),
                        "zh-CN" to stringResource(R.string.set_lang_zh_cn),
                        "zh-TW" to stringResource(R.string.set_lang_zh_tw),
                        "en" to stringResource(R.string.set_lang_en)
                    )
                    for ((tag, label) in locales) {
                        FilterChip(
                            selected = settings.localeTag == tag,
                            onClick = {
                                vm.settingsStore.update { it.copy(localeTag = tag) }
                                context.findActivity()?.recreate()
                            },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        // Right column
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard(title = stringResource(R.string.set_download_net)) {
                Text(stringResource(R.string.set_default_ram), style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    for (ram in listOf(512, 1024, 1536, 2048, 3072)) {
                        FilterChip(
                            selected = settings.defaultRamMb == ram,
                            onClick = { vm.settingsStore.update { it.copy(defaultRamMb = ram) } },
                            label = { Text("${ram}MB", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(stringResource(R.string.set_java_version), style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (jv in listOf(17, 21, 25)) {
                        FilterChip(
                            selected = settings.defaultJavaVersion == jv,
                            onClick = { vm.settingsStore.update { it.copy(defaultJavaVersion = jv) } },
                            label = { Text("Java $jv") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                SwitchSettingRow(
                    title = stringResource(R.string.set_disable_audio),
                    subtitle = stringResource(R.string.set_disable_audio_desc),
                    checked = settings.disableAudio,
                    onChange = { v -> vm.settingsStore.update { it.copy(disableAudio = v) } }
                )
                SwitchSettingRow(
                    title = stringResource(R.string.set_mobile_ui_default),
                    subtitle = stringResource(R.string.launch_mobile_ui_desc),
                    checked = settings.defaultMobileUi,
                    onChange = { v -> vm.settingsStore.update { it.copy(defaultMobileUi = v) } }
                )

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = { onOpenPermissionSettings("all_files") }) {
                    Text(stringResource(R.string.home_perm_storage_all), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // Update card
            SectionCard(title = stringResource(R.string.set_check_update)) {
                SwitchSettingRow(
                    title = stringResource(R.string.set_auto_update),
                    subtitle = null,
                    checked = settings.autoCheckUpdate,
                    onChange = { v -> vm.settingsStore.update { it.copy(autoCheckUpdate = v) } }
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = updateRepoInput,
                    onValueChange = { updateRepoInput = it },
                    label = { Text(stringResource(R.string.set_update_repo)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(stringResource(R.string.set_update_repo_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (updateRepoInput.trim() != settings.updateRepo) {
                            vm.settingsStore.update { it.copy(updateRepo = updateRepoInput.trim()) }
                        }
                        scope.launch { vm.updateChecker.check(manual = true) }
                    }, enabled = !updateState.checking) {
                        if (updateState.checking) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(stringResource(if (updateState.checking) R.string.set_checking_update else R.string.set_check_update))
                    }

                    val last = updateState.lastResult
                    if (last != null && last.isNewer) {
                        Button(onClick = { vm.startUpdateDownload(last) }) {
                            Text(stringResource(R.string.set_update_now))
                        }
                    }
                }
                updateState.lastResult?.let { info ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = (if (info.isNewer) stringResource(R.string.set_update_available) else stringResource(R.string.set_up_to_date)) + " (${info.tagName})",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (info.isNewer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // About card
            SectionCard(title = stringResource(R.string.set_about), subtitle = stringResource(R.string.set_about_desc)) {
                Text(stringResource(R.string.set_version_label) + ": ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.set_build_date) + ": ${BuildConfig.BUILD_DATE}", style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.set_package_name) + ": io.github.veibai.vml", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        vm.imageLoader.clearCache()
                        runCatching { java.io.File(context.cacheDir, "downloads").deleteRecursively() }
                        UiNotifier.success(context.getString(R.string.set_clear_cache_done))
                    }) { Text(stringResource(R.string.set_clear_cache)) }
                }
            }
        }
    }
}

@Composable
private fun SwitchSettingRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
