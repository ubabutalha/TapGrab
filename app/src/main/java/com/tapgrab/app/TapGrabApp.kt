package com.tapgrab.app

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

class TapGrabApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // WebView starts helper processes of this app; only the main one needs the engine.
        if (getProcessName() == packageName) { Queue.load(this); Engine.warmUp(this) }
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
        val night = when (Prefs.theme(c)) { "dark" -> Configuration.UI_MODE_NIGHT_YES; "light" -> Configuration.UI_MODE_NIGHT_NO; else -> 0 }
        if (night != 0) cfg.uiMode = cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or night
        return c.createConfigurationContext(cfg)
    }
}

object Prefs {
    fun of(c: Context) = c.getSharedPreferences("tapgrab", Context.MODE_PRIVATE)!!
    fun network(c: Context) = of(c).getString("network", "any")!!
    fun theme(c: Context) = of(c).getString("theme", "dark")!!
    fun suggestsCopied(c: Context) = of(c).getBoolean("clipboard", true)
    /** How many downloads run side by side, 1 to 5. */
    fun parallel(c: Context) = of(c).getInt("parallel", 1).coerceIn(1, 5)
    /** Downloads pause below this charge; 0 is off. */
    fun battery(c: Context) = of(c).getInt("battery", 15)
    /** Changes when the screens must be drawn again. */
    fun look(c: Context) = Lang.current(c) + theme(c)
    fun engine(c: Context) = SearchEngine.entries.firstOrNull { it.name == of(c).getString("engine", null) } ?: SearchEngine.GOOGLE
    fun put(c: Context, key: String, value: String?) = of(c).edit().putString(key, value).apply()
}
