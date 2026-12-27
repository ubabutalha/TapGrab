package com.tapgrab.app

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Kind(val folder: String) { VIDEO("Video"), MUSIC("Music"), IMAGE("Image") }

/** One quality row. [width]/[height] are the biggest frame allowed; 0 means the size is unknown. */
data class Quality(val label: String, val detail: String, val width: Int, val height: Int, val available: Boolean)

data class Media(
    val url: String, val title: String, val qualities: List<Quality>,
    val hasVideo: Boolean, val hasAudio: Boolean, val images: List<List<String>>,
)

/** Turns the engine's description of a link into the choices shown in the pop-up. */
object Plan {
    /** Same-size formats: prefer smooth, then the codec every gallery can play. Never re-encodes. */
    const val SORT = "res,fps,vcodec:h264,acodec:aac"

    private data class Frame(val w: Int, val h: Int) {
        // 1920x800 films and 1080x1920 reels both count as "1080p".
        val tier: Int get() = max(min(w, h), (max(w, h) * 9.0 / 16).roundToInt())
    }

    fun read(url: String, root: JSONObject): Media {
        val entries = root.optJSONArray("entries")?.objects()?.takeIf { it.isNotEmpty() } ?: listOf(root)
        val formats = entries.flatMap { it.optJSONArray("formats")?.objects().orEmpty() }
        val videos = formats.filter { it.codec("vcodec") != "none" && it.optString("ext") != "mhtml" }
        val hasAudio = formats.any { it.codec("acodec") != "none" && it.optString("ext") != "mhtml" }
        val frames = videos.map { Frame(it.optInt("width"), it.optInt("height")) }.filter { it.w > 0 && it.h > 0 }.distinct()
        val images = entries.map { e ->
            val list = e.optJSONArray("thumbnails")?.objects().orEmpty().map { it.optString("url") }.reversed()
            (list + e.optString("thumbnail")).filter { it.startsWith("http") }.distinct()
        }.filter { it.isNotEmpty() }
        val title = root.text("title") ?: entries.firstNotNullOfOrNull { it.text("title") } ?: "TapGrab"
        return Media(url, title, if (videos.isEmpty()) emptyList() else qualities(frames), videos.isNotEmpty(), hasAudio, images)
    }

    private fun qualities(frames: List<Frame>): List<Quality> {
        if (frames.isEmpty()) return listOf(Quality("", "", 0, 0, true))
        val rows = mutableListOf<Quality>()
        val top = frames.maxBy { it.tier }
        if (top.tier > 1100) {
            val name = if (top.tier >= 2000) "${(top.tier / 540.0).roundToInt()}K" else "${top.tier}p"
            rows += Quality(name, "${top.w} × ${top.h}", top.w, top.h, true)
        }
        for ((name, range) in listOf("1080p" to 741..1100, "720p" to 371..740, "360p" to 1..370)) {
            val inRange = frames.filter { it.tier in range }
            if (inRange.isEmpty()) { rows += Quality(name, "", 0, 0, false); continue }
            val best = inRange.maxBy { it.tier }
            rows += Quality(name, "${best.w} × ${best.h}", inRange.maxOf { it.w }, inRange.maxOf { it.h }, true)
        }
        return rows
    }

    fun videoFormat(w: Int, h: Int): String {
        if (w == 0 || h == 0) return "bv*+ba/b"
        val cap = "[width<=$w][height<=$h]"
        return "bv*$cap+ba/b$cap/bv*+ba/b"
    }

    private val link = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    fun findLink(text: CharSequence?): String? = text?.let { link.find(it)?.value?.trimEnd('.', ',', ')', ';', '।') }

    /** Pictures a web page announces for itself, for photo posts the video engine can't read. */
    fun pageImages(html: String): List<String> =
        Regex("""<meta\s[^>]*>""", RegexOption.IGNORE_CASE).findAll(html).map { it.value }
            .filter { Regex("""(property|name)=["'](og:image|og:image:secure_url|twitter:image)["']""").containsMatchIn(it) }
            .mapNotNull { Regex("""content=["']([^"']+)["']""").find(it)?.groupValues?.get(1)?.replace("&amp;", "&") }
            .filter { it.startsWith("http") }.distinct().toList()

    private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.text(k: String) = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
    private fun JSONObject.codec(k: String) = if (isNull(k)) "unknown" else optString(k)
}
