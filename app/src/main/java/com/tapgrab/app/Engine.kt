package com.tapgrab.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.util.Base64
import android.webkit.CookieManager
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class GrabError(val textId: Int) : Exception()

sealed interface State {
    data object Idle : State
    data class Reading(val firstTime: Boolean) : State
    data class Downloading(val percent: Int) : State
    data object Saving : State
    data class Done(val kind: Kind, val uri: android.net.Uri, val place: String) : State
    data class Failed(val message: Int, val link: String? = null) : State
}

object Engine {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val state = MutableStateFlow<State>(State.Idle)
    val busy get() = state.value.let { it is State.Reading || it is State.Downloading || it is State.Saving }
    private val setup = Mutex()
    private var ready = false
    private const val DAY = 24 * 3600 * 1000L
    private fun prefs(c: Context) = c.getSharedPreferences("engine", Context.MODE_PRIVATE)
    private fun infoFile(c: Context) = File(c.cacheDir, "info.json")

    fun isFirstTime(c: Context) = prefs(c).getLong("updated", 0) == 0L

    fun warmUp(c: Context) { scope.launch { runCatching { prepare(c) } } }

    /** Unpacks the engine, and refreshes it daily because sites change often. */
    private suspend fun prepare(c: Context, forceUpdate: Boolean = false) = setup.withLock {
        if (!ready) {
            YoutubeDL.init(c.applicationContext)
            FFmpeg.init(c.applicationContext)
            ready = true
        }
        val age = System.currentTimeMillis() - prefs(c).getLong("updated", 0)
        if ((age > DAY || (forceUpdate && age > 600_000)) && Net.problem(c) == null) {
            runCatching { YoutubeDL.updateYoutubeDL(c.applicationContext, YoutubeDL.UpdateChannel.STABLE) }
                .onSuccess { prefs(c).edit().putLong("updated", System.currentTimeMillis()).apply() }
        }
    }

    suspend fun inspect(c: Context, url: String): Media {
        prepare(c)
        if (Regex("""\.(jpe?g|png|webp|gif|avif|bmp)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url)) return picture(url, null)
        return try {
            try { ask(c, url) } catch (e: Exception) {
                if (stopped(e) || e is GrabError) throw e
                prepare(c, forceUpdate = true)
                ask(c, url)
            }
        } catch (e: Exception) {
            if (stopped(e)) throw e
            page(url) ?: throw GrabError(explain(e))
        }
    }

    private fun stopped(e: Exception) = e is YoutubeDL.CanceledException || e is InterruptedException

    fun picture(url: String, referer: String?) =
        Media(url, if (url.startsWith("data:")) "Image" else url.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.').ifEmpty { "Image" },
            emptyList(), false, "", listOf(Plan.bigger(url).map { Pic(it) }), referer)

    private fun ask(c: Context, url: String): Media {
        val r = YoutubeDLRequest(url)
        r.addOption("-J").addOption("--no-playlist").addOption("--ignore-no-formats-error")
        r.addOption("--playlist-items", "1:20").addOption("--socket-timeout", "20")
        val json = YoutubeDL.execute(r, "inspect").out.trim().lines().last { it.startsWith("{") }
        val media = Plan.read(url, JSONObject(json))
        if (media.qualities.isEmpty() && !media.hasAudio && media.images.isEmpty()) throw GrabError(R.string.err_unsupported)
        infoFile(c).writeText(json)
        return media
    }

    /** Photo posts: read the picture the page itself announces. */
    private fun page(url: String): Media? = runCatching {
        open(url, null).run {
            if (contentType.orEmpty().startsWith("image/")) return picture(url, null)
            val html = inputStream.use { String(it.upTo(3_000_000)) }
            val pics = Plan.pageImages(html).map { Pic(it) }
            val title = Regex("""<title[^>]*>([^<]+)""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.trim()?.ifEmpty { null } ?: "Photo"
            if (pics.isEmpty()) null else Media(url, title, emptyList(), false, "", listOf(pics), url)
        }
    }.getOrNull()

    fun download(c: Context, m: Media, ch: Choice, into: File, progress: (Int) -> Unit): List<File> {
        // Starting from the description we already have skips reading the page a second time.
        val info = infoFile(c)
        if (m.described && info.exists()) {
            try {
                run(YoutubeDLRequest(emptyList<String>()).addOption("--load-info-json", info.absolutePath), ch, into, progress)
                results(into).let { if (it.isNotEmpty()) return it }
            } catch (e: YoutubeDL.CanceledException) { throw e }
            catch (e: Exception) { if (Net.problem(c) != null) throw e }
            into.listFiles()?.forEach { it.delete() }
        }
        run(YoutubeDLRequest(m.url), ch, into, progress)
        return results(into)
    }

    private fun results(dir: File) = dir.listFiles()?.filter { it.isFile && it.length() > 0 && it.extension !in listOf("part", "ytdl", "temp") }.orEmpty()

    private fun run(r: YoutubeDLRequest, ch: Choice, into: File, progress: (Int) -> Unit) {
        r.addOption("--no-playlist").addOption("--no-mtime").addOption("--windows-filenames")
        r.addOption("--playlist-items", "1:20").addOption("--socket-timeout", "20").addOption("--retries", "10")
        r.addOption("--concurrent-fragments", "8").addOption("--buffer-size", "64K")
        r.addOption("-o", "${into.absolutePath}/%(title).80B [%(id).20B].%(ext)s")
        for ((k, v) in Plan.options(ch)) if (v == null) r.addOption(k) else r.addOption(k, v)
        var shown = 0
        YoutubeDL.execute(r, "download") { p, _, _ ->
            val now = p.toInt().coerceIn(0, 100)
            if (now > shown) { shown = now; progress(now) }
        }
    }

    fun images(m: Media, ch: Choice, into: File, progress: (Int) -> Unit): List<File> {
        val files = mutableListOf<File>()
        m.images.forEachIndexed { i, copies ->
            for (p in copies.drop(ch.from).ifEmpty { copies }) {
                val f = runCatching { fetchImage(p.url, m.referer, into, m.title, i + 1) }.getOrNull() ?: continue
                files += if (ch.format.isEmpty()) f else convert(f, ch.format); break
            }
            progress((i + 1) * 100 / m.images.size)
        }
        return files
    }

    private fun convert(f: File, format: String): File {
        val out = File(f.parentFile, f.nameWithoutExtension + "." + format)
        if (out == f) return f
        val pic = ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        val flat = if (format == "jpg" && pic.hasAlpha()) Bitmap.createBitmap(pic.width, pic.height, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).apply { drawColor(Color.WHITE); drawBitmap(pic, 0f, 0f, null) }
        } else pic
        @Suppress("DEPRECATION")
        val type = when (format) { "png" -> Bitmap.CompressFormat.PNG; "webp" -> Bitmap.CompressFormat.WEBP; else -> Bitmap.CompressFormat.JPEG }
        out.outputStream().use { flat.compress(type, if (format == "webp") 100 else 95, it) }
        f.delete()
        return out
    }

