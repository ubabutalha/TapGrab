package com.tapgrab.app

import android.app.Application
import android.content.Context

class TapGrabApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Engine.warmUp(this)
    }
}

/** English is the default; the person can switch to one of five more languages. */
object Lang {
    val all = listOf("en" to "English", "zh" to "中文", "hi" to "हिन्दी", "es" to "Español", "ar" to "العربية", "fr" to "Français")
    private fun prefs(c: Context) = c.getSharedPreferences("tapgrab", Context.MODE_PRIVATE)
    fun current(c: Context): String = prefs(c).getString("lang", "en")!!
    fun set(c: Context, code: String) = prefs(c).edit().putString("lang", code).apply()
    fun wrap(c: Context): Context {
        val cfg = android.content.res.Configuration(c.resources.configuration)
        val locale = java.util.Locale.forLanguageTag(current(c))
        cfg.setLocale(locale)
        cfg.setLayoutDirection(locale)
        return c.createConfigurationContext(cfg)
    }
}
