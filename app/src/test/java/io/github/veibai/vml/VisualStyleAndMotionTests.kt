package io.github.veibai.vml

import io.github.veibai.vml.core.prefs.AppSettings
import io.github.veibai.vml.core.prefs.VisualStyleRules
import io.github.veibai.vml.core.prefs.VmlMotionSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualStyleAndMotionTests {

    @Test
    fun defaults_allVisualModesOffAndIndependent() {
        val s = VisualStyleRules.sanitize(AppSettings())
        assertFalse(s.blurEnabled)
        assertFalse(s.liquidGlassEnabled)
        assertFalse(s.iosStyleEnabled)
        assertFalse(s.materialLegacyStyle)
        assertNull(VisualStyleRules.containerAlpha(s.blurEnabled, s.blurFrostAlpha, s.liquidGlassEnabled, s.glassTintAlpha))
    }

    @Test
    fun iosAndLegacyGoogleAreMutuallyExclusive_iosWinsWhenBothTrue() {
        val s = VisualStyleRules.sanitize(
            AppSettings(iosStyleEnabled = true, materialLegacyStyle = true)
        )
        assertTrue(s.iosStyleEnabled)
        assertFalse(s.materialLegacyStyle)
    }

    @Test
    fun enablingLegacyClearsIosViaSanitizeOrUiSwitch() {
        // UI toggles legacy on while clearing ios explicitly
        val viaUi = AppSettings(iosStyleEnabled = true).let {
            it.copy(materialLegacyStyle = true, iosStyleEnabled = false)
        }.let(VisualStyleRules::sanitize)
        assertFalse(viaUi.iosStyleEnabled)
        assertTrue(viaUi.materialLegacyStyle)

        // Toggling iOS on turns off legacy
        val viaIos = viaUi.let {
            it.copy(iosStyleEnabled = true, materialLegacyStyle = false)
        }.let(VisualStyleRules::sanitize)
        assertTrue(viaIos.iosStyleEnabled)
        assertFalse(viaIos.materialLegacyStyle)
    }

    @Test
    fun blurAndLiquidGlassAreIndependent_canCombineBoth() {
        val s = VisualStyleRules.sanitize(
            AppSettings(blurEnabled = true, liquidGlassEnabled = true)
        )
        assertTrue(s.blurEnabled && s.liquidGlassEnabled)
        val alpha = VisualStyleRules.containerAlpha(s.blurEnabled, s.blurFrostAlpha, s.liquidGlassEnabled, s.glassTintAlpha)
        assertNotNull(alpha)
        assertTrue(alpha!! in 0.15f..0.85f)
    }

    @Test
    fun outOfRangeParametersAreClampedToSafeBounds() {
        val s = VisualStyleRules.sanitize(
            AppSettings(
                blurRadiusDp = 999f,
                blurFrostAlpha = -5f,
                blurSaturation = 0.1f,
                glassTintAlpha = 2f,
                glassRefraction = -1f,
                glassSpecular = 3f
            )
        )
        assertEquals(VisualStyleRules.BLUR_RADIUS_MAX, s.blurRadiusDp)
        assertEquals(VisualStyleRules.BLUR_FROST_MIN, s.blurFrostAlpha)
        assertEquals(VisualStyleRules.BLUR_SAT_MIN, s.blurSaturation)
        assertEquals(VisualStyleRules.GLASS_TINT_MAX, s.glassTintAlpha)
        assertEquals(VisualStyleRules.GLASS_REFRACTION_MIN, s.glassRefraction)
        assertEquals(VisualStyleRules.GLASS_SPECULAR_MAX, s.glassSpecular)
    }

    @Test
    fun uiModeCornerTokensMatchExpectedDesignLanguage() {
        // iOS: 16dp cards, 11dp controls, 28dp sheets
        assertEquals(16f, VisualStyleRules.resolveCardCornerDp(iosStyle = true, legacyMaterial = false))
        assertEquals(11f, VisualStyleRules.resolveControlCornerDp(iosStyle = true, legacyMaterial = false))
        assertEquals(28f, VisualStyleRules.resolveSheetCornerDp(iosStyle = true, legacyMaterial = false))

        // Legacy Google Material: crisp 6dp cards, 4dp controls, 8dp dialogs
        assertEquals(6f, VisualStyleRules.resolveCardCornerDp(iosStyle = false, legacyMaterial = true))
        assertEquals(4f, VisualStyleRules.resolveControlCornerDp(iosStyle = false, legacyMaterial = true))
        assertEquals(8f, VisualStyleRules.resolveSheetCornerDp(iosStyle = false, legacyMaterial = true))

        // Modern Material You: rounded 22dp cards
        assertEquals(22f, VisualStyleRules.resolveCardCornerDp(iosStyle = false, legacyMaterial = false))
    }

    @Test
    fun containerAlpha_variesMonotonicallyWithGlassTintParameter() {
        val low = VisualStyleRules.containerAlpha(false, 0.42f, true, 0.2f)!!
        val high = VisualStyleRules.containerAlpha(false, 0.42f, true, 0.8f)!!
        assertTrue(high > low)

        val lowFrost = VisualStyleRules.containerAlpha(true, 0.15f, false, 0.3f)!!
        val highFrost = VisualStyleRules.containerAlpha(true, 0.85f, false, 0.3f)!!
        assertTrue("Higher frosted tint intensity means denser/more opaque frost veil", lowFrost > highFrost)
    }

    @Test
    fun appleSpringMotionSpecsArePhysicallyPlausibleAndBounded() {
        assertTrue(VmlMotionSpec.isPhysicalSpring(VmlMotionSpec.INTERACTIVE_DAMPING, VmlMotionSpec.INTERACTIVE_STIFFNESS))
        assertTrue(VmlMotionSpec.isPhysicalSpring(VmlMotionSpec.STANDARD_DAMPING, VmlMotionSpec.STANDARD_STIFFNESS))
        assertTrue(VmlMotionSpec.isPhysicalSpring(VmlMotionSpec.GENTLE_DAMPING, VmlMotionSpec.GENTLE_STIFFNESS))

        // Interactive spring has lower damping (gentle bounce) than standard/gentle settle springs
        assertTrue(VmlMotionSpec.INTERACTIVE_DAMPING < VmlMotionSpec.STANDARD_DAMPING)
        assertTrue(VmlMotionSpec.STANDARD_DAMPING < VmlMotionSpec.GENTLE_DAMPING)

        // Press down scale must be a slight dip (not collapsing to zero, not enlarging)
        assertTrue(VmlMotionSpec.PRESS_SCALE in 0.85f..0.99f)
        assertTrue(VmlMotionSpec.PRESS_ALPHA in 0.7f..0.99f)
    }

    @Test
    fun iOSSwitchGeometryFollowsHumanInterfaceGuidelinesProportions() {
        val trackW = VisualStyleRules.IOS_SWITCH_WIDTH_DP
        val trackH = VisualStyleRules.IOS_SWITCH_HEIGHT_DP
        val knob = VisualStyleRules.IOS_KNOB_DIAMETER_DP
        assertTrue(trackW > trackH * 1.4f)
        assertTrue(knob < trackH && knob >= trackH - 6f)
        val travel = trackW - knob - 4f
        assertTrue(travel > 0f)
    }
}
