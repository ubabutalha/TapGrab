package com.tapgrab.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Kind(val folder: String) { VIDEO("Video"), MUSIC("Music"), IMAGE("Image") }

/** One video quality. [width]/[height] are the biggest frame allowed; 0 means the size is unknown. */
data class Quality(val label: String, val width: Int, val height: Int, val fast: Boolean, val bytes: Long)

/** A picture address; 0 means the size is unknown. */
data class Pic(val url: String, val w: Int = 0, val h: Int = 0)

/** [images] holds one list per picture in the post, each from the biggest copy to the smallest. */
data class Media(
    val url: String, val title: String, val qualities: List<Quality>, val hasAudio: Boolean,
    val audioDetail: String, val images: List<List<Pic>>, val referer: String? = null, val described: Boolean = false,
)

/** What the person picked. [format] is the file type to make, or "" to keep the original. */
data class Choice(val kind: Kind, val width: Int = 0, val height: Int = 0, val format: String = "", val kbps: Int = 0, val smallest: Boolean = false, val from: Int = 0)

/** Turns the engine's description of a link into the choices shown in the pop-up. */
object Plan {
    /** Same-size formats: prefer smooth, then the codec every gallery can play. Never re-encodes. */
    const val SORT = "res,fps,vcodec:h264,acodec:aac"
    val MP3 = listOf(320, 256, 192, 128, 96, 64)
    private val STANDARD = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)

    private class Frame(val w: Int, val h: Int, val fps: Int, val bytes: Long) {
        // 1920x800 films and 1080x1920 reels both count as "1080p".
        val tier: Int get() = max(min(w, h), (max(w, h) * 9.0 / 16).roundToInt())
        val label: String get() {
            val near = STANDARD.minBy { abs(it - tier) }
            val n = if (abs(near - tier) <= near * .08) near else tier
            return when (n) { 2160 -> "4K"; 4320 -> "8K"; else -> "${n}p" }
        }
    }

    fun read(url: String, root: JSONObject): Media {
        val entries = root.optJSONArray("entries")?.objects()?.takeIf { it.isNotEmpty() } ?: listOf(root)
        val formats = entries.flatMap { it.optJSONArray("formats")?.objects().orEmpty() }.filter { it.optString("ext") != "mhtml" }
        val videos = formats.filter { it.codec("vcodec") != "none" }
        val sounds = formats.filter { it.codec("acodec") != "none" }
        val seconds = if (entries.size == 1) entries[0].optDouble("duration", 0.0).takeIf { it > 0 } ?: 0.0 else 0.0
        val best = sounds.filter { it.codec("vcodec") == "none" }.maxByOrNull { it.optDouble("abr", 0.0).takeIf { n -> !n.isNaN() } ?: 0.0 }
        val soundBytes = best?.size(seconds) ?: 0
        val frames = videos.map { f ->
            val b = f.size(seconds)
            Frame(f.optInt("width"), f.optInt("height"), f.optDouble("fps", 0.0).let { if (it.isNaN()) 0 else it.roundToInt() },
                if (b > 0 && f.codec("acodec") == "none") b + soundBytes else b)
        }.filter { it.w > 0 && it.h > 0 }
        val images = entries.map { e ->
            val list = e.optJSONArray("thumbnails")?.objects().orEmpty().map { Pic(it.optString("url"), it.optInt("width"), it.optInt("height")) }.reversed()
            (list + Pic(e.optString("thumbnail"))).filter { it.url.startsWith("http") }.distinctBy { it.url }
        }.filter { it.isNotEmpty() }
        val title = root.text("title") ?: entries.firstNotNullOfOrNull { it.text("title") } ?: "TapGrab"
        val detail = best?.let { listOfNotNull(it.text("ext")?.uppercase(), it.optInt("abr").takeIf { n -> n > 0 }?.let { n -> "$n kbps" }).joinToString(" · ") }.orEmpty()
        return Media(url, title, if (videos.isEmpty()) emptyList() else qualities(frames), sounds.isNotEmpty(), detail, images, described = true)
    }

    /** Every quality the site offers, highest first. */
    private fun qualities(frames: List<Frame>): List<Quality> {
        if (frames.isEmpty()) return listOf(Quality("", 0, 0, false, 0))
        return frames.groupBy { it.label }.map { (label, same) ->
            val top = same.maxWith(compareBy({ it.w.toLong() * it.h }, { it.fps }))
            top to Quality(label, same.maxOf { it.w }, same.maxOf { it.h }, top.fps >= 50, same.filter { it.w == top.w && it.h == top.h && it.fps == top.fps }.maxOf { it.bytes })
        }.sortedByDescending { it.first.tier }.map { it.second }
    }

    fun videoFormat(w: Int, h: Int): String {
        if (w == 0 || h == 0) return "bv*+ba/b"
        val cap = "[width<=$w][height<=$h]"
        return "bv*$cap+ba/b$cap/bv*+ba/b"
    }

    fun options(ch: Choice): List<Pair<String, String?>> = if (ch.kind == Kind.MUSIC) buildList {
        // "best" only takes the sound out of the video; it does not compress it again.
        add("-f" to if (ch.smallest) "wa/w" else if (ch.format.isEmpty() || ch.format == "m4a") "ba[ext=m4a]/ba/b" else "ba/b")
        add("-x" to null)
        add("--audio-format" to ch.format.ifEmpty { "best" })
        if (ch.kbps > 0) add("--audio-quality" to "${ch.kbps}K")
    } else listOf("-f" to videoFormat(ch.width, ch.height), "-S" to SORT, "--merge-output-format" to "mp4")

    private val link = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
    fun findLink(text: CharSequence?): String? = text?.let { link.find(it)?.value?.trimEnd('.', ',', ')', ';', '।') }

    /** Pictures a web page announces for itself, for photo posts the video engine can't read. */
    fun pageImages(html: String): List<String> {
        val meta = Regex("""<(meta|link)\s[^>]*>""", RegexOption.IGNORE_CASE).findAll(html).map { it.value }
            .filter { Regex("""(property|name|rel|itemprop)=["'](og:image|og:image:secure_url|og:image:url|twitter:image|twitter:image:src|image_src|image)["']""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            .mapNotNull { Regex("""(content|href)=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(2) }
        return meta.map { it.replace("&amp;", "&") }.map { if (it.startsWith("//")) "https:$it" else it }
            .filter { it.startsWith("http") }.flatMap { bigger(it) }.distinct().toList()
    }

    /** Some sites keep the full picture at a predictable address next to the preview. */
    fun bigger(url: String): List<String> =
        if ("i.pinimg.com/" in url) listOf(url.replace(Regex("""pinimg\.com/[^/]+/"""), "pinimg.com/originals/"), url)
        else if ("pbs.twimg.com/media/" in url) {
            val id = Regex("""media/([\w-]+)""").find(url)?.groupValues?.get(1)
            val ext = Regex("""(?:format=|media/[\w-]+\.)(\w+)""").find(url)?.groupValues?.get(1) ?: "jpg"
            listOf("https://pbs.twimg.com/media/$id?format=$ext&name=orig", url)
        }
        else listOf(url)

    /** Search result links carry the address of the full picture inside them. */
    fun original(link: String?): String? {
        val v = Regex("""[?&](imgurl|mediaurl|img_url)=([^&#]+)""", RegexOption.IGNORE_CASE).find(link ?: return null)?.groupValues?.get(2) ?: return null
        val u = runCatching { URLDecoder.decode(v, "UTF-8") }.getOrNull() ?: return null
        return if (u.startsWith("http")) u else "https://$u"
    }

    private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.text(k: String) = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
    private fun JSONObject.codec(k: String) = if (isNull(k)) "unknown" else optString(k)
    private fun JSONObject.size(seconds: Double): Long {
        for (k in listOf("filesize", "filesize_approx")) optLong(k).let { if (it > 0) return it }
        val rate = optDouble("tbr", 0.0)
        return if (rate > 0 && seconds > 0) (rate * 125 * seconds).toLong() else 0
    }
}
