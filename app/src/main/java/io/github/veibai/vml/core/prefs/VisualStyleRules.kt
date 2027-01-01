package io.github.veibai.vml.core.prefs

/**
 * Pure-Kotlin rules and parameter bounds for the launcher-wide visual system
 * (Gaussian blur, Liquid Glass, Cupertino / iOS UI, Google Material You vs legacy Material)
 * and Apple-style spring motion specifications.
 *
 * Keeping these as pure functions allows exhaustive JVM unit testing without Android runtime.
 */
object VisualStyleRules {

    // Gaussian blur parameter bounds
    const val BLUR_RADIUS_MIN = 0f
    const val BLUR_RADIUS_MAX = 40f
    const val BLUR_RADIUS_DEFAULT = 22f

    const val BLUR_FROST_MIN = 0.10f
    const val BLUR_FROST_MAX = 0.85f
    const val BLUR_FROST_DEFAULT = 0.42f

    const val BLUR_SAT_MIN = 1.0f
    const val BLUR_SAT_MAX = 2.0f
    const val BLUR_SAT_DEFAULT = 1.35f

    // Liquid Glass parameter bounds
    const val GLASS_TINT_MIN = 0.15f
    const val GLASS_TINT_MAX = 0.85f
    const val GLASS_TINT_DEFAULT = 0.34f

    const val GLASS_REFRACTION_MIN = 0f
    const val GLASS_REFRACTION_MAX = 1f
    const val GLASS_REFRACTION_DEFAULT = 0.65f

    const val GLASS_SPECULAR_MIN = 0f
    const val GLASS_SPECULAR_MAX = 1f
    const val GLASS_SPECULAR_DEFAULT = 0.65f

    // Custom background image parameter bounds
    const val CUSTOM_BG_DIM_MIN = 0.05f
    const val CUSTOM_BG_DIM_MAX = 0.90f
    const val CUSTOM_BG_DIM_DEFAULT = 0.62f
    const val CUSTOM_BG_BLUR_MIN = 0f
    const val CUSTOM_BG_BLUR_MAX = 30f
    const val CUSTOM_BG_BLUR_DEFAULT = 0f

    // iOS / Apple-style switch chrome (not adjustable by user, matches Apple HIG proportions)
    const val IOS_SWITCH_WIDTH_DP = 50f
    const val IOS_SWITCH_HEIGHT_DP = 30f
    const val IOS_KNOB_DIAMETER_DP = 26f

    /**
     * Clamp all numeric visual parameters and enforce the mutual exclusion between
     * iOS appearance (option 3) and legacy Google Material appearance (option 4).
     * Blur (option 1) and Liquid Glass (option 2) are independent and may combine.
     */
    fun sanitize(s: AppSettings): AppSettings {
        val ios = s.iosStyleEnabled
        val legacy = if (ios) false else s.materialLegacyStyle
        return s.copy(
            iosStyleEnabled = ios,
            materialLegacyStyle = legacy,
            blurRadiusDp = s.blurRadiusDp.coerceIn(BLUR_RADIUS_MIN, BLUR_RADIUS_MAX),
            blurFrostAlpha = s.blurFrostAlpha.coerceIn(BLUR_FROST_MIN, BLUR_FROST_MAX),
            blurSaturation = s.blurSaturation.coerceIn(BLUR_SAT_MIN, BLUR_SAT_MAX),
            glassTintAlpha = s.glassTintAlpha.coerceIn(GLASS_TINT_MIN, GLASS_TINT_MAX),
            glassRefraction = s.glassRefraction.coerceIn(GLASS_REFRACTION_MIN, GLASS_REFRACTION_MAX),
            glassSpecular = s.glassSpecular.coerceIn(GLASS_SPECULAR_MIN, GLASS_SPECULAR_MAX),
            customBgDimAlpha = s.customBgDimAlpha.coerceIn(CUSTOM_BG_DIM_MIN, CUSTOM_BG_DIM_MAX),
            customBgBlurDp = s.customBgBlurDp.coerceIn(CUSTOM_BG_BLUR_MIN, CUSTOM_BG_BLUR_MAX)
        )
    }

    /** Resolve corner radius token (dp) for cards across the three UI modes. */
    fun resolveCardCornerDp(iosStyle: Boolean, legacyMaterial: Boolean): Float = when {
        iosStyle -> 16f
        legacyMaterial -> 6f
        else -> 22f
    }

    /** Resolve corner radius token (dp) for compact controls (buttons, pills, inputs). */
    fun resolveControlCornerDp(iosStyle: Boolean, legacyMaterial: Boolean): Float = when {
        iosStyle -> 11f
        legacyMaterial -> 4f
        else -> 10f
    }

    /** Resolve corner radius token (dp) for dialog and sheet surfaces. */
    fun resolveSheetCornerDp(iosStyle: Boolean, legacyMaterial: Boolean): Float = when {
        iosStyle -> 28f
        legacyMaterial -> 8f
        else -> 28f
    }

    /**
     * Alpha for card/panel container colors when translucency modes are active.
     * Returns null when both blur and liquid glass are disabled (keep solid opaque surfaces).
     */
    fun containerAlpha(
        blurEnabled: Boolean,
        blurFrostAlpha: Float,
        liquidGlassEnabled: Boolean,
        glassTintAlpha: Float,
        customBackgroundActive: Boolean = false
    ): Float? {
        if (!blurEnabled && !liquidGlassEnabled) return if (customBackgroundActive) 0.74f else null
        val glassA = glassTintAlpha.coerceIn(GLASS_TINT_MIN, GLASS_TINT_MAX)
        val blurA = (1f - blurFrostAlpha.coerceIn(BLUR_FROST_MIN, BLUR_FROST_MAX) * 0.85f).coerceIn(0.15f, 0.75f)
        return when {
            liquidGlassEnabled && blurEnabled -> ((glassA + blurA) * 0.5f).coerceIn(0.15f, 0.85f)
            liquidGlassEnabled -> glassA
            else -> blurA
        }
    }
}

/**
 * Spring animation constants tuned after Apple's iOS system motion profiles.
 * Pure data so unit tests can assert physical plausibility.
 */
object VmlMotionSpec {
    // Crisp interactive bounce (buttons, switch knobs, chips): lively overshoot, fast settle
    const val INTERACTIVE_DAMPING = 0.68f
    const val INTERACTIVE_STIFFNESS = 520f

    // Standard iOS UI spring (sheets, cards, page pushes): smooth with gentle settle
    const val STANDARD_DAMPING = 0.82f
    const val STANDARD_STIFFNESS = 360f

    // Gentle large-surface spring (drawer, large cards, overlays)
    const val GENTLE_DAMPING = 0.88f
    const val GENTLE_STIFFNESS = 280f

    // iOS control press-down feel: slight scale & opacity dip, springy release
    const val PRESS_SCALE = 0.965f
    const val PRESS_ALPHA = 0.88f

    fun isPhysicalSpring(damping: Float, stiffness: Float): Boolean {
        return damping in 0.3f..1.2f && stiffness in 100f..1200f
    }
}
