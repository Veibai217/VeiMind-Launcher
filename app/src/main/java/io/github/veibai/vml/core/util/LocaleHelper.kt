package io.github.veibai.vml.core.util

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import io.github.veibai.vml.core.prefs.SettingsStore
import java.util.Locale

object LocaleHelper {

    fun wrap(context: Context, tag: String = SettingsStore.get(context).current.localeTag): Context {
        val locale = localeFor(tag) ?: return context
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }

    fun localeFor(tag: String): Locale? = when (tag) {
        "zh-CN" -> Locale.SIMPLIFIED_CHINESE
        "zh-TW" -> Locale.TRADITIONAL_CHINESE
        "en" -> Locale.ENGLISH
        else -> null // system
    }

    fun currentLocale(context: Context): Locale =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.resources.configuration.locales[0] ?: Locale.getDefault()
        } else {
            @Suppress("DEPRECATION")
            context.resources.configuration.locale ?: Locale.getDefault()
        }
}
