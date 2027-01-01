@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package io.github.veibai.vml.ui.screens

import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.widthIn
import io.github.veibai.vml.core.prefs.VisualStyleRules
import io.github.veibai.vml.core.prefs.VmlMotionSpec
import io.github.veibai.vml.ui.common.VmlCard
import io.github.veibai.vml.ui.theme.LocalVmlVisual
import io.github.veibai.vml.ui.theme.vmlBouncyClickable
import io.github.veibai.vml.ui.theme.vmlGlassDecoration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import io.github.veibai.vml.ui.theme.VmlSwitch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.veibai.vml.BuildConfig
import io.github.veibai.vml.R
import io.github.veibai.vml.core.net.NetworkProfile
import io.github.veibai.vml.ui.common.BrandLogo
import io.github.veibai.vml.ui.common.CompactActionButton
import io.github.veibai.vml.ui.common.CompactFilterPill
import io.github.veibai.vml.ui.common.findActivity
import io.github.veibai.vml.ui.notify.UiNotifier
import io.github.veibai.vml.ui.vm.LauncherViewModel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.round

private enum class SettingsCategory(val titleRes: Int, val descRes: Int) {
    APPEARANCE(R.string.set_cat_appearance, R.string.set_cat_appearance_desc),
    VISUAL(R.string.set_cat_visual, R.string.set_cat_visual_desc),
    FONT_LANG(R.string.set_cat_font_lang, R.string.set_cat_font_lang_desc),
    ICON(R.string.set_cat_icon, R.string.set_cat_icon_desc),
    GAME(R.string.set_cat_game, R.string.set_cat_game_desc),
    NETWORK(R.string.set_cat_network, R.string.set_cat_network_desc),
    ABOUT(R.string.set_cat_about, R.string.set_cat_about_desc)
}

/**
 * Redesigned Settings with clear categorized sections:
 * Left vertical category selector + right independent settings panel.
 * Every control row uses a consistent MD3 list-row rhythm and compact controls.
 */
