package io.github.veibai.vml.ui.common

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardElevation
import io.github.veibai.vml.R
import io.github.veibai.vml.core.prefs.SettingsStore
import io.github.veibai.vml.core.util.Pagination
import io.github.veibai.vml.ui.theme.LocalVmlVisual
import io.github.veibai.vml.ui.theme.vmlBouncyClickable
import io.github.veibai.vml.ui.theme.vmlGlassDecoration
import io.github.veibai.vml.ui.theme.vmlPressBounce
import java.io.File

/**
 * Brand logo composable: uses user-imported custom logo if configured, otherwise
 * renders the anchor vector inside an MD3 tonal container.
 */
@Composable
fun BrandLogo(
    size: Dp = 44.dp,
    settingsStore: SettingsStore? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = settingsStore ?: SettingsStore.get(context)
    val settings by store.state.collectAsState()

    val customBitmap = remember(settings.customLogoPath) {
        settings.customLogoPath?.let { path ->
            if (File(path).isFile) BitmapFactory.decodeFile(path)?.asImageBitmap() else null
        }
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (customBitmap != null) {
            Image(
                bitmap = customBitmap,
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)),
                contentScale = ContentScale.Crop
            )
        } else {
            Image(
                painter = painterResource(R.drawable.ic_anchor_brand),
                contentDescription = stringResource(R.string.app_name),
                modifier = Modifier.size(size * 0.66f)
            )
        }
    }
}

/**
 * Tonal section card with title header and content slot.
 */
/**
 * Unified launcher-wide card surface.
 * - Honors UI mode corner tokens when iOS or legacy Material style is active.
 * - Applies translucent glass container alpha + Liquid Glass / Blur rim decoration.
 * - Optional [onClick] enables Apple-style spring press bounce.
 */
@Composable
fun VmlCard(
    modifier: Modifier = Modifier,
    shape: Shape? = null,
    colors: CardColors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    elevation: CardElevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val visual = LocalVmlVisual.current
    val resolvedShape: Shape = if (visual.iosStyle || visual.legacyMaterial) visual.cardShape else (shape ?: visual.cardShape)

    val finalColors = if (visual.panelContainerAlpha != null) {
        val a = visual.panelContainerAlpha!!
        CardDefaults.cardColors(
            containerColor = colors.containerColor.copy(alpha = colors.containerColor.alpha.coerceAtMost(a + 0.12f).coerceIn(0.12f, a)),
            contentColor = colors.contentColor
        )
    } else {
        colors
    }
    val finalElevation = if (visual.hasTranslucency) CardDefaults.cardElevation(defaultElevation = 0.dp) else elevation

    val interactionSource = remember { MutableInteractionSource() }
    val bouncyModifier = if (onClick != null) {
        Modifier.vmlPressBounce(interactionSource = interactionSource, enabled = true)
    } else {
        Modifier
    }
    val decoModifier = modifier
        .then(bouncyModifier)
        .vmlGlassDecoration(resolvedShape)

    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = decoModifier,
            shape = resolvedShape,
            colors = finalColors,
            elevation = finalElevation,
            interactionSource = interactionSource,
            content = content
        )
    } else {
        Card(
            modifier = decoModifier,
            shape = resolvedShape,
            colors = finalColors,
            elevation = finalElevation,
            content = content
        )
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val visual = LocalVmlVisual.current
    VmlCard(
        modifier = modifier,
        shape = if (visual.iosStyle || visual.legacyMaterial) null else RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(contentPadding)) {
            if (title != null || trailing != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (title != null) {
                            Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        if (!subtitle.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (trailing != null) trailing()
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
            content()
        }
    }
}

@Composable
fun PageHeaderTitle(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (trailing != null) trailing()
    }
}

/**
 * Reusable pagination control bar: previous, page indicator, next, page-size switch, jump input.
 */
@Composable
fun PagerBar(
    pageInfoText: String,
    hasPrevious: Boolean,
    hasNext: Boolean,
    currentPageZeroBased: Int,
    totalPages: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onJumpPage: (Int) -> Unit,
    pageSize: Int,
    onPageSizeChange: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth().height(34.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CompactPagerButton(enabled = hasPrevious, onClick = onPrev) {
            Icon(Icons.Default.KeyboardArrowLeft, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.prev), style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }

        var jumpDialogOpen by remember { mutableStateOf(false) }
        Text(
            text = pageInfoText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(6.dp))
                .clickable { jumpDialogOpen = true }
                .padding(vertical = 4.dp),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (jumpDialogOpen) {
            var input by remember { mutableStateOf((currentPageZeroBased + 1).coerceAtLeast(1).toString()) }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { jumpDialogOpen = false },
                title = { Text("Jump to page") },
                text = {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it.filter { ch -> ch.isDigit() }.take(4) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(R.string.page) + " (1..$totalPages)") }
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        val target = (input.toIntOrNull() ?: 1) - 1
                        onJumpPage(target.coerceIn(0, (totalPages - 1).coerceAtLeast(0)))
                        jumpDialogOpen = false
                    }) { Text(stringResource(R.string.confirm)) }
                },
                dismissButton = {
                    TextButton(onClick = { jumpDialogOpen = false }) { Text(stringResource(R.string.cancel)) }
                }
            )
        }

        CompactPagerButton(enabled = hasNext, onClick = onNext) {
            Text(stringResource(R.string.next), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(16.dp))
        }

        if (onPageSizeChange != null) {
            var sizeMenuOpen by remember { mutableStateOf(false) }
            Box {
                CompactPagerButton(enabled = true, onClick = { sizeMenuOpen = true }) {
                    Text("$pageSize", style = MaterialTheme.typography.labelMedium)
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(14.dp))
                }
                DropdownMenu(expanded = sizeMenuOpen, onDismissRequest = { sizeMenuOpen = false }) {
                    for (sz in listOf(12, 24, 30, 48, 72, 96)) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.versions_per_page, sz), style = MaterialTheme.typography.bodySmall) },
                            onClick = { onPageSizeChange(sz); sizeMenuOpen = false }
                        )
                    }
                }
            }
        }
    }
}


