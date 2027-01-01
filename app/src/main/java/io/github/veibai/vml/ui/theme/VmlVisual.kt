@file:Suppress("DEPRECATION")

package io.github.veibai.vml.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.veibai.vml.core.prefs.AppSettings
import io.github.veibai.vml.core.prefs.VisualStyleRules
import io.github.veibai.vml.core.prefs.VmlMotionSpec

/**
 * Immutable snapshot of the launcher's active visual & material mode, propagated through
 * CompositionLocal so every screen, card, dialog, drawer, pill and switch stays in sync.
 */
data class VmlVisualState(
    val blurEnabled: Boolean = false,
    val blurRadiusDp: Float = VisualStyleRules.BLUR_RADIUS_DEFAULT,
    val blurFrostAlpha: Float = VisualStyleRules.BLUR_FROST_DEFAULT,
    val blurSaturation: Float = VisualStyleRules.BLUR_SAT_DEFAULT,
    val liquidGlassEnabled: Boolean = false,
    val glassTintAlpha: Float = VisualStyleRules.GLASS_TINT_DEFAULT,
    val glassRefraction: Float = VisualStyleRules.GLASS_REFRACTION_DEFAULT,
    val glassSpecular: Float = VisualStyleRules.GLASS_SPECULAR_DEFAULT,
    val iosStyle: Boolean = false,
    val legacyMaterial: Boolean = false,
    val dark: Boolean = true,
    val customBackgroundActive: Boolean = false
) {
    val hasTranslucency: Boolean get() = blurEnabled || liquidGlassEnabled || customBackgroundActive

    val cardCornerDp: Dp get() = VisualStyleRules.resolveCardCornerDp(iosStyle, legacyMaterial).dp
    val controlCornerDp: Dp get() = VisualStyleRules.resolveControlCornerDp(iosStyle, legacyMaterial).dp
    val sheetCornerDp: Dp get() = VisualStyleRules.resolveSheetCornerDp(iosStyle, legacyMaterial).dp

    val cardShape: Shape get() = RoundedCornerShape(cardCornerDp)
    val controlShape: Shape get() = RoundedCornerShape(controlCornerDp)

    /** Non-null alpha for panel containers when blur or liquid glass is active. */
    val panelContainerAlpha: Float?
        get() = VisualStyleRules.containerAlpha(blurEnabled, blurFrostAlpha, liquidGlassEnabled, glassTintAlpha, customBackgroundActive)

    companion object {
        fun fromSettings(s: AppSettings, dark: Boolean): VmlVisualState = VmlVisualState(
            blurEnabled = s.blurEnabled,
            blurRadiusDp = s.blurRadiusDp,
            blurFrostAlpha = s.blurFrostAlpha,
            blurSaturation = s.blurSaturation,
            liquidGlassEnabled = s.liquidGlassEnabled,
            glassTintAlpha = s.glassTintAlpha,
            glassRefraction = s.glassRefraction,
            glassSpecular = s.glassSpecular,
            iosStyle = s.iosStyleEnabled,
            legacyMaterial = s.materialLegacyStyle,
            dark = dark,
            customBackgroundActive = s.customBackgroundEnabled && s.customBackgroundPath.isNotBlank()
        )
    }
}

val LocalVmlVisual = staticCompositionLocalOf { VmlVisualState() }

/**
 * Draws Liquid Glass specular sheen, meniscus refraction and luminous rim over the component
 * (after background & content have been drawn, using translucent strokes so text stays crisp),
 * or a soft frosted rim when only Gaussian blur is enabled.
 */
fun Modifier.vmlGlassDecoration(shape: Shape): Modifier = composed {
    val v = LocalVmlVisual.current
    if (!v.liquidGlassEnabled && !v.blurEnabled) return@composed Modifier

    val spec = v.glassSpecular.coerceIn(0f, 1f)
    val ref = v.glassRefraction.coerceIn(0f, 1f)
    val liquid = v.liquidGlassEnabled
    val dark = v.dark

    val innerSheen = Modifier.drawWithContent {
        drawContent()
        if (liquid) {
            // Subtle bottom meniscus refraction shadow suggesting glass thickness
            drawRect(
                brush = Brush.verticalGradient(
                    0.74f to Color.Transparent,
                    1f to Color.Black.copy(alpha = (0.12f * ref))
                )
            )
            // Diagonal specular sheen band
            drawRect(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0f to Color.White.copy(alpha = (0.13f * spec)),
                        (0.16f + 0.22f * ref) to Color.White.copy(alpha = (0.03f * spec)),
                        0.50f to Color.Transparent,
                        1f to Color.White.copy(alpha = (0.04f * spec))
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
            )
            // Top specular lens reflection highlight
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = (0.50f * spec)),
                        Color.White.copy(alpha = (0.18f * spec)),
                        Color.Transparent
                    ),
                    startX = size.width * 0.12f,
                    endX = size.width * 0.88f
                ),
                start = Offset(size.width * 0.12f, 1.8.dp.toPx()),
                end = Offset(size.width * 0.88f, 1.8.dp.toPx()),
                strokeWidth = (1.1f + 1.4f * ref).dp.toPx()
            )
        }
    }

    if (liquid) {
        val rimBrush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = (0.55f * spec).coerceIn(0.06f, 0.78f)),
                Color.White.copy(alpha = (0.14f * spec)),
                Color(0xFF80D8FF).copy(alpha = (0.28f * ref)),
                Color.White.copy(alpha = (0.38f * spec).coerceIn(0.06f, 0.65f))
            ),
            start = Offset(0f, 0f),
            end = Offset(900f, 900f)
        )
        this.then(innerSheen).border(width = (1.0f + 0.6f * ref).dp, brush = rimBrush, shape = shape)
    } else {
        this.then(innerSheen).border(width = 1.dp, color = Color.White.copy(alpha = if (dark) 0.16f else 0.50f), shape = shape)
    }
}

