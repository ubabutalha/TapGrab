package com.tapgrab.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xhdpi", application = android.app.Application::class)
class AppTest {
    private fun json(vararg s: Pair<Int, Int>) = JSONObject("""{"title":"River crossing at dawn, Sylhet","thumbnail":"https://x/y.jpg","formats":[
        ${s.joinToString(",") { """{"width":${it.first},"height":${it.second},"vcodec":"h264","acodec":"aac","ext":"mp4"}""" }}]}""")
    private fun rows(vararg s: Pair<Int, Int>) = Plan.read("u", json(*s)).qualities.associate { it.label to it.available }

    @Test fun qualityRows() {
        assertEquals(mapOf("4K" to true, "1080p" to true, "720p" to true, "360p" to true), rows(3840 to 2160, 1920 to 1080, 1280 to 720, 640 to 360))
        assertEquals(mapOf("1080p" to true, "720p" to false, "360p" to false), rows(1080 to 1920))
        assertEquals(mapOf("1080p" to true, "720p" to false, "360p" to false), rows(1920 to 800))
        assertEquals(mapOf("1080p" to false, "720p" to true, "360p" to true), rows(960 to 540, 640 to 360))
        assertEquals("", Plan.read("u", JSONObject("""{"title":"t","formats":[{"ext":"mp4"}]}""")).qualities.single().label)
        assertFalse(Plan.read("u", JSONObject("""{"title":"t","formats":[],"thumbnail":"https://a/b.jpg"}""")).hasVideo)
    }
    @Test fun links() {
        assertEquals("https://vt.tiktok.com/ZS1/", Plan.findLink("Look! https://vt.tiktok.com/ZS1/ wow"))
        assertNull(Plan.findLink("hello")); assertNull(Plan.findLink(null))
        assertEquals(listOf("https://a/b.jpg?x=1&y=2"), Plan.pageImages("""<meta property="og:image" content="https://a/b.jpg?x=1&amp;y=2"/>"""))
    }
    private fun shot(v: View, n: String) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60))
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("/tmp/shots").mkdirs(); File("/tmp/shots/$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun splashes(a: Activity) = (a.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as android.view.ViewGroup).childCount - 1
    @Test fun splashOnlyOnce() {
        val a = Robolectric.buildActivity(MainActivity::class.java).create().get()
        assertEquals(1, splashes(a))
        val root = (a.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as android.view.ViewGroup)
        val s = root.getChildAt(1) as android.view.ViewGroup
        for (i in 0 until s.childCount) { s.getChildAt(i).animate().cancel(); s.getChildAt(i).alpha = 1f; s.getChildAt(i).translationY = 0f }
        root.measure(View.MeasureSpec.makeMeasureSpec(786, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1704, View.MeasureSpec.EXACTLY)); root.layout(0, 0, 786, 1704)
        val b = Bitmap.createBitmap(786, 1704, Bitmap.Config.ARGB_8888); root.draw(Canvas(b))
        File("/tmp/shots").mkdirs(); File("/tmp/shots/1splash.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(0, splashes(Robolectric.buildActivity(MainActivity::class.java).create().get()))
    }
    @Test fun screens() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); val d = a.window.decorView
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3000)); shot(d, "2home")
        Engine.state.value = State.Downloading(42); shot(d, "3progress")
        Engine.state.value = State.Failed(R.string.err_private); shot(d, "6error")
        Engine.state.value = State.Idle
        a.choose(Plan.read("u", json(3840 to 2160, 1920 to 1080, 640 to 360))); shot(ShadowDialog.getLatestDialog().window!!.decorView, "4sheet")
        Lang.set(a, "ar")
        val b = Robolectric.buildActivity(MainActivity::class.java).setup().get(); shot(b.window.decorView, "5arabic_second_open")
        Lang.set(a, "en")
        val l = Robolectric.buildActivity(LibraryActivity::class.java).setup().get(); shot(l.window.decorView, "7library")
    }
}
