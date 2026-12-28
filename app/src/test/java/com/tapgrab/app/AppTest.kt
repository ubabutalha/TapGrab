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
    private fun video(vararg s: Pair<Int, Int>) = JSONObject("""{"title":"River crossing at dawn, Sylhet","duration":212,"subtitles":{"en":[{"ext":"vtt"}],"bn":[{"ext":"vtt"}],"live_chat":[]},"automatic_captions":{"hi":[{}],"en-orig":[{}],"en":[{}]},"thumbnails":[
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
        fun text() = Robolectric.buildService(DownloadService::class.java).create().get().state().extras.getCharSequence("android.text").toString()
        Queue.jobs.value = listOf(job(1, "A", Job.Step.RUNNING, 42)); assertEquals("42% · Downloading", text())
        Queue.jobs.value = listOf(job(1, "A", Job.Step.RUNNING, 40), job(2, "B", Job.Step.RUNNING, 60), job(3, "C", Job.Step.WAITING)); assertEquals("50% · Downloading · 1 waiting", text())
        Queue.jobs.value = listOf(job(1, "A", Job.Step.PAUSED, 40).copy(why = R.string.err_battery)); assertEquals(app.getString(R.string.err_battery), text())
        assertEquals(-1, DownloadService.average(listOf(job(1, "A", Job.Step.RUNNING, -1))))
        Queue.jobs.value = emptyList()
    }


    @Test fun subtitlesAndPlaylists() {
        val m = Plan.read("u", video(1920 to 1080))
        assertEquals(212, m.seconds)
        assertEquals(setOf("en", "bn"), m.subs.filter { !it.auto }.map { it.code }.toSet()); assertEquals("en-orig", m.subs.first { it.auto }.code)
        assertNull(Plan.listing(video(1920 to 1080)))
        val l = Plan.listing(JSONObject("""{"title":"L","entries":[{"_type":"url","url":"https://a/1","title":"One","duration":61},{"_type":"url_transparent","url":"https://a/2"}]}"""))!!
        assertEquals(listOf("One", "https://a/2"), l.items.map { it.title })
        // A post with several pictures is one post, not a playlist.
        assertNull(Plan.listing(JSONObject("""{"title":"L","entries":[{"thumbnail":"https://a/1.jpg","formats":[]},{"thumbnail":"https://a/2.jpg","formats":[]}]}""")))
    }

    @Test fun options() {
        fun o(c: Choice) = Plan.options(c).joinToString(" ") { it.first + (it.second?.let { v -> "=$v" } ?: "") }
        assertTrue("--download-sections=*60-120" in o(Choice(Kind.VIDEO, start = 60, end = 120)))
        assertFalse("sub" in o(Choice(Kind.VIDEO, start = 60, end = 120, sub = "en")))
        assertTrue("--sub-langs=en" in o(Choice(Kind.VIDEO, sub = "en")) && "--embed-subs" in o(Choice(Kind.VIDEO, sub = "en")))
        assertTrue("res:720,fps" in o(Choice(Kind.VIDEO, cap = 720)))
        assertTrue("--audio-format=mp3" in o(Choice(Kind.MUSIC, format = "mp3", kbps = 128, start = 5, end = 9)) && "*5-9" in o(Choice(Kind.MUSIC, start = 5, end = 9)))
        assertEquals(90, Plan.seconds("1:30")); assertEquals(90, Plan.seconds("90")); assertEquals(3723, Plan.seconds("1:02:03")); assertEquals(90, Plan.seconds("১:৩০")); assertNull(Plan.seconds("abc")); assertNull(Plan.seconds(""))
        assertEquals("1:02:03", Plan.clock(3723)); assertEquals("1:05", Plan.clock(65))
    }

    @Test fun videoLinksNeverBecomeACover() {
        for (u in listOf("https://www.youtube.com/watch?v=1", "https://youtu.be/1", "https://m.youtube.com/shorts/1", "https://music.youtube.com/watch?v=1")) assertTrue(u, Plan.isYouTube(u))
        assertFalse(Plan.isYouTube("https://notyoutube.com/1")); assertFalse(Plan.isYouTube("https://a.com/youtube.com/1"))
        assertTrue(Plan.isVideoPage("""<meta property="og:video" content="x">""")); assertFalse(Plan.isVideoPage("""<meta property="og:image" content="x">"""))
        assertEquals(R.string.err_video, Engine.explain(Exception("Sign in to confirm you\u2019re not a bot")))
        assertEquals(R.string.err_video, Engine.explain(Exception("WARNING: Only images are available [no formats shared]")))
        assertEquals(R.string.err_private, Engine.explain(Exception("Private video. Sign in if you've been granted access")))
        assertEquals(R.string.err_private, Engine.explain(Exception("Sign in to confirm your age")))
    }

    @Test fun queueSurvivesRestart() {
        val j = Job(7, Media("https://a/1", "T", images = listOf(listOf(Pic("https://a/1.jpg"), Pic("https://a/2.jpg"))), referer = "https://a"),
            Choice(Kind.IMAGE, 1, 2, "png", 3, true, 1, 720, 5, 9, "en"), at = 99)
        fun again(x: Job) = Queue.read(JSONObject(Queue.write(x).toString()))
        val back = again(j)
        assertEquals(j.choice, back.choice); assertEquals(j.media.images, back.media.images); assertEquals(99L, back.at); assertEquals("https://a", back.media.referer)
        // A pause by the person stays; a pause by the app goes on by itself.
        val mine = again(j.copy(step = Job.Step.PAUSED, percent = 33)); assertEquals(Job.Step.PAUSED, mine.step); assertFalse(mine.ready(100)); assertEquals(33, mine.percent)
        assertTrue(again(j.copy(step = Job.Step.PAUSED, why = R.string.err_battery)).ready(100))
        assertEquals(Job.Step.WAITING, again(j.copy(step = Job.Step.RUNNING)).step); assertEquals(Job.Step.FAILED, again(j.copy(step = Job.Step.FAILED, error = R.string.err_video)).step)
        // Written by version 1.2.
        assertEquals(Job.Step.WAITING, Queue.read(Queue.write(j).put("failed", 0)).step); assertEquals(Job.Step.FAILED, Queue.read(Queue.write(j).put("failed", 2131)).step)
        Queue.jobs.value = emptyList()
        Queue.add(app, j.media, j.choice, at = System.currentTimeMillis() + 3_600_000)
        assertTrue(Queue.ready().isEmpty()); assertEquals(1, Queue.ready(System.currentTimeMillis() + 3_700_000).size)
        assertNotNull(shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).nextScheduledAlarm)
        val id = Queue.jobs.value[0].id; Queue.folder(app, id).mkdirs(); Queue.folder(app, 5).mkdirs()
        Queue.jobs.value = emptyList(); Queue.load(app); assertEquals(1, Queue.jobs.value.size)
        assertTrue(Queue.folder(app, id).exists()); assertFalse("left-over pieces are cleared", Queue.folder(app, 5).exists())
        Queue.remove(app, id); Queue.load(app); assertTrue(Queue.jobs.value.isEmpty()); assertFalse(Queue.folder(app, id).exists())
    }

    @Test fun battery() {
        assertTrue(Guard.batteryLow(15, 14, false)); assertFalse(Guard.batteryLow(15, 15, false)); assertFalse(Guard.batteryLow(15, 5, true)); assertFalse(Guard.batteryLow(0, 1, false)); assertFalse(Guard.batteryLow(15, -1, false))
        assertEquals(15, Prefs.battery(app)); assertEquals(1, Prefs.parallel(app)); Prefs.of(app).edit().putInt("parallel", 9).apply(); assertEquals(5, Prefs.parallel(app))
    }

    @Test fun fileNames() {
        assertEquals("Tea Garden Walk - TapGrab.mp4", Plan.finalName("Tea Garden Walk~~0-abc.mp4")); assertEquals("চা বাগান - TapGrab.mp3", Plan.finalName("চা বাগান~~0-a.b.mp3"))
        assertEquals("A - TapGrab.srt", Plan.finalName("A~~0-x.en.srt")); assertEquals("a ~~ b - TapGrab.mp4", Plan.finalName("a ~~ b~~2-x.mp4")); assertEquals("File - TapGrab.jpg", Plan.finalName("~~1.jpg"))
        assertTrue(Plan.isFinished("A.f5.live~~0-x.mp4")); for (n in listOf("A~~0-x.f137.mp4", "A~~0-x.mp4.part", "A~~0-x.f140.m4a.part-Frag3", "A~~0-x.temp.mp4", "A~~0-x.mp4.ytdl")) assertFalse(n, Plan.isFinished(n))
    }

    @Test fun siteNames() {
        for ((u, n) in mapOf("https://youtu.be/1" to "YouTube", "https://m.facebook.com/x" to "Facebook", "https://x.com/a" to "X", "https://www.netflix.com/a" to "netflix.com", "https://pin.it/1" to "Pinterest", "https://in.pinterest.co.uk/1" to "Pinterest", "https://www.example.org:8080/a" to "example.org", "data:image/png" to ""))
            assertEquals(u, n, Sites.name(u))
    }

    @Test fun reportAndBackup() {
        Log.close()
        val now = 1_798_400_000L // 28 December 2026
        Log.add(app, Media("https://youtu.be/1", "One"), "One - TapGrab.mp4", Uri.parse("content://x/1"), Kind.VIDEO, 100, now)
        Log.add(app, Media("https://youtu.be/2", "Two"), "Two - TapGrab.mp3", Uri.parse("content://x/2"), Kind.MUSIC, 50, now)
        Log.add(app, Media("data:image/png;base64,AAAA", "Pic", referer = "https://www.google.com/search"), "Pic - TapGrab.png", Uri.parse("content://x/3"), Kind.IMAGE, 5, now - 40 * 86_400)
        Log.traffic(app, 1000, 202612); Log.traffic(app, 500, 202612)
        var r = Log.report(app, 202612); assertEquals(2, r.total); assertEquals(listOf("YouTube" to 2), r.sites); assertEquals(1500L, r.bytes)
        assertEquals(1, Log.report(app, 202611).total); assertEquals(202701, Log.shift(202612, 1)); assertEquals(202512, Log.shift(202601, -1))
        Log.gone(app, Uri.parse("content://x/1")); assertEquals("deleting a file keeps the count", 2, Log.report(app, 202612).total); assertTrue(Log.restored(app, Kind.VIDEO).isEmpty())

        SearchHistory.clear(app); SearchHistory.add(app, "rose", Mode.IMAGES); Prefs.put(app, "theme", "light"); Prefs.of(app).edit().putInt("battery", 25).putInt("parallel", 3).apply()
        app.getSharedPreferences("vault", 0).edit().putString("wrapped", "SECRET").commit()
        val text = Backup.write(app); assertFalse("SECRET" in text)
        // A new phone.
        Log.close(); app.deleteDatabase("log.db"); Prefs.of(app).edit().clear().commit()
        for (bad in listOf("", "hello", "{}", "[1]", """{"app":"TapGrab","format":1}""")) { assertThrows(GrabError::class.java) { Backup.read(app, bad) }; assertEquals("dark", Prefs.theme(app)) }
        repeat(2) { Backup.read(app, text) }
        assertEquals("light", Prefs.theme(app)); assertEquals(25, Prefs.battery(app)); assertEquals(3, Prefs.parallel(app)); assertEquals(listOf("rose"), SearchHistory.all(app).map { it.text })
        r = Log.report(app, 202612); assertEquals("restoring twice adds nothing twice", 2, r.total); assertEquals(1500L, r.bytes)
        val old = Log.restored(app, Kind.MUSIC).single(); assertEquals("https://youtu.be/2", old.link); assertFalse(old.here)
        Store.delete(app, old); assertTrue(Log.restored(app, Kind.MUSIC).isEmpty())
        Backup.read(app, text.replace("\"light\"", "\"evil\"")); assertEquals("light", Prefs.theme(app))
        Prefs.put(app, "theme", "dark"); Log.close()
    }

    @Test fun findingCopies() {
        fun s(id: Int, size: Long, t: Long) = Saved(Uri.parse("content://x/$id"), "$id", "video/mp4", size, t) to Kind.VIDEO
        val data = mapOf("1" to "aaaa", "2" to "aaaa", "3" to "bbbb", "4" to "cc", "5" to "dddd")
        val all = listOf(s(1, 4, 20), s(2, 4, 10), s(3, 4, 5), s(4, 2, 1), s(5, 4, 1), s(6, 4, 1), s(7, 4, 1))
        val g = CleanActivity.copies(all) { data[it.name]?.byteInputStream() }
        assertEquals("oldest first, unreadable files never match", listOf(listOf("2", "1")), g.map { l -> l.map { it.first.name } })
        assertEquals(listOf("a"), CleanActivity.old(listOf(Saved(Uri.EMPTY, "a", "", 1, 0) to Kind.VIDEO, Saved(Uri.EMPTY, "b", "", 1, 99 * 86_400) to Kind.VIDEO), 100L * 86_400).map { it.first.name })
    }


    @Test fun sealedFiles() {
        val key = VaultCrypto.random(32); val f = File(app.cacheDir, "s.tgv"); val p = VaultCrypto.PIECE
        for (n in listOf(1, 1000, p - 1, p, p + 1, 2 * p, 2 * p + 77)) {
            val plain = VaultCrypto.random(n); assertEquals(n.toLong(), VaultCrypto.seal(key, "নাম.mp4", plain.inputStream(), f))
            VaultCrypto.Reader(f, key).use { r ->
                assertEquals("নাম.mp4", r.name); assertEquals(n.toLong(), r.size)
                val out = java.io.ByteArrayOutputStream(); r.each { b, k -> out.write(b, 0, k) }; assertArrayEquals(plain, out.toByteArray())
                val b = ByteArray(10); val at = n / 2; val got = r.read(at.toLong(), b, 0, 10); assertArrayEquals(plain.copyOfRange(at, at + got), b.copyOf(got)); assertEquals(-1, r.read(n.toLong(), b, 0, 1))
            }
        }
        fun refused(bytes: ByteArray, k: ByteArray = key) { f.writeBytes(bytes); assertTrue(runCatching { VaultCrypto.Reader(f, k).use { r -> r.each { _, _ -> } } }.isFailure) }
        val good = f.readBytes(); val seal = VaultCrypto.TAG; val head = (good.size - (2 * p + 77) - 3 * seal)
        assertFalse(String(good, Charsets.ISO_8859_1).contains("mp4"))
        refused(good, VaultCrypto.random(32)); refused(good.copyOf().also { it[good.size - 1]++ }); refused(good.copyOf().also { it[head + 5]++ }); refused(good.copyOf().also { it[25]++ })
        refused(good.copyOf(head + 2 * (p + seal))) // the end cut off at a piece border
        refused(good.copyOfRange(0, head) + good.copyOfRange(head + p + seal, head + 2 * (p + seal)) + good.copyOfRange(head, head + p + seal) + good.copyOfRange(head + 2 * (p + seal), good.size)) // pieces swapped
    }

    @Test fun lockedFolder() {
        app.getSharedPreferences("vault", 0).edit().clear().commit(); Vault.lock()
        assertFalse(Vault.isSet(app)); Vault.setPassword(app, "১২৩৪ab"); Vault.lock(); assertTrue(Vault.isSet(app)); assertFalse(Vault.isOpen)
        assertFalse(Vault.open(app, "1234ab")); assertFalse(Vault.isOpen); assertTrue(Vault.open(app, "১২৩৪ab"))
        assertFalse("১২৩৪ab" in app.getSharedPreferences("vault", 0).all.values.joinToString())
        repeat(5) { assertFalse(Vault.open(app, "x")) }
        assertTrue(Vault.wait(app) in 20..30); assertTrue(Vault.wait(app, 0) > 0); assertEquals(0, Vault.wait(app, System.currentTimeMillis() + 31_000))
        assertTrue(Vault.open(app, "১২৩৪ab")); assertEquals(0, Vault.wait(app))
        val src = File(app.cacheDir, "a.jpg").apply { writeText("hello") }; val uri = Uri.fromFile(src)
        Vault.moveIn(app, Saved(uri, "a.jpg", "image/jpeg", 5, 0), Kind.IMAGE)
        val i = Vault.list(app).single(); assertEquals("a.jpg" to 5L, i.name to i.size); assertFalse("hello" in i.file.readText(Charsets.ISO_8859_1))
        assertThrows(GrabError::class.java) { Vault.moveIn(app, Saved(uri, "b.jpg", "image/jpeg", 999, 0), Kind.IMAGE) }
        assertEquals(1, Vault.list(app).size); assertEquals("nothing half-made stays", 1, i.file.parentFile!!.list()!!.size)
        Vault.lock(); assertThrows(GrabError::class.java) { Vault.reader(i.file) }
    }

    @Test fun lockedFolderFromVersion12() {
        val p = app.getSharedPreferences("vault", 0); Vault.lock()
        val salt = ByteArray(16) { it.toByte() }
        val hash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(javax.crypto.spec.PBEKeySpec("old pass".toCharArray(), salt, 120_000, 256)).encoded
        fun t(b: ByteArray) = android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP)
        p.edit().clear().putString("salt", t(salt)).putString("hash", t(hash)).commit()
        File(app.filesDir, "vault").deleteRecursively(); val dir = File(app.filesDir, "vault/Video").apply { mkdirs() }
        File(dir, "mine.mp4").writeText("private"); File(dir, "x.new").writeText("half")
        assertFalse(Vault.open(app, "wrong")); assertTrue(p.contains("hash")); assertTrue(Vault.open(app, "old pass")); assertFalse(p.contains("hash"))
        Vault.tidy(app)
        val i = Vault.list(app).single(); assertEquals("mine.mp4", i.name); assertEquals(1, dir.list()!!.size)
        val out = java.io.ByteArrayOutputStream(); Vault.reader(i.file).use { r -> r.each { b, n -> out.write(b, 0, n) } }; assertEquals("private", out.toString())
        Vault.lock(); assertTrue(Vault.open(app, "old pass")); Vault.lock()
    }


    @Test fun searchHistory() {
        SearchHistory.clear(app)
        SearchHistory.add(app, "rose", Mode.IMAGES); SearchHistory.add(app, "news", Mode.WEB); SearchHistory.add(app, "rose", Mode.IMAGES)
        assertEquals(listOf("rose", "news"), SearchHistory.all(app).map { it.text })
        SearchHistory.remove(app, SearchHistory.all(app)[0]); assertEquals(1, SearchHistory.all(app).size)
        SearchHistory.clear(app); assertTrue(SearchHistory.all(app).isEmpty())
    }

    @Test fun range() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get(); val b = RangeBar(a, 100, R.color.line) {}
        b.set(60, 120); assertEquals(60 to 100, b.start to b.end); b.set(50, 20); assertEquals(50 to 51, b.start to b.end); b.set(-5, 10); assertEquals(0 to 10, b.start to b.end)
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
    private fun tap(v: View, text: String, up: Boolean = false): Boolean {
        if (v is TextView && v.text.toString() == text) return (if (up) v.parent as View else v).performClick()
        return v is ViewGroup && (0 until v.childCount).any { tap(v.getChildAt(it), text, up) }
    }

    @Test fun splashOnlyOnce() {
        assertEquals(1, splashes(Robolectric.buildActivity(MainActivity::class.java).create().get()))
        assertEquals(0, splashes(Robolectric.buildActivity(MainActivity::class.java).create().get()))
    }

    private fun job(id: Long, title: String, step: Job.Step, percent: Int = 0, at: Long = 0, error: Int = 0, kind: Kind = Kind.VIDEO) =
        Job(id, Media("https://x/$id", title), Choice(kind), at, step, percent, error, null, "Download/TapGrab/${kind.folder}")

    /** Bangla pictures for the website. */
    @Test fun sitePictures() {
        Prefs.of(app).edit().putBoolean("welcomed", true).putLong("checked", Long.MAX_VALUE / 2).putString("lang", "bn").putString("theme", "dark").apply()
        val m = Plan.read("u", video(3840 to 2160, 1920 to 1080, 1280 to 720, 854 to 480, 640 to 360, 256 to 144)).copy(title = "ভোরের নদী পারাপার, সিলেট")
        Queue.jobs.value = emptyList(); Engine.notice.value = null; Engine.reading.value = null
        val a = open<MainActivity>(); shot(a.window.decorView, "site_home")
        Queue.jobs.value = listOf(job(1, "ভোরের নদী পারাপার, সিলেট", Job.Step.RUNNING, 64), job(2, "চা বাগানে এক সকাল", Job.Step.PAUSED, 38), job(3, "টিনের চালে বৃষ্টির শব্দ", Job.Step.WAITING, at = 1_798_488_000_000, kind = Kind.MUSIC), job(4, "ঘুড়ি উৎসব", Job.Step.WAITING))
        shot(a.window.decorView, "site_progress"); shot(open<QueueActivity>().window.decorView, "site_queue"); Queue.jobs.value = emptyList()
        a.choose(m); shot(sheetView(), "site_choose"); assertTrue(tap(sheetView(), a.getString(R.string.video), up = true)); assertTrue(tap(sheetView(), a.getString(R.string.cut))); shot(sheetView(), "site_cut")
        val s = open<SearchActivity>(); s.pickFilters(); assertTrue(tap(sheetView(), a.getString(R.string.large))); shot(sheetView(), "site_filters")
        val rep = open<ReportActivity>(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)); rep.show(202612, Log.Month(mapOf(Kind.VIDEO to 34, Kind.MUSIC to 21, Kind.IMAGE to 9), listOf("YouTube" to 31, "Facebook" to 14, "TikTok" to 9, "Instagram" to 6), 3_420_000_000)); shot(rep.window.decorView, "site_report")
        Vault.lock(); app.getSharedPreferences("vault", 0).edit().clear().commit(); Vault.setPassword(app, "abcd"); shot(open<VaultActivity>().window.decorView, "site_vault"); Vault.lock()
        Lang.set(app, "en")
    }

    @Test fun screens() {
        Prefs.of(app).edit().putBoolean("welcomed", true).putLong("checked", Long.MAX_VALUE / 2).apply()
        val m = Plan.read("u", video(3840 to 2160, 2560 to 1440, 1920 to 1080, 1280 to 720, 854 to 480, 640 to 360, 426 to 240, 256 to 144))
        val saved = listOf(Saved(Uri.parse("content://x/1"), "River crossing at dawn, Sylhet - TapGrab.mp4", "video/mp4", 48_200_000, 1_798_400_000, "YouTube", "https://youtu.be/1"), Saved(Uri.parse("content://x/2"), "Tea garden walk - TapGrab.mp4", "video/mp4", 12_900_000, 1_798_310_000, "Facebook"), Saved(Uri.EMPTY, "Kite festival - TapGrab.mp4", "", 9_900_000, 1_797_310_000, "TikTok", "https://x/9", false))
        for (theme in listOf("dark", "light")) {
            Prefs.put(app, "theme", theme)
            val t = "_$theme"
            Queue.jobs.value = emptyList(); Engine.notice.value = null; Engine.reading.value = null
            val a = open<MainActivity>(); val d = a.window.decorView
            shot(d, "home$t")
            a.suggest("https://www.youtube.com/watch?v=dawn-river"); shot(d, "copied$t")
            Queue.jobs.value = listOf(job(1, "River crossing at dawn, Sylhet", Job.Step.RUNNING, 42), job(2, "Tea garden walk", Job.Step.WAITING), job(3, "Rain on a tin roof", Job.Step.WAITING, at = 1_798_488_000_000, kind = Kind.MUSIC), job(4, "Kite festival", Job.Step.FAILED, error = R.string.err_video))
            shot(d, "progress$t")
            Queue.jobs.value += job(5, "Harbour lights", Job.Step.PAUSED, 63).copy(why = R.string.err_battery); shot(open<QueueActivity>().window.decorView, "queue$t")
            Queue.jobs.value = listOf(job(5, "Harbour lights", Job.Step.PAUSED, 63).copy(why = R.string.err_battery)); shot(d, "paused$t")
            Queue.jobs.value = emptyList(); Engine.notice.value = Notice.Failed(R.string.err_video, "https://x.y"); shot(d, "error$t"); Engine.notice.value = null
            a.choose(m); shot(sheetView(), "choose$t")
            assertTrue(tap(sheetView(), "Video", up = true)); shot(sheetView(), "video$t")
            assertTrue(tap(sheetView(), "Cut")); shot(sheetView(), "cut$t")
            a.choose(m.copy(qualities = emptyList(), images = emptyList())); shot(sheetView(), "audio$t")
            PlaylistActivity.listing = Listing("Songs of the river", (1..8).map { Listing.Item("https://x/$it", listOf("Majhi", "Bhatiyali evening", "Monsoon boat", "Ferry at noon")[it % 4] + " $it", 180 + it * 7) })
            val p = open<PlaylistActivity>(); shot(p.window.decorView, "playlist$t"); p.formats(PlaylistActivity.listing!!); shot(sheetView(), "playlist_formats$t")
            shot(Robolectric.buildActivity(RingtoneActivity::class.java, android.content.Intent().setData(Uri.parse("content://x/1")).putExtra("name", "Rain on a tin roof.mp3").putExtra("seconds", 212)).setup().get().window.decorView, "ringtone$t")
            app.getSharedPreferences("vault", 0).edit().clear().commit(); shot(open<VaultActivity>().window.decorView, "vault_new$t")
            Vault.lock(); Vault.setPassword(app, "abcd"); app.getSharedPreferences("vault", 0).edit().putString("finger", "AAAA").commit()
            val va = Robolectric.buildActivity(VaultActivity::class.java).create().start().get(); app.getSharedPreferences("vault", 0).edit().putString("finger", "AAAA").commit()
            va.show(listOf(Vault.Item(File("a"), Kind.VIDEO, "Family trip - TapGrab.mp4", 48_200_000), Vault.Item(File("b"), Kind.IMAGE, "Old photo - TapGrab.jpg", 1_900_000)))
            va.window.decorView.apply { measure(View.MeasureSpec.makeMeasureSpec(786, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1704, View.MeasureSpec.EXACTLY)); layout(0, 0, 786, 1704) }; shot(va.window.decorView, "vault$t")
            app.getSharedPreferences("vault", 0).edit().remove("finger").commit()
            val rep = open<ReportActivity>(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)); rep.show(202612, Log.Month(mapOf(Kind.VIDEO to 34, Kind.MUSIC to 21, Kind.IMAGE to 9), listOf("YouTube" to 31, "Facebook" to 14, "TikTok" to 9, "Instagram" to 6, "" to 4), 3_420_000_000)); shot(rep.window.decorView, "report$t")
            val st = open<StorageActivity>(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)); st.show(mapOf(Kind.VIDEO to 5_100_000_000, Kind.MUSIC to 640_000_000, Kind.IMAGE to 210_000_000), 41_000_000_000); shot(st.window.decorView, "storage$t")
            val cl = Robolectric.buildActivity(CleanActivity::class.java, android.content.Intent().putExtra("same", true)).setup().get(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)); cl.show(saved.map { it to Kind.VIDEO } + (saved[1] to Kind.VIDEO), setOf(1)); shot(cl.window.decorView, "clean$t")
            val se = open<SettingsActivity>(); shot(se.window.decorView, "settings$t")
            SearchHistory.clear(app); SearchHistory.add(app, "boat race news", Mode.WEB); SearchHistory.add(app, "folk songs live", Mode.VIDEOS); SearchHistory.add(app, "river sunrise", Mode.IMAGES)
            val s = open<SearchActivity>(); shot(s.window.decorView, "history$t"); s.pickFilters(); shot(sheetView(), "filters$t")
            shot(open<InfoActivity>("about").window.decorView, "about$t"); shot(open<InfoActivity>("faq").window.decorView, "faq$t"); shot(open<InfoActivity>("guide").window.decorView, "guide$t")
            shot(open<LanguageActivity>().window.decorView, "languages$t")
            val l = open<LibraryActivity>(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400)); l.show(saved); shot(l.window.decorView, "library$t")
        }
        Prefs.put(app, "theme", "dark")
        for (c in listOf("bn", "ar", "ta", "de", "hi")) {
            Lang.set(app, c)
            shot(open<SettingsActivity>().window.decorView, "settings_$c"); shot(open<InfoActivity>("faq").window.decorView, "faq_$c"); shot(open<InfoActivity>("guide").window.decorView, "guide_$c")
            val a = open<MainActivity>(); a.choose(m); shot(sheetView(), "choose_$c"); assertTrue(tap(sheetView(), a.getString(R.string.video), up = true)); assertTrue(tap(sheetView(), a.getString(R.string.cut))); shot(sheetView(), "cut_$c")
        }
        Lang.set(app, "en")
    }
}
