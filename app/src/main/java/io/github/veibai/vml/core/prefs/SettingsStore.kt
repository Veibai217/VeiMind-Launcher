package io.github.veibai.vml.core.prefs

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class AppSettings(
    val themeSeedColor: Int = 0x3B5BDB,
    val useDynamicColor: Boolean = false,
    val darkMode: String = "system", // system | light | dark
    val customFontPath: String? = null,
    val fontScale: Float = 1.0f,
    val uiScale: Float = 1.0f,
    val localeTag: String = "zh-CN", // system | zh-CN | zh-TW | en
    val customLogoPath: String? = null,
    val iconAliasIndex: Int = 0, // 0 white(default), 1 blue, 2 green, 3 purple, 4 amber
    val mirrorMode: String = "auto", // auto | direct | ghproxy | custom
    val customMirrorPrefix: String = "https://v4.gh-proxy.org/",
    val defaultRamMb: Int = 1024,
    val defaultJavaVersion: Int = 21, // 17, 21 or 25
    val disableAudio: Boolean = false,
    val defaultMobileUi: Boolean = false,
    val autoCheckUpdate: Boolean = true,
    val updateRepo: String = "Veibai217/VeiMind-Launcher",
    val ignoredUpdateVersion: String = "",
    val selectedInstanceId: String? = null,
    // Visual upgrades (1) Gaussian blur + params, (2) Liquid Glass + params, (3) iOS UI, (4) legacy Google Material
    val blurEnabled: Boolean = false,
    val blurRadiusDp: Float = VisualStyleRules.BLUR_RADIUS_DEFAULT,
    val blurFrostAlpha: Float = VisualStyleRules.BLUR_FROST_DEFAULT,
    val blurSaturation: Float = VisualStyleRules.BLUR_SAT_DEFAULT,
    val liquidGlassEnabled: Boolean = false,
    val glassTintAlpha: Float = VisualStyleRules.GLASS_TINT_DEFAULT,
    val glassRefraction: Float = VisualStyleRules.GLASS_REFRACTION_DEFAULT,
    val glassSpecular: Float = VisualStyleRules.GLASS_SPECULAR_DEFAULT,
    val iosStyleEnabled: Boolean = false,
    val materialLegacyStyle: Boolean = false,
    val customBackgroundPath: String = "",
    val customBackgroundEnabled: Boolean = false,
    val customBgDimAlpha: Float = VisualStyleRules.CUSTOM_BG_DIM_DEFAULT,
    val customBgBlurDp: Float = VisualStyleRules.CUSTOM_BG_BLUR_DEFAULT
)

