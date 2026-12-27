package com.tapgrab.app

import java.net.URLEncoder

enum class Mode(val title: Int) { IMAGES(R.string.image), VIDEOS(R.string.video), WEB(R.string.web) }

/** One filter line, for example Size, with its options. Colors show as dots. */
class Filter(val id: String, val title: Int, val options: List<Pair<String, Any>>)

object Filters {
    val dots = linkedMapOf("red" to 0xFFE53935, "orange" to 0xFFFB8C00, "yellow" to 0xFFFDD835, "green" to 0xFF43A047, "teal" to 0xFF00897B,
        "blue" to 0xFF1E88E5, "purple" to 0xFF8E24AA, "pink" to 0xFFF48FB1, "brown" to 0xFF795548, "white" to 0xFFFFFFFF, "gray" to 0xFF9E9E9E, "black" to 0xFF000000)

    val all = listOf(
        Filter("size", R.string.size, listOf("large" to R.string.large, "medium" to R.string.medium, "small" to R.string.small)),
        Filter("shape", R.string.shape, listOf("square" to R.string.square, "wide" to R.string.wide, "tall" to R.string.tall)),
        Filter("color", R.string.color, listOf<Pair<String, Any>>("full" to R.string.full_color, "bw" to R.string.gray, "clear" to R.string.trans) + dots.toList()),
        Filter("type", R.string.type, listOf("photo" to R.string.photo, "clipart" to R.string.clipart, "line" to R.string.line, "gif" to R.string.gif)),
        Filter("time", R.string.time, listOf("day" to R.string.day, "week" to R.string.week, "month" to R.string.month, "year" to R.string.year)),
        Filter("format", R.string.format, listOf("jpg", "png", "webp", "gif", "svg", "bmp").map { it to it.uppercase() }),
        Filter("rights", R.string.rights, listOf("cc" to R.string.cc, "commercial" to R.string.commercial)),
    )
}

