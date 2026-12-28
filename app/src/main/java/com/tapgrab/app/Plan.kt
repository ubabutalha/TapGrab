package com.tapgrab.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Kind(val folder: String) { VIDEO("Video"), MUSIC("Music"), IMAGE("Image") }

/** One video quality. [width]/[height] are the biggest frame allowed; 0 means the size is unknown. */
data class Quality(val label: String, val width: Int, val height: Int, val fast: Boolean, val bytes: Long)

/** A picture address; 0 means the size is unknown. */
data class Pic(val url: String, val w: Int = 0, val h: Int = 0)

/** A subtitle language the video offers; [auto] ones were made by the site. */
data class Sub(val code: String, val name: String, val auto: Boolean)

/**
 * What one link holds. [images] has one list per picture, each from the biggest copy to the smallest.
 * [info] names the saved description that lets a download start without reading the page again.
 */
data class Media(
    val url: String, val title: String, val qualities: List<Quality> = emptyList(), val hasAudio: Boolean = false,
    val audioDetail: String = "", val images: List<List<Pic>> = emptyList(), val referer: String? = null,
    val seconds: Int = 0, val subs: List<Sub> = emptyList(), val info: String? = null,
) {
    val isVideo get() = qualities.isNotEmpty()
}

/** A playlist: its videos are only named here and read one by one when they download. */
data class Listing(val title: String, val items: List<Item>) { data class Item(val url: String, val title: String, val seconds: Int) }

/**
 * What the person picked. [format] is the file type to make, or "" to keep the original.
 * [cap] limits the quality when the exact sizes are not known yet, as in playlists. [end] 0 means no cut.
 */
data class Choice(
    val kind: Kind, val width: Int = 0, val height: Int = 0, val format: String = "", val kbps: Int = 0, val smallest: Boolean = false,
    val from: Int = 0, val cap: Int = 0, val start: Int = 0, val end: Int = 0, val sub: String = "",
) {
    val isCut get() = end > start
}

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
        return Media(url, title, if (videos.isEmpty()) emptyList() else qualities(frames), sounds.isNotEmpty(), detail, images,
            seconds = seconds.toInt(), subs = if (entries.size == 1) subtitles(entries[0]) else emptyList())
    }

    /** A playlist of separate pages, or null when the link is one post. */
    fun listing(root: JSONObject): Listing? {
        val items = root.optJSONArray("entries")?.objects().orEmpty().filter { it.optString("_type").startsWith("url") }
            .mapNotNull { e -> (e.text("webpage_url") ?: e.text("url"))?.takeIf { it.startsWith("http") }?.let { Listing.Item(it, e.text("title") ?: it, e.optDouble("duration", 0.0).let { d -> if (d.isNaN()) 0 else d.toInt() }) } }
        return if (items.isEmpty()) null else Listing(root.text("title") ?: "TapGrab", items)
    }

    private fun subtitles(e: JSONObject): List<Sub> {
        fun name(code: String) = Locale.forLanguageTag(code.removeSuffix("-orig")).let { l -> l.getDisplayName(l).ifEmpty { code } }
        val made = e.optJSONObject("subtitles")?.keys()?.asSequence().orEmpty().filter { it != "live_chat" }.map { Sub(it, name(it), false) }.toList()
        val auto = e.optJSONObject("automatic_captions")?.keys()?.asSequence().orEmpty().filter { c -> made.none { it.code == c } }.map { Sub(it, name(it), true) }.toList()
        // The language that is really spoken comes first; the rest are machine translations of it.
        return made.sortedBy { it.name } + auto.sortedWith(compareBy({ !it.code.endsWith("-orig") }, { it.name }))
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

    fun options(ch: Choice, sub: Sub? = null): List<Pair<String, String?>> = buildList {
        if (ch.kind == Kind.MUSIC) {
            // "best" only takes the sound out of the video; it does not compress it again.
            add("-f" to if (ch.smallest) "wa/w" else if (ch.format.isEmpty() || ch.format == "m4a") "ba[ext=m4a]/ba/b" else "ba/b")
            add("-x" to null)
            add("--audio-format" to ch.format.ifEmpty { "best" })
            if (ch.kbps > 0) add("--audio-quality" to "${ch.kbps}K")
        } else {
            add("-f" to videoFormat(ch.width, ch.height))
            add("-S" to if (ch.cap > 0) SORT.replaceFirst("res", "res:${ch.cap}") else SORT)
            add("--merge-output-format" to "mp4")
            if (ch.sub.isNotEmpty() && !ch.isCut) {
                add("--write-subs" to null); add("--write-auto-subs" to null); add("--sub-langs" to ch.sub)
                add("--convert-subs" to "srt"); add("--embed-subs" to null)
            }
        }
        if (ch.isCut) add("--download-sections" to "*${ch.start}-${ch.end}")
    }

    /** "1:30", "90" or "1:02:03", in any script's digits, to seconds. */
    fun seconds(text: String): Int? {
        val parts = text.trim().split(':', '.', '：').map { p -> p.map { Character.digit(it, 10) } }
        if (parts.size > 3 || parts.any { p -> p.isEmpty() || p.size > 5 || p.any { it < 0 } }) return null
        return parts.fold(0) { total, p -> total * 60 + p.fold(0) { n, d -> n * 10 + d } }
    }
    fun clock(s: Int) = if (s >= 3600) "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(Locale.ROOT, s / 60, s % 60)

    fun isYouTube(url: String) = Regex("""^https?://([\w-]+\.)*(youtube\.com|youtu\.be|youtube-nocookie\.com)/""", RegexOption.IGNORE_CASE).containsMatchIn(url)

    /** True when a web page says it is about a video, so its picture is only a cover. */
    fun isVideoPage(html: String) = Regex("""<meta\s[^>]*(og:video|twitter:player|content=["']video)""", RegexOption.IGNORE_CASE).containsMatchIn(html)

    /**
     * Working name of a file. What stands before "~~" is the title the person will see; the rest
     * keeps files apart while they download.
     */
    const val TEMPLATE = "%(title).170B~~%(playlist_index|0)s-%(id).30B.%(ext)s"

    /** False for the separate picture and sound of a video that is not put together yet. */
    fun isFinished(name: String) = name.substringAfterLast('.') !in listOf("part", "ytdl", "temp") && !Regex("""\.(f[\w-]+|temp)\.\w+$|\.part""").containsMatchIn(name.substringAfterLast("~~"))

    /** "Tea Garden Walk - TapGrab.mp4" */
    fun finalName(name: String): String {
        if ("~~" !in name) return name
        val title = name.substringBeforeLast("~~").trim().trimEnd('.').ifEmpty { "File" }
        return "$title - TapGrab.${name.substringAfterLast('.')}"
    }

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