/**
 * Single source of truth for persistent user preferences, backed by SharedPreferences
 * and exposed as a StateFlow for Jetpack Compose recomposition.
 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("veimind_settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    val current: AppSettings get() = _state.value

    private fun load(): AppSettings {
        return AppSettings(
            themeSeedColor = prefs.getInt("theme_seed", 0x3B5BDB),
            useDynamicColor = prefs.getBoolean("dynamic_color", false),
            darkMode = prefs.getString("dark_mode", "system") ?: "system",
            customFontPath = prefs.getString("font_path", null),
            fontScale = prefs.getFloat("font_scale", 1.0f).coerceIn(0.85f, 1.25f),
            uiScale = prefs.getFloat("ui_scale", 1.0f).coerceIn(0.70f, 1.35f),
            localeTag = prefs.getString("locale_tag", "zh-CN") ?: "zh-CN",
            customLogoPath = prefs.getString("custom_logo", null),
            iconAliasIndex = prefs.getInt("icon_alias", 0).coerceIn(0, 4),
            mirrorMode = prefs.getString("mirror_mode", "auto") ?: "auto",
            customMirrorPrefix = prefs.getString("mirror_prefix", "https://v4.gh-proxy.org/")
                ?: "https://v4.gh-proxy.org/",
            defaultRamMb = prefs.getInt("default_ram", 1024).coerceIn(256, 8192),
            defaultJavaVersion = prefs.getInt("java_version", 21).let { if (it in listOf(17, 21, 25)) it else 21 },
            disableAudio = prefs.getBoolean("disable_audio", false),
            defaultMobileUi = prefs.getBoolean("mobile_ui_default", false),
            autoCheckUpdate = prefs.getBoolean("auto_update", true),
            updateRepo = prefs.getString("update_repo", "Veibai217/VeiMind-Launcher")
                ?: "Veibai217/VeiMind-Launcher",
            ignoredUpdateVersion = prefs.getString("ignored_update", "") ?: "",
            selectedInstanceId = prefs.getString("selected_instance", null),
            blurEnabled = prefs.getBoolean("blur_enabled", false),
            blurRadiusDp = prefs.getFloat("blur_radius_dp", VisualStyleRules.BLUR_RADIUS_DEFAULT),
            blurFrostAlpha = prefs.getFloat("blur_frost_alpha", VisualStyleRules.BLUR_FROST_DEFAULT),
            blurSaturation = prefs.getFloat("blur_saturation", VisualStyleRules.BLUR_SAT_DEFAULT),
            liquidGlassEnabled = prefs.getBoolean("liquid_glass_enabled", false),
            glassTintAlpha = prefs.getFloat("glass_tint_alpha", VisualStyleRules.GLASS_TINT_DEFAULT),
            glassRefraction = prefs.getFloat("glass_refraction", VisualStyleRules.GLASS_REFRACTION_DEFAULT),
            glassSpecular = prefs.getFloat("glass_specular", VisualStyleRules.GLASS_SPECULAR_DEFAULT),
            iosStyleEnabled = prefs.getBoolean("ios_style_enabled", false),
            materialLegacyStyle = prefs.getBoolean("material_legacy_style", false),
            customBackgroundPath = prefs.getString("custom_bg_path", "") ?: "",
            customBackgroundEnabled = prefs.getBoolean("custom_bg_enabled", false),
            customBgDimAlpha = prefs.getFloat("custom_bg_dim_alpha", VisualStyleRules.CUSTOM_BG_DIM_DEFAULT),
            customBgBlurDp = prefs.getFloat("custom_bg_blur_dp", VisualStyleRules.CUSTOM_BG_BLUR_DEFAULT)
        ).let(VisualStyleRules::sanitize)
    }

    private fun persist(s: AppSettings) {
        prefs.edit()
            .putInt("theme_seed", s.themeSeedColor)
            .putBoolean("dynamic_color", s.useDynamicColor)
            .putString("dark_mode", s.darkMode)
            .putString("font_path", s.customFontPath)
            .putFloat("font_scale", s.fontScale)
            .putFloat("ui_scale", s.uiScale.coerceIn(0.70f, 1.35f))
            .putString("locale_tag", s.localeTag)
            .putString("custom_logo", s.customLogoPath)
            .putInt("icon_alias", s.iconAliasIndex)
            .putString("mirror_mode", s.mirrorMode)
            .putString("mirror_prefix", s.customMirrorPrefix)
            .putInt("default_ram", s.defaultRamMb)
            .putInt("java_version", s.defaultJavaVersion)
            .putBoolean("disable_audio", s.disableAudio)
            .putBoolean("mobile_ui_default", s.defaultMobileUi)
            .putBoolean("auto_update", s.autoCheckUpdate)
            .putString("update_repo", s.updateRepo)
            .putString("ignored_update", s.ignoredUpdateVersion)
            .putString("selected_instance", s.selectedInstanceId)
            .putBoolean("blur_enabled", s.blurEnabled)
            .putFloat("blur_radius_dp", s.blurRadiusDp)
            .putFloat("blur_frost_alpha", s.blurFrostAlpha)
            .putFloat("blur_saturation", s.blurSaturation)
            .putBoolean("liquid_glass_enabled", s.liquidGlassEnabled)
            .putFloat("glass_tint_alpha", s.glassTintAlpha)
            .putFloat("glass_refraction", s.glassRefraction)
            .putFloat("glass_specular", s.glassSpecular)
            .putBoolean("ios_style_enabled", s.iosStyleEnabled)
            .putBoolean("material_legacy_style", s.materialLegacyStyle)
            .putString("custom_bg_path", s.customBackgroundPath)
            .putBoolean("custom_bg_enabled", s.customBackgroundEnabled)
            .putFloat("custom_bg_dim_alpha", s.customBgDimAlpha)
            .putFloat("custom_bg_blur_dp", s.customBgBlurDp)
            .apply()
        _state.value = VisualStyleRules.sanitize(s)
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = VisualStyleRules.sanitize(transform(_state.value))
        persist(next)
    }

    companion object {
        @Volatile private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also { instance = it }
            }
    }
}
