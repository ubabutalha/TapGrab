package com.tapgrab.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xhdpi", application = android.app.Application::class)
class AppTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun video(vararg s: Pair<Int, Int>) = JSONObject("""{"title":"River crossing at dawn, Sylhet","duration":212,"thumbnails":[
        {"url":"https://x/s.jpg","width":320,"height":180},{"url":"https://x/m.jpg","width":640,"height":360},{"url":"https://x/l.jpg","width":1280,"height":720}],"formats":[
        {"vcodec":"none","acodec":"mp4a.40.2","ext":"m4a","abr":129.5,"filesize":3400000},
        ${s.joinToString(",") { """{"width":${it.first},"height":${it.second},"fps":30,"vcodec":"h264","acodec":"none","ext":"mp4","tbr":${it.first * it.second / 600}}""" }}]}""")
    private fun names(vararg s: Pair<Int, Int>) = Plan.read("u", video(*s)).qualities.map { it.label }

    @Test fun everyQualityHighestFirst() {
        assertEquals(listOf("8K", "4K", "1440p", "1080p", "720p", "480p", "360p", "240p", "144p"),
            names(256 to 144, 426 to 240, 640 to 360, 854 to 480, 1280 to 720, 1920 to 1080, 2560 to 1440, 3840 to 2160, 7680 to 4320))
        assertEquals(listOf("1080p"), names(1080 to 1920))
        assertEquals(listOf("1080p"), names(1920 to 800))
        assertEquals(listOf("540p", "360p"), names(540 to 960, 360 to 640))
        assertEquals("", Plan.read("u", JSONObject("""{"title":"t","formats":[{"ext":"mp4"}]}""")).qualities.single().label)
        assertTrue(Plan.read("u", JSONObject("""{"title":"t","formats":[],"thumbnail":"https://a/b.jpg"}""")).qualities.isEmpty())
        val m = Plan.read("u", video(1920 to 1080))
        assertEquals("M4A · 129 kbps", m.audioDetail)
        assertEquals("https://x/l.jpg", m.images.single().first().url)
    }

    @Test fun links() {
        assertEquals("https://vt.tiktok.com/ZS1/", Plan.findLink("Look! https://vt.tiktok.com/ZS1/ wow"))
        assertNull(Plan.findLink("hello")); assertNull(Plan.findLink(null))
        assertEquals(listOf("https://a/b.jpg?x=1&y=2"), Plan.pageImages("""<meta property="og:image" content="https://a/b.jpg?x=1&amp;y=2"/>"""))
        assertEquals("https://i.pinimg.com/originals/a/b.jpg", Plan.bigger("https://i.pinimg.com/736x/a/b.jpg").first())
        assertEquals("https://pbs.twimg.com/media/AbC-1?format=png&name=orig", Plan.bigger("https://pbs.twimg.com/media/AbC-1.png:large").first())
        assertEquals("https://pbs.twimg.com/media/AbC?format=jpg&name=orig", Plan.bigger("https://pbs.twimg.com/media/AbC?format=jpg&name=small").first())
        assertEquals("https://a.com/x.jpg", Plan.original("https://www.google.com/imgres?imgurl=https%3A%2F%2Fa.com%2Fx.jpg&h=1"))
        assertNull(Plan.original("https://a.com/"))
        assertTrue(SearchEngine.isResults("https://www.google.com.bd/search?q=a")); assertFalse(SearchEngine.isResults("https://unsplash.com/photos/1"))
    }

    @Test fun searchAddresses() {
        val f = mapOf("size" to "large", "color" to "red", "rights" to "cc")
        assertEquals("https://www.google.com/search?tbm=isch&q=red+rose&tbs=isz%3Al%2Cic%3Aspecific%2Cisc%3Ared%2Cil%3Acl", SearchEngine.GOOGLE.address("red rose", Mode.IMAGES, f))
        assertEquals("https://www.bing.com/images/search?q=a&qft=%2Bfilterui%3Aimagesize-large%2Bfilterui%3Acolor2-FGcls_RED%2Bfilterui%3AlicenseType-Any", SearchEngine.BING.address("a", Mode.IMAGES, f))
        assertEquals("https://images.search.yahoo.com/search/images?p=a&imgsz=large&imgc=red", SearchEngine.YAHOO.address("a", Mode.IMAGES, f))
        assertEquals("https://www.google.com/search?q=a", SearchEngine.GOOGLE.address("a", Mode.WEB, f))
        assertEquals(7, SearchEngine.GOOGLE.available().size); assertTrue(SearchEngine.BRAVE.available().isEmpty())
        for (e in SearchEngine.entries) for (m in Mode.entries) assertTrue(e.address("x y", m, emptyMap()).contains("x+y"))
    }

    @Test fun updates() {
        assertTrue(Update.newer("1.2", "1.1")); assertTrue(Update.newer("1.10", "1.9")); assertFalse(Update.newer("1.1", "1.1")); assertFalse(Update.newer("1.0", "1.1"))
        val j = JSONObject("""{"tag_name":"v1.2","assets":[{"name":"TapGrab-old-phones.apk","browser_download_url":"https://github.com/ubabutalha/TapGrab/releases/download/v1.2/TapGrab-old-phones.apk"},
            {"name":"TapGrab.apk","browser_download_url":"https://github.com/ubabutalha/TapGrab/releases/download/v1.2/TapGrab.apk"}]}""")
        assertTrue(Update.parse(j, true)!!.apk.endsWith("/TapGrab.apk")); assertTrue(Update.parse(j, false)!!.apk.endsWith("old-phones.apk")); assertEquals("1.2", Update.parse(j, true)!!.version)
    }

    @Test fun networkChoice() {
        fun caps(t: Int) = ShadowNetworkCapabilities.newInstance().also { shadowOf(it).addTransportType(t) }
        val wifi = caps(NetworkCapabilities.TRANSPORT_WIFI); val mobile = caps(NetworkCapabilities.TRANSPORT_CELLULAR)
        assertNull(Net.problem(app, wifi)); assertNull(Net.problem(app, mobile)); assertEquals(R.string.err_network, Net.problem(app, null))
        Prefs.put(app, "network", "wifi"); assertNull(Net.problem(app, wifi)); assertEquals(R.string.err_wifi, Net.problem(app, mobile))
        Prefs.put(app, "network", "mobile"); assertNull(Net.problem(app, mobile)); assertEquals(R.string.err_mobile, Net.problem(app, wifi))
    }

    @Test fun languages() {
        assertEquals("en", Lang.current(app)); assertEquals("bn", Lang.find("bang").ifEmpty { Lang.find("bengali") }.single().code); assertEquals("bn", Lang.find("বাং").single().code)
        for (l in Lang.all) {
            Lang.set(app, l.code); val c = Lang.wrap(app)
            if (l.code != "en") assertNotEquals(l.code, "Copy a link, then tap the circle", c.getString(R.string.hint))
            assertTrue(l.code, c.getString(R.string.saved_to, "XX").contains("XX"))
            assertEquals(c.resources.getStringArray(R.array.faq_questions).size, c.resources.getStringArray(R.array.faq_answers).size)
        }
        Lang.set(app, "en")
    }

    @Test fun notificationShowsPercent() {
        val s = Robolectric.buildService(DownloadService::class.java).create().get()
        assertEquals("42% · Downloading", s.working("Title", 42).extras.getCharSequence("android.text").toString())
    }

    // ---------- Pictures of every screen ----------

    private fun shot(v: View, n: String) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60))
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("/tmp/shots").mkdirs(); File("/tmp/shots/$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private inline fun <reified A : Activity> open(page: String? = null) =
        Robolectric.buildActivity(A::class.java, android.content.Intent().putExtra("page", page)).setup().get()!!
    private fun splashes(a: Activity) = ((a.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0) as ViewGroup).childCount - 1
    private fun sheetView() = ShadowDialog.getLatestDialog().window!!.decorView
    private fun tap(v: View, text: String): Boolean {
        if (v is TextView && v.text.toString() == text) return v.performClick()
        return v is ViewGroup && (0 until v.childCount).any { tap(v.getChildAt(it), text) }
    }

    @Test fun splashOnlyOnce() {
        assertEquals(1, splashes(Robolectric.buildActivity(MainActivity::class.java).create().get()))
        assertEquals(0, splashes(Robolectric.buildActivity(MainActivity::class.java).create().get()))
    }

    @Test fun screens() {
        Prefs.of(app).edit().putBoolean("welcomed", true).putLong("checked", Long.MAX_VALUE / 2).apply()
        val a = open<MainActivity>(); val d = a.window.decorView
        shot(d, "home")
        Engine.state.value = State.Downloading(42); shot(d, "progress")
        Engine.state.value = State.Failed(R.string.err_generic, "https://x.y"); shot(d, "error")
        Engine.state.value = State.Idle
        val m = Plan.read("u", video(3840 to 2160, 2560 to 1440, 1920 to 1080, 1280 to 720, 854 to 480, 640 to 360, 426 to 240, 256 to 144))
        a.choose(m); shot(sheetView(), "video")
        assertTrue(tap(sheetView(), "Music")); shot(sheetView(), "music")
        assertTrue(tap(sheetView(), "Image")); shot(sheetView(), "image")
        shot(open<SettingsActivity>().window.decorView, "settings")
        shot(open<LanguageActivity>().window.decorView, "languages")
        shot(open<InfoActivity>("guide").window.decorView, "guide")
        shot(open<InfoActivity>("faq").window.decorView, "faq")
        shot(open<InfoActivity>("about").window.decorView, "about")
        val s = open<SearchActivity>(); shot(s.window.decorView, "search")
        s.pickFilters(); assertTrue(tap(sheetView(), "Large")); assertTrue(tap(sheetView(), "Creative Commons")); shot(sheetView(), "filters")
        assertTrue(tap(sheetView(), "Reset")); shot(sheetView(), "filters_reset")
        val l = open<LibraryActivity>()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        l.show(listOf(Saved(Uri.parse("content://x/1"), "River crossing at dawn, Sylhet.mp4", "video/mp4", 48_200_000, 1_798_400_000), Saved(Uri.parse("content://x/2"), "Tea garden walk.mp4", "video/mp4", 12_900_000, 1_798_310_000)))
        shot(l.window.decorView, "library")
        for (c in listOf("bn", "ar", "ta", "de")) {
            Lang.set(app, c)
            shot(open<MainActivity>().window.decorView, "home_$c"); shot(open<SettingsActivity>().window.decorView, "settings_$c")
        }
        shot(open<InfoActivity>("faq").window.decorView, "faq_de"); Lang.set(app, "bn")
        val sb = open<SearchActivity>(); sb.pickFilters(); shot(sheetView(), "filters_bn")
        Lang.set(app, "en")
    }
}
