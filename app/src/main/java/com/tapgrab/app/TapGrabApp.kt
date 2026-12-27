package com.tapgrab.app

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

class TapGrabApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // WebView starts helper processes of this app; only the main one needs the engine.
        if (getProcessName() == packageName) Engine.warmUp(this)
    }
}

data class Language(val code: String, val name: String, val english: String)

/** English is the default. Adding a language: a values-xx/strings.xml file and one line here. */
object Lang {
    val all = listOf(
        Language("en", "English", "English"),
        Language("ar", "العربية", "Arabic"),
        Language("bn", "বাংলা", "Bengali"),
        Language("zh", "中文", "Chinese"),
        Language("nl", "Nederlands", "Dutch"),
        Language("fil", "Filipino", "Filipino"),
        Language("fr", "Français", "French"),
        Language("de", "Deutsch", "German"),
        Language("gu", "ગુજરાતી", "Gujarati"),
        Language("hi", "हिन्दी", "Hindi"),
        Language("id", "Indonesia", "Indonesian"),
        Language("it", "Italiano", "Italian"),
        Language("ja", "日本語", "Japanese"),
        Language("ko", "한국어", "Korean"),
        Language("ms", "Melayu", "Malay"),
        Language("mr", "मराठी", "Marathi"),
        Language("fa", "فارسی", "Persian"),
        Language("pl", "Polski", "Polish"),
        Language("pt", "Português", "Portuguese"),
        Language("pa", "ਪੰਜਾਬੀ", "Punjabi"),
        Language("ru", "Русский", "Russian"),
        Language("es", "Español", "Spanish"),
        Language("sw", "Kiswahili", "Swahili"),
        Language("ta", "தமிழ்", "Tamil"),
        Language("te", "తెలుగు", "Telugu"),
        Language("th", "ไทย", "Thai"),
        Language("tr", "Türkçe", "Turkish"),
        Language("uk", "Українська", "Ukrainian"),
        Language("ur", "اردو", "Urdu"),
        Language("vi", "Tiếng Việt", "Vietnamese")
    )

    fun find(text: String): List<Language> {
        val t = text.trim()
        return all.filter { t.isEmpty() || it.name.contains(t, true) || it.english.contains(t, true) || it.code.equals(t, true) }
    }
    fun current(c: Context): String = Prefs.of(c).getString("lang", "en")!!
    fun set(c: Context, code: String) = Prefs.of(c).edit().putString("lang", code).apply()
    fun wrap(c: Context): Context {
        val cfg = Configuration(c.resources.configuration)
        val locale = Locale.forLanguageTag(current(c))
        cfg.setLocale(locale)
        cfg.setLayoutDirection(locale)
        return c.createConfigurationContext(cfg)
    }
}

object Prefs {
    fun of(c: Context) = c.getSharedPreferences("tapgrab", Context.MODE_PRIVATE)!!
    fun network(c: Context) = of(c).getString("network", "any")!!
    fun engine(c: Context) = SearchEngine.entries.firstOrNull { it.name == of(c).getString("engine", null) } ?: SearchEngine.GOOGLE
    fun put(c: Context, key: String, value: String?) = of(c).edit().putString(key, value).apply()
}