    fun cancel() { YoutubeDL.destroyProcessById("inspect"); YoutubeDL.destroyProcessById("download") }

    fun open(url: String, referer: String?) = (URL(url.replaceFirst("http://", "https://")).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000; readTimeout = 20000
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36")
        if (referer != null) setRequestProperty("Referer", referer)
    }

    private fun java.io.InputStream.upTo(limit: Int): ByteArray {
        val out = ByteArrayOutputStream(); val buf = ByteArray(16384)
        while (out.size() < limit) { val n = read(buf); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    private fun imageFile(into: File, title: String, n: Int, type: String): File? {
        val ext = when (type) { "image/jpeg", "image/jpg" -> "jpg"; "image/svg+xml" -> "svg"; "image/x-icon", "image/vnd.microsoft.icon" -> "ico"; else -> if (type.startsWith("image/")) type.substringAfter('/') else return null }
        val safe = title.replace(Regex("""[\\/:*?"<>|\n\r]"""), " ").trim().take(60).ifEmpty { "Image" }
        return File(into, "$safe $n.$ext")
    }

    private fun fetchImage(url: String, referer: String?, into: File, title: String, n: Int): File? {
        if (url.startsWith("data:")) {
            val type = url.substringAfter("data:").substringBefore(';').substringBefore(',')
            return imageFile(into, title, n, type)?.also { it.writeBytes(Base64.decode(url.substringAfter(','), Base64.DEFAULT)) }
        }
        return open(url, referer).run {
            if (responseCode != 200) return null
            imageFile(into, title, n, contentType.orEmpty().substringBefore(';').trim())
                ?.also { f -> inputStream.use { i -> f.outputStream().use { i.copyTo(it) } } }
        }
    }

    fun explain(e: Throwable): Int {
        if (e is GrabError) return e.textId
        val m = e.message.orEmpty().lowercase()
        return when {
            listOf("private", "log in", "login", "sign in", "cookies", "registered users").any { it in m } -> R.string.err_private
            listOf("unsupported url", "no video", "is not a valid url").any { it in m } -> R.string.err_unsupported
            "no space left" in m -> R.string.err_storage
            listOf("resolve host", "failed to resolve", "name resolution", "no address associated", "network is unreachable", "timed out").any { it in m } -> R.string.err_network
            else -> R.string.err_generic
        }
    }
}