/**
 * Apple-style spring press feedback (scale + opacity dip on press, springy rebound on release).
 * Pass the same [interactionSource] that backs the component's clickable modifier.
 */
@Composable
fun Modifier.vmlPressBounce(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = VmlMotionSpec.PRESS_SCALE
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = VmlMotionSpec.INTERACTIVE_DAMPING,
            stiffness = VmlMotionSpec.INTERACTIVE_STIFFNESS
        ),
        label = "vml_press_scale"
    )
    val alphaAnim by animateFloatAsState(
        targetValue = if (pressed && enabled) VmlMotionSpec.PRESS_ALPHA else 1f,
        animationSpec = spring(
            dampingRatio = VmlMotionSpec.STANDARD_DAMPING,
            stiffness = VmlMotionSpec.INTERACTIVE_STIFFNESS
        ),
        label = "vml_press_alpha"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        alpha = alphaAnim
    }
}

/**
 * Clickable modifier with built-in Apple-style spring press bounce.
 * Uses no ripple ink in iOS mode (iOS controls dim & scale instead of rippling).
 */
@Composable
fun Modifier.vmlBouncyClickable(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val ios = LocalVmlVisual.current.iosStyle
    val indication = if (ios) null else LocalIndication.current
    return this
        .vmlPressBounce(interactionSource = interactionSource, enabled = enabled)
        .clickable(
            interactionSource = interactionSource,
            indication = indication,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * Unified Switch used across all launcher settings:
 * - When iOS UI style is enabled: draws a native-feeling Cupertino switch with system green track,
 *   spring-animated white knob, and subtle jelly stretch while pressed.
 * - Otherwise: renders the Material 3 switch following the active color scheme.
 */
@Composable
fun VmlSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val v = LocalVmlVisual.current
    if (!v.iosStyle) {
        Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled)
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val position by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.74f,
            stiffness = VmlMotionSpec.INTERACTIVE_STIFFNESS
        ),
        label = "cupertino_knob_pos"
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) Color(0xFF34C759) else (if (v.dark) Color(0xFF39393D) else Color(0xFFE9E9EA)),
        animationSpec = tween(180),
        label = "cupertino_track_color"
    )
    val pressed by interactionSource.collectIsPressedAsState()
    val knobWidth by animateDpAsState(
        targetValue = if (pressed && enabled) (VisualStyleRules.IOS_KNOB_DIAMETER_DP + 3f).dp else VisualStyleRules.IOS_KNOB_DIAMETER_DP.dp,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "cupertino_knob_width"
    )

    val trackW = VisualStyleRules.IOS_SWITCH_WIDTH_DP.dp
    val trackH = VisualStyleRules.IOS_SWITCH_HEIGHT_DP.dp
    val pad = 2.dp
    val maxOffset = trackW - knobWidth - pad * 2

    Box(
        modifier = modifier
            .size(width = trackW, height = trackH)
            .clip(CircleShape)
            .background(trackColor)
            .toggleable(
                value = checked,
                onValueChange = { onCheckedChange?.invoke(it) },
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = null
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        // Soft drop shadow under knob + white knob body (pure draw layers, zero RenderNode dependency)
        Box(
            modifier = Modifier
                .padding(start = pad)
                .offset(x = maxOffset * position)
                .size(width = knobWidth, height = VisualStyleRules.IOS_KNOB_DIAMETER_DP.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset(y = 1.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.18f))
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(if (enabled) Color.White else Color(0xFFF2F2F2))
            )
        }
    }
}


/**
 * Renders the user's custom wallpaper underneath all launcher surfaces.
 * Bitmap is decoded once per path on IO dispatcher; uses background-color veil (not pure black)
 * so text contrast stays correct in both light and dark themes.
 */
@Composable
fun CustomBackgroundLayer(
    path: String,
    enabled: Boolean,
    dimAlpha: Float,
    blurDp: Float,
    modifier: Modifier = Modifier
) {
    val active = enabled && path.isNotBlank() && java.io.File(path).isFile
    if (!active) return
    val bitmap by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, path) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
                android.graphics.BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val bmp = bitmap ?: return
    val veilColor = MaterialTheme.colorScheme.background.copy(alpha = dimAlpha.coerceIn(0f, 0.95f))
    val v = LocalVmlVisual.current
    // Gaussian blur settings also act on the user's custom wallpaper so the radius & saturation
    // sliders stay meaningful without painting any artificial light blobs behind the UI.
    val effectiveBlurDp = if (v.blurEnabled) maxOf(blurDp, v.blurRadiusDp) else blurDp
    val effectiveSat = if (v.blurEnabled) v.blurSaturation.coerceIn(1f, 2f) else 1f
    val blurMod = if (effectiveBlurDp > 0.5f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(radius = effectiveBlurDp.dp)
    } else {
        Modifier
    }
    val satFilter = if (effectiveSat > 1.005f) {
        androidx.compose.ui.graphics.ColorFilter.colorMatrix(
            androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(effectiveSat) }
        )
    } else null
    Box(modifier = modifier.fillMaxSize()) {
        androidx.compose.foundation.Image(
            bitmap = bmp,
            contentDescription = null,
            colorFilter = satFilter,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(blurMod)
        )
        Box(modifier = Modifier.fillMaxSize().background(veilColor))
    }
}