@Composable
fun SettingsScreen(
    vm: LauncherViewModel,
    onOpenPermissionSettings: (String) -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val settings by vm.settings.collectAsState()
    val updateState by vm.updateState.collectAsState()
    val probe by vm.mirrorProbe.collectAsState()

    var selectedCat by rememberSaveable { mutableStateOf(SettingsCategory.APPEARANCE.name) }
    val currentCat = runCatching { SettingsCategory.valueOf(selectedCat) }.getOrDefault(SettingsCategory.APPEARANCE)

    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importCustomLogo(uri)
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importCustomFont(uri)
    }

    var hexInput by remember { mutableStateOf(String.format("#%06X", settings.themeSeedColor and 0xFFFFFF)) }
    var updateRepoInput by remember(settings.updateRepo) { mutableStateOf(settings.updateRepo) }
    var mirrorPrefixInput by remember(settings.customMirrorPrefix) { mutableStateOf(settings.customMirrorPrefix) }
    var fontScaleLocal by remember(settings.fontScale) { mutableStateOf(settings.fontScale) }
    var probing by remember { mutableStateOf(false) }

    val visual = LocalVmlVisual.current
    val railShape = RoundedCornerShape(if (visual.iosStyle || visual.legacyMaterial) visual.cardCornerDp else 18.dp)

    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ================= LEFT: Section Navigation Rail =================
        Surface(
            shape = railShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.width(184.dp).fillMaxHeight().vmlGlassDecoration(railShape)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (cat in SettingsCategory.entries) {
                    val isSel = currentCat == cat
                    val itemShape = RoundedCornerShape(if (visual.iosStyle || visual.legacyMaterial) visual.controlCornerDp + 1.dp else 12.dp)
                    Surface(
                        shape = itemShape,
                        color = if (isSel) {
                            if (visual.iosStyle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer
                        } else Color.Transparent,
                        modifier = Modifier.fillMaxWidth().clip(itemShape).vmlBouncyClickable { selectedCat = cat.name }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            CategoryLeadingIcon(cat, isSel)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(cat.titleRes),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSel) {
                                    if (visual.iosStyle) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer
                                } else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 10.dp, top = 8.dp, bottom = 4.dp),
                    maxLines = 1
                )
            }
        }

        // ================= RIGHT: Active Section Panel =================
        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Column(modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)) {
                Text(
                    text = stringResource(currentCat.titleRes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(currentCat.descRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedContent(
                    targetState = currentCat,
                    transitionSpec = {
                        val sp = spring<Float>(dampingRatio = VmlMotionSpec.STANDARD_DAMPING, stiffness = VmlMotionSpec.STANDARD_STIFFNESS)
                        (fadeIn(animationSpec = sp) + slideInHorizontally(animationSpec = spring(dampingRatio = VmlMotionSpec.STANDARD_DAMPING, stiffness = VmlMotionSpec.STANDARD_STIFFNESS)) { fullWidth -> fullWidth / 10 }) togetherWith fadeOut(animationSpec = tween(90))
                    },
                    label = "settings_section_switch"
                ) { targetCat ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                when (targetCat) {
                    SettingsCategory.APPEARANCE -> {
                        SettingsGroupCard(title = stringResource(R.string.set_ui_scale)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.set_ui_scale_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "${(settings.uiScale * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    CompactActionButton(
                                        text = stringResource(R.string.reset),
                                        onClick = { vm.settingsStore.update { it.copy(uiScale = 1.0f) } },
                                        primary = false,
                                        height = 26.dp,
                                        modifier = Modifier.padding(start = 6.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val scalePresets = listOf(
                                        Triple(0.80f, stringResource(R.string.preset_compact), 80),
                                        Triple(0.90f, stringResource(R.string.preset_small), 90),
                                        Triple(1.00f, stringResource(R.string.preset_normal), 100),
                                        Triple(1.10f, stringResource(R.string.preset_large), 110),
                                        Triple(1.20f, stringResource(R.string.preset_xlarge), 120)
                                    )
                                    for ((value, label, pct) in scalePresets) {
                                        CompactFilterPill(
                                            selected = abs(settings.uiScale - value) < 0.011f,
                                            onClick = { vm.settingsStore.update { it.copy(uiScale = value) } },
                                            label = "$label $pct%"
                                        )
                                    }
                                }
                                Slider(
                                    value = settings.uiScale.coerceIn(0.70f, 1.35f),
                                    onValueChange = { v ->
                                        val snapped = (round(v * 20f) / 20f).coerceIn(0.70f, 1.35f)
                                        vm.settingsStore.update { it.copy(uiScale = snapped) }
                                    },
                                    valueRange = 0.70f..1.35f,
                                    steps = 12,
                                    modifier = Modifier.height(34.dp)
                                )
                            }

                            GroupDivider()

                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.set_theme_mode), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val modes = listOf("system" to R.string.set_theme_system, "light" to R.string.set_theme_light, "dark" to R.string.set_theme_dark)
                                    for ((id, res) in modes) {
                                        CompactFilterPill(
                                            selected = settings.darkMode == id,
                                            onClick = { vm.settingsStore.update { it.copy(darkMode = id) } },
                                            label = stringResource(res)
                                        )
                                    }
                                }
                            }
                        }

                        SettingsGroupCard(title = stringResource(R.string.set_theme_color)) {
                            SwitchSettingRow(
                                title = stringResource(R.string.set_dynamic_color),
                                subtitle = stringResource(R.string.set_dynamic_color_desc),
                                checked = settings.useDynamicColor,
                                onChange = { v -> vm.settingsStore.update { it.copy(useDynamicColor = v) } }
                            )
                            GroupDivider()
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Text(stringResource(R.string.set_seed_presets), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    val seeds = listOf(0x3B5BDB, 0x7C4DFF, 0x00897B, 0x43A047, 0xF4511E, 0xE53935, 0xD81B60, 0x546E7A)
                                    for (seed in seeds) {
                                        val argb = 0xFF000000.toInt() or seed
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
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
                                                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CompactSettingInput(
                                        value = hexInput,
                                        onValueChange = { hexInput = it },
                                        hint = stringResource(R.string.set_custom_hex),
                                        modifier = Modifier.width(200.dp)
                                    )
                                    CompactActionButton(
                                        text = stringResource(R.string.apply),
                                        onClick = {
                                            val cleaned = hexInput.trim().removePrefix("#")
                                            val parsed = runCatching { AndroidColor.parseColor("#$cleaned") }.getOrNull()
                                            if (parsed != null) {
                                                vm.settingsStore.update { it.copy(themeSeedColor = parsed, useDynamicColor = false) }
                                                UiNotifier.success(context.getString(R.string.set_icon_applied), durationMs = 1500)
                                            }
                                        },
                                        height = 34.dp
                                    )
                                }
                            }
                        }
                        SettingsGroupCard(title = stringResource(R.string.set_custom_bg_title)) {
                            val bgFile = settings.customBackgroundPath.let { java.io.File(it) }
                            val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                                if (uri != null) vm.importCustomBackground(uri)
                            }
                            SwitchSettingRow(
                                title = stringResource(R.string.set_custom_bg_switch),
                                subtitle = stringResource(R.string.set_custom_bg_desc),
                                checked = settings.customBackgroundEnabled,
                                onChange = { v ->
                                    if (v && settings.customBackgroundPath.isBlank()) {
                                        bgPicker.launch(arrayOf("image/*"))
                                    } else {
                                        vm.settingsStore.update { it.copy(customBackgroundEnabled = v) }
                                    }
                                }
                            )
                            GroupDivider()
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (bgFile.isFile) {
                                    val bmp = remember(bgFile.absolutePath) {
                                        runCatching {
                                            android.graphics.BitmapFactory.decodeFile(bgFile.absolutePath)?.asImageBitmap()
                                        }.getOrNull()
                                    }
                                    if (bmp != null) {
                                        androidx.compose.foundation.Image(
                                            bitmap = bmp,
                                            contentDescription = null,
                                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                            modifier = Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp))
                                        )
                                    } else {
                                        Box(Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                                    }
                                } else {
                                    Box(
                                        Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("Img", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (bgFile.isFile) bgFile.name else stringResource(R.string.set_custom_bg_none),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        CompactActionButton(
                                            text = stringResource(R.string.set_custom_bg_pick),
                                            onClick = { bgPicker.launch(arrayOf("image/*")) },
                                            height = 30.dp
                                        )
                                        CompactActionButton(
                                            text = stringResource(R.string.set_custom_bg_clear),
                                            onClick = { vm.clearCustomBackground() },
                                            enabled = bgFile.isFile || settings.customBackgroundEnabled,
                                            primary = false,
                                            height = 30.dp
                                        )
                                    }
                                }
                            }
                            if (settings.customBackgroundEnabled && bgFile.isFile) {
                                GroupDivider()
                                VisualSliderRow(
                                    label = stringResource(R.string.set_custom_bg_dim),
                                    valueText = "${(settings.customBgDimAlpha * 100).toInt()}%",
                                    value = settings.customBgDimAlpha,
                                    valueRange = VisualStyleRules.CUSTOM_BG_DIM_MIN..VisualStyleRules.CUSTOM_BG_DIM_MAX,
                                    onValueChange = { nv -> vm.settingsStore.update { it.copy(customBgDimAlpha = nv) } }
                                )
                                GroupDivider()
                                VisualSliderRow(
                                    label = stringResource(R.string.set_custom_bg_blur),
                                    valueText = "${round(settings.customBgBlurDp).toInt()} dp",
                                    value = settings.customBgBlurDp,
                                    valueRange = VisualStyleRules.CUSTOM_BG_BLUR_MIN..VisualStyleRules.CUSTOM_BG_BLUR_MAX,
                                    onValueChange = { nv -> vm.settingsStore.update { it.copy(customBgBlurDp = nv) } }
                                )
                            }
                        }
                    }

                    SettingsCategory.VISUAL -> {
                        // Live preview card (reflects current glass/blur parameters instantly)
                        SettingsGroupCard(title = stringResource(R.string.vs_preview_title)) {
                            Text(
                                text = stringResource(R.string.vs_preview_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CompactFilterPill(
                                    selected = settings.blurEnabled,
                                    onClick = { vm.settingsStore.update { it.copy(blurEnabled = !settings.blurEnabled) } },
                                    label = stringResource(R.string.vs_state_blur)
                                )
                                CompactFilterPill(
                                    selected = settings.liquidGlassEnabled,
                                    onClick = { vm.settingsStore.update { it.copy(liquidGlassEnabled = !settings.liquidGlassEnabled) } },
                                    label = stringResource(R.string.vs_state_glass)
                                )
                                val styleLabel = when {
                                    settings.iosStyleEnabled -> stringResource(R.string.vs_style_ios)
                                    settings.materialLegacyStyle -> stringResource(R.string.vs_style_legacy)
                                    else -> stringResource(R.string.vs_style_m3)
                                }
                                CompactFilterPill(
                                    selected = settings.iosStyleEnabled || settings.materialLegacyStyle,
                                    onClick = { },
                                    label = styleLabel
                                )
                            }
                        }

                        // 1. Gaussian Blur (switch + adjustable parameters)
                        SettingsGroupCard(title = stringResource(R.string.vs_blur_title)) {
                            SwitchSettingRow(
                                title = stringResource(R.string.vs_blur_switch),
                                subtitle = stringResource(R.string.vs_blur_switch_desc),
                                checked = settings.blurEnabled,
                                onChange = { v -> vm.settingsStore.update { it.copy(blurEnabled = v) } }
                            )
                            if (settings.blurEnabled) {
                                GroupDivider()
                                VisualSliderRow(
                                    label = stringResource(R.string.vs_blur_radius),
                                    valueText = "${round(settings.blurRadiusDp).toInt()} dp",
                                    value = settings.blurRadiusDp,
                                    valueRange = VisualStyleRules.BLUR_RADIUS_MIN..VisualStyleRules.BLUR_RADIUS_MAX,
                                    onValueChange = { nv -> vm.settingsStore.update { it.copy(blurRadiusDp = nv) } }
                                )
                                GroupDivider()
                                VisualSliderRow(
                                    label = stringResource(R.string.vs_blur_frost),
                                    valueText = "${(settings.blurFrostAlpha * 100).toInt()}%",
                                    value = settings.blurFrostAlpha,
                                    valueRange = VisualStyleRules.BLUR_FROST_MIN..VisualStyleRules.BLUR_FROST_MAX,
                                    onValueChange = { nv -> vm.settingsStore.update { it.copy(blurFrostAlpha = nv) } }
                                )
                                GroupDivider()
                                VisualSliderRow(
                                    label = stringResource(R.string.vs_blur_sat),
                                    valueText = "${(settings.blurSaturation * 100).toInt()}%",
                                    value = settings.blurSaturation,
                                    valueRange = VisualStyleRules.BLUR_SAT_MIN..VisualStyleRules.BLUR_SAT_MAX,
                                    onValueChange = { nv -> vm.settingsStore.update { it.copy(blurSaturation = nv) } }
                                )
                                Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                                    CompactActionButton(
                                        text = stringResource(R.string.vs_reset_params),
                                        onClick = {
                                            vm.settingsStore.update {
                                                it.copy(
                                                    blurRadiusDp = VisualStyleRules.BLUR_RADIUS_DEFAULT,
                                                    blurFrostAlpha = VisualStyleRules.BLUR_FROST_DEFAULT,
                                                    blurSaturation = VisualStyleRules.BLUR_SAT_DEFAULT
                                                )
                                            }
                                        },
                                        primary = false,
                                        height = 28.dp
                                    )
                                }
                            }
                        }

                        // 2. Liquid Glass (switch + adjustable parameters)
                        SettingsGroupCard(title = stringResource(R.string.vs_glass_title)) {
                            SwitchSettingRow(
                                title = stringResource(R.string.vs_glass_switch),
                                subtitle = stringResource(R.string.vs_glass_switch_desc),
                                checked = settings.liquidGlassEnabled,
                                onChange = { v -> vm.settingsStore.update { it.copy(liquidGlassEnabled = v) } }
                            )
                            if (settings.liquidGlassEnabled) {
                                GroupDivider()
                                VisualSliderRow(
                                    label = stringResource(R.string.vs_glass_tint),
                                    valueText = "${(settings.glassTintAlpha * 100).toInt()}%",
                                    value = settings.glassTintAlpha,
                                    valueRange = VisualStyleRules.GLASS_TINT_MIN..VisualStyleRules.GLASS_TINT_MAX,
                                    onValueChange = { nv -> vm.settingsStore.update { it.copy(glassTintAlpha = nv) } }
                                )
                                GroupDivider()
                                VisualSliderRow(
                                    label = stringResource(R.string.vs_glass_refraction),
                                    valueText = "${(settings.glassRefraction * 100).toInt()}%",
                                    value = settings.glassRefraction,
                                    valueRange = VisualStyleRules.GLASS_REFRACTION_MIN..VisualStyleRules.GLASS_REFRACTION_MAX,
                                    onValueChange = { nv -> vm.settingsStore.update { it.copy(glassRefraction = nv) } }
                                )
                                GroupDivider()
                                VisualSliderRow(
                                    label = stringResource(R.string.vs_glass_specular),
                                    valueText = "${(settings.glassSpecular * 100).toInt()}%",
                                    value = settings.glassSpecular,
                                    valueRange = VisualStyleRules.GLASS_SPECULAR_MIN..VisualStyleRules.GLASS_SPECULAR_MAX,
                                    onValueChange = { nv -> vm.settingsStore.update { it.copy(glassSpecular = nv) } }
                                )
                                Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                                    CompactActionButton(
                                        text = stringResource(R.string.vs_reset_params),
                                        onClick = {
                                            vm.settingsStore.update {
                                                it.copy(
                                                    glassTintAlpha = VisualStyleRules.GLASS_TINT_DEFAULT,
                                                    glassRefraction = VisualStyleRules.GLASS_REFRACTION_DEFAULT,
                                                    glassSpecular = VisualStyleRules.GLASS_SPECULAR_DEFAULT
                                                )
                                            }
                                        },
                                        primary = false,
                                        height = 28.dp
                                    )
                                }
                            }
                        }

                        // 3 & 4. iOS UI and Google Material generation (pure switches, NO parameter sliders)
                        SettingsGroupCard(title = stringResource(R.string.vs_ui_style_title)) {
                            SwitchSettingRow(
                                title = stringResource(R.string.vs_ios_switch),
                                subtitle = stringResource(R.string.vs_ios_switch_desc),
                                checked = settings.iosStyleEnabled,
                                onChange = { v ->
                                    vm.settingsStore.update {
                                        it.copy(iosStyleEnabled = v, materialLegacyStyle = if (v) false else it.materialLegacyStyle)
                                    }
                                }
                            )
                            GroupDivider()
                            SwitchSettingRow(
                                title = stringResource(R.string.vs_google_switch),
                                subtitle = stringResource(R.string.vs_google_switch_desc),
                                checked = settings.materialLegacyStyle,
                                onChange = { v ->
                                    vm.settingsStore.update {
                                        it.copy(materialLegacyStyle = v, iosStyleEnabled = if (v) false else it.iosStyleEnabled)
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.vs_style_mutex_note),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    SettingsCategory.FONT_LANG -> {
                        SettingsGroupCard(title = stringResource(R.string.set_font)) {
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    val fontName = settings.customFontPath?.let { java.io.File(it).name } ?: "悠哉.ttf (Youzai)"
                                    Text(stringResource(R.string.set_font_default, fontName), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(stringResource(R.string.set_font_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CompactActionButton(
                                        text = stringResource(R.string.set_font_import),
                                        onClick = { fontPicker.launch(arrayOf("*/*")) },
                                        height = 32.dp
                                    )
                                    CompactActionButton(
                                        text = stringResource(R.string.set_font_reset),
                                        onClick = { vm.resetDefaultFont() },
                                        enabled = settings.customFontPath != null,
                                        primary = false,
                                        height = 32.dp
                                    )
                                }
                            }
                            GroupDivider()
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Text(stringResource(R.string.set_font_scale) + "  ${String.format("%.2fx", fontScaleLocal)}", style = MaterialTheme.typography.bodySmall)
                                Slider(
                                    value = fontScaleLocal,
                                    onValueChange = { fontScaleLocal = it },
                                    onValueChangeFinished = {
                                        vm.settingsStore.update { it.copy(fontScale = fontScaleLocal.coerceIn(0.85f, 1.25f)) }
                                    },
                                    valueRange = 0.85f..1.25f,
                                    steps = 7,
                                    modifier = Modifier.height(34.dp)
                                )
                            }
                        }

                        SettingsGroupCard(title = stringResource(R.string.set_language)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Text(stringResource(R.string.set_language), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val locales = listOf(
                                        "system" to stringResource(R.string.set_lang_system),
                                        "zh-CN" to stringResource(R.string.set_lang_zh_cn),
                                        "zh-TW" to stringResource(R.string.set_lang_zh_tw),
                                        "en" to stringResource(R.string.set_lang_en)
                                    )
                                    for ((tag, label) in locales) {
                                        CompactFilterPill(
                                            selected = settings.localeTag == tag,
                                            onClick = {
                                                vm.settingsStore.update { it.copy(localeTag = tag) }
                                                context.findActivity()?.recreate()
                                            },
                                            label = label
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SettingsCategory.ICON -> {
                        SettingsGroupCard(title = stringResource(R.string.set_app_icon)) {
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                BrandLogo(size = 50.dp, settingsStore = vm.settingsStore)
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.set_app_icon_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        CompactActionButton(
                                            text = stringResource(R.string.set_import_icon),
                                            onClick = { iconPicker.launch(arrayOf("image/*")) },
                                            height = 32.dp
                                        )
                                        CompactActionButton(
                                            text = stringResource(R.string.set_clear_custom_icon),
                                            onClick = { vm.resetCustomLogo() },
                                            primary = false,
                                            height = 32.dp
                                        )
                                    }
                                }
                            }
                            GroupDivider()
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Text(stringResource(R.string.set_preset_icons), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(8.dp))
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
                                                .size(34.dp)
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
                                                modifier = Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF1E293B))
                                            )
                                        }
                                    }
                                }
                            }
                            GroupDivider()
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.set_shortcut_tip),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                CompactActionButton(
                                    text = stringResource(R.string.set_pin_shortcut),
                                    onClick = { vm.pinCustomIconShortcut() },
                                    primary = false,
                                    height = 32.dp
                                )
                            }
                        }
                    }

                    SettingsCategory.GAME -> {
                        SettingsGroupCard(title = stringResource(R.string.set_download_net)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Text(stringResource(R.string.set_default_ram), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    for (ram in listOf(512, 1024, 1536, 2048, 3072)) {
                                        CompactFilterPill(
                                            selected = settings.defaultRamMb == ram,
                                            onClick = { vm.settingsStore.update { it.copy(defaultRamMb = ram) } },
                                            label = "${ram}MB"
                                        )
                                    }
                                }
                            }
                            GroupDivider()
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Text(stringResource(R.string.set_java_version), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(stringResource(R.string.set_java_version_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (jv in listOf(17, 21, 25)) {
                                        CompactFilterPill(
                                            selected = settings.defaultJavaVersion == jv,
                                            onClick = { vm.settingsStore.update { it.copy(defaultJavaVersion = jv) } },
                                            label = "Java $jv"
                                        )
                                    }
                                }
                            }
                        }

                        SettingsGroupCard(title = stringResource(R.string.launch_advanced)) {
                            SwitchSettingRow(
                                title = stringResource(R.string.set_disable_audio),
                                subtitle = stringResource(R.string.set_disable_audio_desc),
                                checked = settings.disableAudio,
                                onChange = { v -> vm.settingsStore.update { it.copy(disableAudio = v) } }
                            )
                            GroupDivider()
                            SwitchSettingRow(
                                title = stringResource(R.string.set_mobile_ui_default),
                                subtitle = stringResource(R.string.launch_mobile_ui_desc),
                                checked = settings.defaultMobileUi,
                                onChange = { v -> vm.settingsStore.update { it.copy(defaultMobileUi = v) } }
                            )
                            GroupDivider()
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.home_perm_storage_all), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text(stringResource(R.string.home_not_required) + " · " + stringResource(R.string.inst_data_policy_custom), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                CompactActionButton(
                                    text = stringResource(R.string.home_perm_grant),
                                    onClick = { onOpenPermissionSettings("all_files") },
                                    primary = false,
                                    height = 30.dp
                                )
                            }
                        }
                    }

                    SettingsCategory.NETWORK -> {
                        SettingsGroupCard(title = stringResource(R.string.env_mirror_mode)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val modes = listOf(
                                        "auto" to stringResource(R.string.env_mirror_auto),
                                        "direct" to stringResource(R.string.env_mirror_direct),
                                        "ghproxy" to stringResource(R.string.env_mirror_ghproxy),
                                        "custom" to stringResource(R.string.env_mirror_custom)
                                    )
                                    for ((id, label) in modes) {
                                        CompactFilterPill(
                                            selected = settings.mirrorMode == id,
                                            onClick = { vm.setMirrorMode(id) },
                                            label = label
                                        )
                                    }
                                }

                                if (settings.mirrorMode == "custom") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        CompactSettingInput(
                                            value = mirrorPrefixInput,
                                            onValueChange = { mirrorPrefixInput = it },
                                            hint = stringResource(R.string.env_mirror_custom_prefix),
                                            modifier = Modifier.weight(1f)
                                        )
                                        CompactActionButton(
                                            text = stringResource(R.string.apply),
                                            onClick = { vm.setMirrorMode("custom", mirrorPrefixInput.trim()) },
                                            height = 34.dp
                                        )
                                    }
                                }
                            }

                            Text(
                                text = stringResource(R.string.mirror_speed_tip),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )

                            GroupDivider()

                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    val netText = when (probe.profile) {
                                        NetworkProfile.DIRECT_FAST -> stringResource(R.string.env_net_direct_fast)
                                        NetworkProfile.CN_MIRROR_RECOMMENDED -> stringResource(R.string.env_net_cn_slow)
                                        else -> stringResource(R.string.env_net_offline)
                                    }
                                    Text(stringResource(R.string.env_network_status) + ": " + netText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "GitHub: ${if (probe.githubRttMs > 0) "${probe.githubRttMs}ms" else "-"}  •  Proxy: ${if (probe.proxyRttMs > 0) "${probe.proxyRttMs}ms" else "-"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                CompactActionButton(
                                    text = stringResource(if (probing) R.string.env_mirror_detecting else R.string.env_mirror_detect),
                                    onClick = {
                                        if (!probing) {
                                            probing = true
                                            scope.launch {
                                                try { vm.mirrorManager.probeNetwork() } finally { probing = false }
                                            }
                                        }
                                    },
                                    enabled = !probing,
                                    primary = false,
                                    height = 32.dp
                                )
                            }
                        }

                        SettingsGroupCard(title = stringResource(R.string.set_check_update)) {
                            SwitchSettingRow(
                                title = stringResource(R.string.set_auto_update),
                                subtitle = null,
                                checked = settings.autoCheckUpdate,
                                onChange = { v -> vm.settingsStore.update { it.copy(autoCheckUpdate = v) } }
                            )
                            GroupDivider()
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                Text(stringResource(R.string.set_update_repo), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Spacer(modifier = Modifier.height(6.dp))
                                CompactSettingInput(
                                    value = updateRepoInput,
                                    onValueChange = { updateRepoInput = it },
                                    hint = "Veibai217/VeiMind-Launcher",
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CompactActionButton(
                                        text = stringResource(if (updateState.checking) R.string.set_checking_update else R.string.set_check_update),
                                        onClick = {
                                            if (updateRepoInput.trim() != settings.updateRepo) {
                                                vm.settingsStore.update { it.copy(updateRepo = updateRepoInput.trim()) }
                                            }
                                            scope.launch { vm.updateChecker.check(manual = true) }
                                        },
                                        enabled = !updateState.checking,
                                        height = 32.dp
                                    )
                                    updateState.lastResult?.let { info ->
                                        if (info.isNewer) {
                                            CompactActionButton(
                                                text = stringResource(R.string.set_update_now),
                                                onClick = { vm.startUpdateDownload(info) },
                                                primary = false,
                                                height = 32.dp
                                            )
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
                        }
                    }

                    SettingsCategory.ABOUT -> {
                        SettingsGroupCard(title = stringResource(R.string.set_about)) {
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                BrandLogo(size = 44.dp, settingsStore = vm.settingsStore)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(stringResource(R.string.app_subtitle), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            GroupDivider()
                            AboutInfoRow(stringResource(R.string.set_version_label), BuildConfig.VERSION_NAME)
                            AboutInfoRow(stringResource(R.string.set_build_date), BuildConfig.BUILD_DATE)
                            AboutInfoRow(stringResource(R.string.set_package_name), "io.github.veibai.vml")
                            GroupDivider()
                            Text(
                                text = stringResource(R.string.set_about_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                                CompactActionButton(
                                    text = stringResource(R.string.set_clear_cache),
                                    onClick = {
                                        vm.imageLoader.clearCache()
                                        runCatching { java.io.File(context.cacheDir, "downloads").deleteRecursively() }
                                        UiNotifier.success(context.getString(R.string.set_clear_cache_done))
                                    },
                                    primary = false,
                                    height = 32.dp
                                )
                                CompactActionButton(
                                    text = stringResource(R.string.home_github),
                                    onClick = { runCatching { uriHandler.openUri("https://github.com/Veibai217/") } },
                                    primary = false,
                                    height = 32.dp
                                )
                            }
                        }
                    }
                }
                }
                }
            }
        }
    }
}