/**
 * Generic dropdown selector built on stable DropdownMenu API.
 */
@Composable
fun <T> SimpleDropdown(
    label: String?,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Column {
            if (label != null) {
                Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(4.dp))
            }
            OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = optionLabel(selected),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (opt in options) {
                DropdownMenuItem(
                    text = { Text(optionLabel(opt), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        onSelect(opt)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(56.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx: android.content.Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}


/** 28.dp-high pill filter chip without M3 FilterChip minimum-height/padding bloat. */
@Composable
fun CompactFilterPill(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    val visual = LocalVmlVisual.current
    val pillShape = RoundedCornerShape(if (visual.iosStyle || visual.legacyMaterial) visual.controlCornerDp else 9.dp)
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val fg = when {
        !selected -> MaterialTheme.colorScheme.onSurfaceVariant
        visual.iosStyle -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val border = when {
        selected || visual.iosStyle -> BorderStroke(0.dp, Color.Transparent)
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    Surface(
        modifier = modifier.height(28.dp).vmlGlassDecoration(pillShape),
        shape = pillShape,
        color = bg,
        border = border,
        contentColor = fg
    ) {
        Row(
            modifier = Modifier.vmlBouncyClickable(onClick = onClick).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 40.dp-high search text field with fixed metrics (no default 56.dp OutlinedTextField height). */
@Composable
fun CompactSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val visual = LocalVmlVisual.current
    val fieldShape = RoundedCornerShape(if (visual.iosStyle || visual.legacyMaterial) visual.controlCornerDp else 12.dp)
    Surface(
        modifier = modifier.height(40.dp).vmlGlassDecoration(fieldShape),
        shape = fieldShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = if (visual.hasTranslucency) 0.28f else 0.55f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = MaterialTheme.typography.bodyMedium.fontFamily
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (value.isNotEmpty()) {
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier.size(26.dp).clip(CircleShape).clickable { onValueChange("") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(R.string.clear),
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Compact action button using Surface so height can be 32~36.dp (MD3 Button enforces 40.dp minimum). */
@Composable
fun CompactActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
    height: Dp = 34.dp,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    val container = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        primary -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        primary -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.primary
    }
    val visual = LocalVmlVisual.current
    val btnCorner = if (visual.iosStyle || visual.legacyMaterial) visual.controlCornerDp else 10.dp
    val btnShape = RoundedCornerShape(btnCorner)
    val border = if (primary) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
    Surface(
        modifier = modifier.height(height).vmlGlassDecoration(btnShape),
        shape = btnShape,
        color = container,
        border = border,
        contentColor = contentColor
    ) {
        Row(
            modifier = Modifier
                .clip(btnShape)
                .vmlBouncyClickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(15.dp), tint = contentColor)
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(text, style = MaterialTheme.typography.labelMedium, color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CompactPagerButton(
    enabled: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.height(30.dp),
        shape = RoundedCornerShape(15.dp),
        color = if (enabled) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent,
        border = BorderStroke(1.dp, if (enabled) MaterialTheme.colorScheme.outline.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        contentColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(15.dp))
                .vmlBouncyClickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            content()
        }
    }
}
