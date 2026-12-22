package com.forge.nightforgefast.di

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Applies the user's interface-language choice to every context the app
 * creates, so strings (including notification text) come from the matching
 * `values-*` resources.
 *
 * This is the manual, works-on-every-API-level variant rather than Android 13's
 * per-app locale API: the override is applied in [com.forge.nightforgefast.ForgeApp.attachBaseContext],
 * which covers activities, services and the application context alike.
 */
object LocaleHelper {

    const val PREFS = "forge_settings"
    const val KEY_UI_LANGUAGE = "ui_language"

    /** The saved tag (English when unset), read without building AppSettings. */
    fun savedTag(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_UI_LANGUAGE, UiLanguage.ENGLISH.tag)
            ?.takeIf { it.isNotEmpty() } ?: UiLanguage.ENGLISH.tag

    /**
     * Returns [base] configured for the saved language, or [base] unchanged
     * when the user follows the system language.
     */
    fun wrap(base: Context): Context {
        val tag = savedTag(base)
        if (tag.isEmpty()) return base
        val locale = Locale.forLanguageTag(tag)
        if (locale.language.isEmpty()) return base
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