@Composable
private fun CategoryLeadingIcon(cat: SettingsCategory, selected: Boolean) {
    val visual = LocalVmlVisual.current
    val tint = if (selected && visual.iosStyle) Color.White else if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    when (cat) {
        SettingsCategory.VISUAL -> {
            Box(
                Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(tint.copy(alpha = 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Text("✦", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = tint)
            }
        }
        SettingsCategory.APPEARANCE -> {
            if (selected && visual.iosStyle) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Color.White))
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary))
                }
            }
        }
        SettingsCategory.FONT_LANG -> {
            Text("Aa", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = tint)
        }
        SettingsCategory.ICON -> {
            Box(Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(tint.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(tint))
            }
        }
        SettingsCategory.GAME -> Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp), tint = tint)
        SettingsCategory.NETWORK -> Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp), tint = tint)
        SettingsCategory.ABOUT -> Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(18.dp), tint = tint)
    }
}

@Composable
private fun SettingsGroupCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    VmlCard(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
            content()
        }
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
}

@Composable
private fun SwitchSettingRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        VmlSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun CompactSettingInput(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.height(34.dp),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = MaterialTheme.typography.bodySmall.fontSize,
                    fontFamily = MaterialTheme.typography.bodySmall.fontFamily
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun AboutInfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun VisualSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { nv -> onValueChange(nv) },
            valueRange = valueRange,
            modifier = Modifier.height(30.dp)
        )
    }
}
