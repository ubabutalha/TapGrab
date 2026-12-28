package com.tapgrab.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Names of well-known sites; others show their address. */
object Sites {
    private val names = listOf("YouTube" to listOf("youtube.com", "youtu.be"), "Facebook" to listOf("facebook.com", "fb.watch", "fb.com"), "Instagram" to listOf("instagram.com"),
        "TikTok" to listOf("tiktok.com"), "X" to listOf("twitter.com", "x.com"), "Pinterest" to listOf("pinterest.com", "pin.it"), "Reddit" to listOf("reddit.com", "redd.it"),
        "Vimeo" to listOf("vimeo.com"), "Dailymotion" to listOf("dailymotion.com", "dai.ly"), "SoundCloud" to listOf("soundcloud.com"), "Threads" to listOf("threads.net", "threads.com"),
        "Snapchat" to listOf("snapchat.com"), "LinkedIn" to listOf("linkedin.com"), "Twitch" to listOf("twitch.tv"), "Likee" to listOf("likee.video"), "Tumblr" to listOf("tumblr.com"))

    fun name(url: String): String {
        val host = Regex("""^https?://([^/:?#]+)""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase()?.removePrefix("www.") ?: return ""
        // pinterest.co.uk and the like share the first part of the name.
        return names.firstOrNull { (_, hosts) -> hosts.any { host == it || host.endsWith(".$it") } }?.first
            ?: (if (Regex("""(^|\.)pinterest\.[a-z.]+$""").containsMatchIn(host)) "Pinterest" else host)
    }
}

/** What was downloaded, from where and when. Feeds the site list, the report and the backup. */
object Log {
    data class Entry(val url: String, val title: String, val name: String, val uri: String?, val kind: Kind, val site: String, val size: Long, val time: Long)
    data class Month(val files: Map<Kind, Int>, val sites: List<Pair<String, Int>>, val bytes: Long) { val total get() = files.values.sum() }

    private class Base(c: Context) : SQLiteOpenHelper(c.applicationContext, "log.db", null, 1) {
        override fun onCreate(d: SQLiteDatabase) {
            d.execSQL("CREATE TABLE log(id INTEGER PRIMARY KEY, url TEXT, title TEXT, name TEXT, uri TEXT, kind TEXT, site TEXT, size INTEGER, time INTEGER, gone INTEGER DEFAULT 0)")
            d.execSQL("CREATE TABLE traffic(month INTEGER PRIMARY KEY, bytes INTEGER)")
        }
        override fun onUpgrade(d: SQLiteDatabase, a: Int, b: Int) {}
    }
    private var base: Base? = null
    @Synchronized private fun db(c: Context) = (base ?: Base(c).also { base = it }).writableDatabase
    /** For tests, which start with a fresh app each time. */
    @Synchronized fun close() { base?.close(); base = null }

    /** 202612 for December 2026. */
    fun month(millis: Long = System.currentTimeMillis()) = Calendar.getInstance().apply { timeInMillis = millis }.let { it[Calendar.YEAR] * 100 + it[Calendar.MONTH] + 1 }
    fun shift(month: Int, by: Int): Int = (month / 100 * 12 + month % 100 - 1 + by).let { it / 12 * 100 + it % 12 + 1 }
    private fun range(month: Int): Pair<Long, Long> {
        fun start(m: Int) = Calendar.getInstance().apply { clear(); set(m / 100, m % 100 - 1, 1) }.timeInMillis / 1000
        return start(month) to start(shift(month, 1))
    }

    fun add(c: Context, m: Media, name: String, uri: Uri, kind: Kind, size: Long, time: Long = System.currentTimeMillis() / 1000) =
        put(c, Entry(m.url.takeIf { it.startsWith("http") }.orEmpty(), m.title, name, uri.toString(), kind, Sites.name(m.referer?.takeIf { kind == Kind.IMAGE } ?: m.url), size, time))

    private fun put(c: Context, e: Entry) {
        db(c).insert("log", null, ContentValues().apply {
            put("url", e.url); put("title", e.title); put("name", e.name); put("uri", e.uri); put("kind", e.kind.name); put("site", e.site); put("size", e.size); put("time", e.time)
        })
    }

    private fun entries(c: Context, where: String, vararg args: String): List<Entry> =
        db(c).query("log", null, where, args, null, null, "time DESC").use { q -> buildList { while (q.moveToNext()) add(read(q)) } }
    private fun read(q: Cursor): Entry {
        fun s(n: String) = q.getString(q.getColumnIndexOrThrow(n))
        return Entry(s("url").orEmpty(), s("title").orEmpty(), s("name").orEmpty(), s("uri"), Kind.valueOf(s("kind")), s("site").orEmpty(), q.getLong(q.getColumnIndexOrThrow("size")), q.getLong(q.getColumnIndexOrThrow("time")))
    }

    fun byUri(c: Context): Map<String, Entry> = runCatching { entries(c, "uri IS NOT NULL").associateBy { it.uri!! } }.getOrDefault(emptyMap())

    /** Downloads that came from a backup; their files are not on this phone. */
    fun restored(c: Context, kind: Kind): List<Saved> = runCatching {
        entries(c, "uri IS NULL AND gone = 0 AND kind = ?", kind.name).map { Saved(Uri.EMPTY, it.name, "", it.size, it.time, it.site, it.url, false) }
    }.getOrDefault(emptyList())

    /** The file was deleted or locked away; the report still counts it. */
    fun gone(c: Context, uri: Uri) { runCatching { db(c).execSQL("UPDATE log SET uri = NULL, gone = 1 WHERE uri = ?", arrayOf(uri.toString())) } }
    fun remove(c: Context, s: Saved) { runCatching { db(c).execSQL("UPDATE log SET gone = 1 WHERE uri IS NULL AND name = ? AND time = ?", arrayOf(s.name, s.seconds)) } }

    fun traffic(c: Context, bytes: Long, month: Int = month()) {
        runCatching { db(c).execSQL("INSERT INTO traffic(month, bytes) VALUES(?1, ?2) ON CONFLICT(month) DO UPDATE SET bytes = bytes + ?2", arrayOf<Any>(month, bytes)) }
            .onFailure { // Android 10 phones may have a database without this shortcut.
                runCatching { db(c).execSQL("INSERT OR IGNORE INTO traffic(month, bytes) VALUES(?, 0)", arrayOf<Any>(month)); db(c).execSQL("UPDATE traffic SET bytes = bytes + ? WHERE month = ?", arrayOf<Any>(bytes, month)) }
            }
    }

    fun report(c: Context, month: Int): Month {
        val (from, to) = range(month)
        val list = entries(c, "time >= $from AND time < $to")
        val bytes = db(c).rawQuery("SELECT bytes FROM traffic WHERE month = $month", null).use { if (it.moveToFirst()) it.getLong(0) else 0 }
        return Month(Kind.entries.associateWith { k -> list.count { it.kind == k } }, list.groupingBy { it.site }.eachCount().toList().sortedByDescending { it.second }, bytes)
    }

    // ---------- Backup ----------

    fun export(c: Context): JSONObject = JSONObject()
        .put("downloads", JSONArray(entries(c, "1 = 1").map { JSONObject().put("url", it.url).put("title", it.title).put("name", it.name).put("kind", it.kind.name).put("site", it.site).put("size", it.size).put("time", it.time) }))
        .put("traffic", JSONObject().also { o -> db(c).rawQuery("SELECT month, bytes FROM traffic", null).use { q -> while (q.moveToNext()) o.put(q.getInt(0).toString(), q.getLong(1)) } })

    fun import(c: Context, o: JSONObject) {
        val have = entries(c, "1 = 1").map { it.name to it.time }.toSet()
        val list = o.optJSONArray("downloads") ?: JSONArray()
        val d = db(c)
        d.beginTransaction()
        try {
            for (i in 0 until list.length()) {
                val e = list.getJSONObject(i)
                val kind = Kind.entries.firstOrNull { it.name == e.optString("kind") } ?: continue
                val link = e.optString("url").takeIf { it.startsWith("http") }.orEmpty()
                if (e.getString("name") to e.getLong("time") !in have) put(c, Entry(link, e.optString("title"), e.getString("name"), null, kind, e.optString("site"), e.optLong("size"), e.getLong("time")))
            }
            // Restoring twice must not count the same month twice.
            o.optJSONObject("traffic")?.let { t -> for (m in t.keys()) d.execSQL("INSERT OR REPLACE INTO traffic(month, bytes) SELECT ?, MAX(?, IFNULL((SELECT bytes FROM traffic WHERE month = ?), 0))", arrayOf<Any>(m.toInt(), t.getLong(m), m.toInt())) }
            d.setTransactionSuccessful()
        } finally { d.endTransaction() }
    }
}

/** Settings, searches and download history in one file. No videos, no locked files, no password. */
object Backup {
    private val words = mapOf("lang" to { v: String -> Lang.all.any { it.code == v } }, "theme" to { v: String -> v in listOf("dark", "light", "system") },
        "network" to { v: String -> Net.choices.any { it.first == v } }, "engine" to { v: String -> SearchEngine.entries.any { it.name == v } })

    fun write(c: Context): String {
        val p = Prefs.of(c)
        val settings = JSONObject().put("parallel", Prefs.parallel(c)).put("battery", Prefs.battery(c)).put("clipboard", Prefs.suggestsCopied(c))
        for (k in words.keys) p.getString(k, null)?.let { settings.put(k, it) }
        return JSONObject().put("app", "TapGrab").put("format", 1).put("settings", settings)
            .put("searches", JSONArray(p.getString("searches", "[]"))).put("log", Log.export(c)).toString()
    }

    /** Checks everything first, so a wrong or damaged file changes nothing. */
    fun read(c: Context, text: String) {
        val o = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.optString("app") == "TapGrab" && it.optInt("format") == 1 } ?: throw GrabError(R.string.err_backup)
        try {
            Log.import(c, o.getJSONObject("log"))
            val s = o.getJSONObject("settings")
            val e = Prefs.of(c).edit()
            for ((k, valid) in words) s.optString(k).takeIf { it.isNotEmpty() && valid(it) }?.let { e.putString(k, it) }
            if (s.optInt("parallel") in 1..5) e.putInt("parallel", s.getInt("parallel"))
            if (s.optInt("battery", -1) in Guard.limits) e.putInt("battery", s.getInt("battery"))
            if (s.has("clipboard")) e.putBoolean("clipboard", s.getBoolean("clipboard"))
            e.apply()
            val old = o.optJSONArray("searches") ?: JSONArray()
            SearchHistory.merge(c, (0 until old.length()).mapNotNull { i -> old.optJSONObject(i)?.let { j -> Mode.entries.firstOrNull { it.name == j.optString("m") }?.let { SearchHistory.Entry(j.optString("q"), it) } } })
        } catch (e: org.json.JSONException) { throw GrabError(R.string.err_backup) }
    }
}
