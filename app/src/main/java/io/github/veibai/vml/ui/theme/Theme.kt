package io.github.veibai.vml.ui.theme

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import io.github.veibai.vml.R
import io.github.veibai.vml.core.prefs.AppSettings
import io.github.veibai.vml.core.prefs.SettingsStore
import java.io.File
import kotlin.math.roundToInt

private val defaultPrimaryLight = lightColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFF3B5BDB),
    onPrimary = androidx.compose.ui.graphics.Color(0xFFFFFFFF),
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFDCE3FF),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF0E1F5B)
)

@Composable
fun VmlTheme(
    settings: AppSettings? = null,
    forceDark: Boolean? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val observedSettings by SettingsStore.get(context).state.collectAsState()
    val s = settings ?: observedSettings

    val systemDark = isSystemInDarkTheme()
    val dark = forceDark ?: when (s.darkMode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }

    val colorScheme: ColorScheme = when {
        s.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> remember(s.themeSeedColor, dark) {
            buildSeedScheme(s.themeSeedColor, dark)
        }
    }

    val defaultFontFamily = remember {
        FontFamily(
            listOf(
                Font(R.font.youzai, FontWeight.Normal),
                Font(R.font.youzai, FontWeight.Medium),
                Font(R.font.youzai, FontWeight.Bold)
            )
        )
    }

    val fontFamily: FontFamily = remember(s.customFontPath) {
        val custom = s.customFontPath?.let { File(it) }
        if (custom != null && custom.isFile && custom.length() > 1024) {
            runCatching {
                FontFamily(
                    listOf(
                        Font(custom, FontWeight.Normal),
                        Font(custom, FontWeight.Medium),
                        Font(custom, FontWeight.Bold)
                    )
                )
            }.getOrDefault(defaultFontFamily)
        } else {
            defaultFontFamily
        }
    }

    val baseTypography = remember { Typography() }
    val typography = remember(fontFamily, baseTypography) {
        baseTypography.copy(
            displayLarge = baseTypography.displayLarge.copy(fontFamily = fontFamily),
            displayMedium = baseTypography.displayMedium.copy(fontFamily = fontFamily),
            displaySmall = baseTypography.displaySmall.copy(fontFamily = fontFamily),
            headlineLarge = baseTypography.headlineLarge.copy(fontFamily = fontFamily),
            headlineMedium = baseTypography.headlineMedium.copy(fontFamily = fontFamily),
            headlineSmall = baseTypography.headlineSmall.copy(fontFamily = fontFamily),
            titleLarge = baseTypography.titleLarge.copy(fontFamily = fontFamily),
            titleMedium = baseTypography.titleMedium.copy(fontFamily = fontFamily),
            titleSmall = baseTypography.titleSmall.copy(fontFamily = fontFamily),
            bodyLarge = baseTypography.bodyLarge.copy(fontFamily = fontFamily),
            bodyMedium = baseTypography.bodyMedium.copy(fontFamily = fontFamily),
            bodySmall = baseTypography.bodySmall.copy(fontFamily = fontFamily),
            labelLarge = baseTypography.labelLarge.copy(fontFamily = fontFamily),
            labelMedium = baseTypography.labelMedium.copy(fontFamily = fontFamily),
            labelSmall = baseTypography.labelSmall.copy(fontFamily = fontFamily)
        )
    }

    val density = LocalDensity.current
    val scaledDensity = remember(density, s.fontScale, s.uiScale) {
        // Scaling LocalDensity.density scales all dp units (cards, buttons, spacing, icons),
        // while fontScale independently scales sp text relative to dp.
        Density(
            density = density.density * s.uiScale.coerceIn(0.70f, 1.35f),
            fontScale = (density.fontScale * s.fontScale).coerceIn(0.8f, 1.4f)
        )
    }

    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}

private fun hslToArgb(hue: Float, sat: Float, light: Float): androidx.compose.ui.graphics.Color {
    val h = ((hue % 360f) + 360f).mod(360f)
    val s = sat.coerceIn(0f, 1f)
    val l = light.coerceIn(0f, 1f)
    val c = (1f - Math.abs(2f * l - 1f)) * s
    val x = c * (1f - Math.abs(((h / 60f) % 2f) - 1f))
    val m = l - c / 2f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return androidx.compose.ui.graphics.Color(r, g, b, 255)
}

private fun hueOf(colorInt: Int): Float {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(colorInt, hsv)
    return hsv[0]
}

private fun satOf(colorInt: Int): Float {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(colorInt, hsv)
    return hsv[1]
}

private fun buildSeedScheme(seedInt: Int, dark: Boolean): ColorScheme {
    val hue = hueOf(seedInt)
    val sat = satOf(seedInt).coerceIn(0.35f, 0.85f)
    val tHue = (hue + 35f) % 360f

    return if (dark) {
        darkColorScheme(
            primary = hslToArgb(hue, (sat * 0.75f), 0.78f),
            onPrimary = hslToArgb(hue, sat.coerceIn(0.4f, 0.8f), 0.16f),
            primaryContainer = hslToArgb(hue, (sat * 0.72f), 0.28f),
            onPrimaryContainer = hslToArgb(hue, (sat * 0.6f), 0.92f),
            secondary = hslToArgb(tHue, (sat * 0.45f), 0.76f),
            onSecondary = hslToArgb(tHue, sat * 0.4f, 0.18f),
            secondaryContainer = hslToArgb(tHue, (sat * 0.4f), 0.27f),
            onSecondaryContainer = hslToArgb(tHue, (sat * 0.35f), 0.9f),
            tertiary = hslToArgb((hue + 65f) % 360f, 0.45f, 0.76f),
            background = hslToArgb(hue, 0.12f, 0.10f),
            onBackground = hslToArgb(hue, 0.12f, 0.92f),
            surface = hslToArgb(hue, 0.12f, 0.11f),
            onSurface = hslToArgb(hue, 0.12f, 0.92f),
            surfaceVariant = hslToArgb(hue, 0.14f, 0.21f),
            onSurfaceVariant = hslToArgb(hue, 0.12f, 0.8f),
            outline = hslToArgb(hue, 0.12f, 0.58f),
            outlineVariant = hslToArgb(hue, 0.12f, 0.3f)
        )
    } else {
        lightColorScheme(
            primary = hslToArgb(hue, sat, 0.42f),
            onPrimary = hslToArgb(hue, sat, 0.98f),
            primaryContainer = hslToArgb(hue, (sat * 0.65f), 0.9f),
            onPrimaryContainer = hslToArgb(hue, sat, 0.14f),
            secondary = hslToArgb(tHue, (sat * 0.45f), 0.38f),
            onSecondary = hslToArgb(tHue, sat * 0.4f, 0.98f),
            secondaryContainer = hslToArgb(tHue, (sat * 0.4f), 0.9f),
            onSecondaryContainer = hslToArgb(tHue, sat * 0.4f, 0.14f),
            tertiary = hslToArgb((hue + 65f) % 360f, 0.48f, 0.4f),
            background = hslToArgb(hue, 0.14f, 0.98f),
            onBackground = hslToArgb(hue, 0.15f, 0.12f),
            surface = hslToArgb(hue, 0.14f, 0.985f),
            onSurface = hslToArgb(hue, 0.15f, 0.12f),
            surfaceVariant = hslToArgb(hue, 0.14f, 0.91f),
            onSurfaceVariant = hslToArgb(hue, 0.14f, 0.36f),
            outline = hslToArgb(hue, 0.12f, 0.55f),
            outlineVariant = hslToArgb(hue, 0.12f, 0.8f)
        )
    }
}