/** The most used search engines. [filters] maps "filter.option" to what that engine expects in its address. */
enum class SearchEngine(
    val title: String, private val web: String, private val image: String, private val video: String,
    private val glue: String = "", private val filters: Map<String, String> = emptyMap(),
) {
    GOOGLE("Google", "https://www.google.com/search?q=%s", "https://www.google.com/search?tbm=isch&q=%s", "https://www.google.com/search?tbm=vid&q=%s", "&tbs=|,",
        map("size.large=isz:l size.medium=isz:m size.small=isz:i shape.square=iar:s shape.wide=iar:w shape.tall=iar:t color.full=ic:color color.bw=ic:gray color.clear=ic:trans " +
            "type.photo=itp:photo type.clipart=itp:clipart type.line=itp:lineart type.gif=itp:animated time.day=qdr:d time.week=qdr:w time.month=qdr:m time.year=qdr:y " +
            "format.jpg=ift:jpg format.png=ift:png format.webp=ift:webp format.gif=ift:gif format.svg=ift:svg format.bmp=ift:bmp rights.cc=il:cl rights.commercial=il:ol") +
            Filters.dots.keys.associate { "color.$it" to "ic:specific,isc:$it" }),
    BING("Microsoft Bing", "https://www.bing.com/search?q=%s", "https://www.bing.com/images/search?q=%s", "https://www.bing.com/videos/search?q=%s", "&qft=|",
        map("size.large=+filterui:imagesize-large size.medium=+filterui:imagesize-medium size.small=+filterui:imagesize-small shape.square=+filterui:aspect-square shape.wide=+filterui:aspect-wide shape.tall=+filterui:aspect-tall " +
            "color.full=+filterui:color2-color color.bw=+filterui:color2-bw color.clear=+filterui:photo-transparent type.photo=+filterui:photo-photo type.clipart=+filterui:photo-clipart type.line=+filterui:photo-linedrawing type.gif=+filterui:photo-animatedgif " +
            "time.day=+filterui:age-lt1440 time.week=+filterui:age-lt10080 time.month=+filterui:age-lt43200 time.year=+filterui:age-lt525600 rights.cc=+filterui:licenseType-Any rights.commercial=+filterui:license-L2_L3_L4") +
            Filters.dots.keys.associate { "color.$it" to "+filterui:color2-FGcls_${it.uppercase()}" }),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s", "https://duckduckgo.com/?iax=images&ia=images&q=%s", "https://duckduckgo.com/?iax=videos&ia=videos&q=%s", "&iaf=|,",
        map("size.large=size:Large size.medium=size:Medium size.small=size:Small shape.square=layout:Square shape.wide=layout:Wide shape.tall=layout:Tall color.full=color:color color.bw=color:Monochrome color.clear=type:transparent " +
            "type.photo=type:photo type.clipart=type:clipart type.line=type:line type.gif=type:gif time.day=time:Day time.week=time:Week time.month=time:Month time.year=time:Year rights.cc=license:Any rights.commercial=license:ShareCommercially") +
            Filters.dots.keys.associate { "color.$it" to "color:${it.replaceFirstChar(Char::uppercase)}" }),
    YAHOO("Yahoo", "https://search.yahoo.com/search?p=%s", "https://images.search.yahoo.com/search/images?p=%s", "https://video.search.yahoo.com/search/video?p=%s", "&|&",
        map("size.large=imgsz=large size.medium=imgsz=medium size.small=imgsz=small color.full=imgc=color color.bw=imgc=bw type.photo=imgty=photo type.clipart=imgty=clipart type.line=imgty=linedrawing type.gif=imgty=gif") +
            Filters.dots.keys.associate { "color.$it" to "imgc=$it" }),
    YANDEX("Yandex", "https://yandex.com/search/?text=%s", "https://yandex.com/images/search?text=%s", "https://yandex.com/video/search?text=%s", "&|&",
        map("size.large=isize=large size.medium=isize=medium size.small=isize=small shape.square=iorient=square shape.wide=iorient=horizontal shape.tall=iorient=vertical color.full=icolor=color color.bw=icolor=gray " +
            "color.red=icolor=red color.orange=icolor=orange color.yellow=icolor=yellow color.green=icolor=green color.blue=icolor=blue color.white=icolor=white color.black=icolor=black " +
            "type.photo=type=photo type.clipart=type=clipart type.line=type=lineart format.jpg=itype=jpg format.png=itype=png format.gif=itype=gifan")),
    BRAVE("Brave", "https://search.brave.com/search?q=%s", "https://search.brave.com/images?q=%s", "https://search.brave.com/videos?q=%s"),
    ECOSIA("Ecosia", "https://www.ecosia.org/search?q=%s", "https://www.ecosia.org/images?q=%s", "https://www.ecosia.org/videos?q=%s"),
    BAIDU("Baidu 百度", "https://www.baidu.com/s?wd=%s", "https://image.baidu.com/search/index?tn=baiduimage&word=%s", "https://www.baidu.com/sf/vsearch?pd=video&wd=%s");

    fun supports(filter: String, option: String) = "$filter.$option" in filters

    /** Only the filters this engine understands. */
    fun available() = Filters.all.map { f -> Filter(f.id, f.title, f.options.filter { supports(f.id, it.first) }) }.filter { it.options.isNotEmpty() }

    fun address(text: String, mode: Mode, chosen: Map<String, String>): String {
        val base = when (mode) { Mode.IMAGES -> image; Mode.VIDEOS -> video; Mode.WEB -> web }.replace("%s", URLEncoder.encode(text, "UTF-8"))
        val parts = if (mode == Mode.IMAGES) chosen.mapNotNull { (f, o) -> filters["$f.$o"] } else emptyList()
        if (parts.isEmpty()) return base
        // Google and the others take one combined parameter; Yahoo and Yandex take one per filter.
        val (start, between) = glue.split('|')
        return base + start + if (between == "&") parts.joinToString("&") else URLEncoder.encode(parts.joinToString(between), "UTF-8")
    }

    companion object {
        /** True on a results page, where the useful thing is a picture and not the page itself. */
        fun isResults(url: String) = Regex("""^https?://([\w-]+\.)*(google\.[a-z.]+|bing\.com|duckduckgo\.com|search\.yahoo\.com|yandex\.[a-z.]+|search\.brave\.com|ecosia\.org|baidu\.com)/""").containsMatchIn(url)
    }
}

private fun map(s: String) = s.split(' ').associate { it.substringBefore('=') to it.substringAfter('=') }
