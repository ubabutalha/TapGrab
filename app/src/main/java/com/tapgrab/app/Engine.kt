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
import java.util.UUID

class GrabError(val textId: Int) : Exception()

/** What the big circle on the home screen shows when nothing is running. */
sealed interface Notice {
    data class Done(val uri: android.net.Uri, val place: String) : Notice
    data class Failed(val message: Int, val link: String? = null) : Notice
}
/** A link is being read; [firstTime] also unpacks the engine, which takes longer. */
class Reading(val firstTime: Boolean)

object Engine {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val reading = MutableStateFlow<Reading?>(null)
    val notice = MutableStateFlow<Notice?>(null)
    val busy get() = reading.value != null || Queue.running.isNotEmpty()
    private val setup = Mutex()
    private var ready = false
    private const val DAY = 24 * 3600 * 1000L
    /** Version of the yt-dlp file in res/raw. */
    private const val BUNDLED = "2026.12.12"
    private fun prefs(c: Context) = c.getSharedPreferences("engine", Context.MODE_PRIVATE)
    private fun infoFile(c: Context, name: String) = File(c.cacheDir, "info/$name.json")

    /**
     * YouTube changes what it gives to which kind of player. When the usual way returns no video,
     * the others are tried in turn before giving up.
     */
    private fun ways(url: String): List<String?> = if (Plan.isYouTube(url)) listOf(null, "web_embedded,default", "tv,web_embedded", "visionos,android_vr") else listOf(null)

    fun isFirstTime(c: Context) = prefs(c).getLong("updated", 0) == 0L

    fun warmUp(c: Context) { scope.launch { runCatching { prepare(c) } } }

    /** Unpacks the engine, and refreshes it daily because sites change often. */
    private suspend fun prepare(c: Context, forceUpdate: Boolean = false) = setup.withLock {
        val app = c.applicationContext
        if (!ready) {
            // A phone that could not refresh its engine still gets the newer one that came with this app.
            if (prefs(c).getString("bundled", null) != BUNDLED) {
                val installed = runCatching { YoutubeDL.version(app) }.getOrNull()
                if (installed == null || installed < BUNDLED) File(app.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}").delete()
                prefs(c).edit().putString("bundled", BUNDLED).apply()
            }
            YoutubeDL.init(app)
            FFmpeg.init(app)
            ready = true
        }
        val age = System.currentTimeMillis() - prefs(c).getLong("updated", 0)
        if ((age > DAY || (forceUpdate && age > 600_000)) && Net.problem(c) == null) {
            runCatching { YoutubeDL.updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE) }
                .onSuccess { prefs(c).edit().putLong("updated", System.currentTimeMillis()).apply() }
        }
    }

    /** Finds out what a link holds: a [Media] or a [Listing]. */
    suspend fun inspect(c: Context, url: String): Any {
        prepare(c)
        if (Regex("""\.(jpe?g|png|webp|gif|avif|bmp)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url)) return picture(url, null)
        var problem: Exception = GrabError(R.string.err_generic)
        ways(url).forEachIndexed { i, way ->
            for (again in 0..(if (i == 0) 1 else 0)) {
                try { return ask(c, url, way) } catch (e: Exception) {
                    if (stopped(e)) throw e
                    // The first answer names the real reason; later ways often fail with side effects.
                    if (i == 0) problem = e
                    if (final(e)) throw GrabError(explain(e))
                }
                if (i == 0 && again == 0) prepare(c, forceUpdate = true)
            }
        }
        return (if (Plan.isYouTube(url)) null else page(url)) ?: throw GrabError(explain(problem))
    }

    private fun stopped(e: Exception) = e is YoutubeDL.CanceledException || e is InterruptedException
    /** Trying again cannot change these. */
    private fun final(e: Exception) = listOf("private video", "members-only", "has been removed", "confirm your age").any { it in e.message.orEmpty().lowercase() }

    fun picture(url: String, referer: String?) =
        Media(url, if (url.startsWith("data:")) "Image" else url.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBeforeLast('.').ifEmpty { "Image" },
            images = listOf(Plan.bigger(url).map { Pic(it) }), referer = referer)

    private fun YoutubeDLRequest.way(way: String?) = apply { if (way != null) addOption("--extractor-args", "youtube:player_client=$way") }

    private fun ask(c: Context, url: String, way: String?): Any {
        val r = YoutubeDLRequest(url).way(way)
        r.addOption("-J").addOption("--no-playlist").addOption("--flat-playlist").addOption("--ignore-no-formats-error")
        r.addOption("--playlist-items", "1:500").addOption("--socket-timeout", "20")
        val answer = YoutubeDL.execute(r, "inspect")
        val json = answer.out.trim().lines().last { it.startsWith("{") }
        val root = JSONObject(json)
        Plan.listing(root)?.let { return it }
        val media = Plan.read(url, root)
        if (!media.isVideo && !media.hasAudio) {
            // A video page without a video: never pass its cover off as the result.
            if (Plan.isYouTube(url) || media.seconds > 0) throw Exception(answer.err.ifBlank { "" } + " [no formats shared]")
            if (media.images.isEmpty()) throw GrabError(R.string.err_unsupported)
        }
        val name = UUID.randomUUID().toString()
        infoFile(c, name).apply { parentFile!!.mkdirs(); parentFile!!.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > DAY / 4 }?.forEach { it.delete() }; writeText(json) }
        return media.copy(info = name)
    }

    /** Photo posts: read the picture the page itself announces. */
    private fun page(url: String): Media? = runCatching {
        open(url, null).run {
            if (contentType.orEmpty().startsWith("image/")) return picture(url, null)
            val html = inputStream.use { String(it.upTo(3_000_000)) }
            val pics = Plan.pageImages(html).map { Pic(it) }
            val title = Regex("""<title[^>]*>([^<]+)""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.trim()?.ifEmpty { null } ?: "Photo"
            if (pics.isEmpty() || Plan.isVideoPage(html)) null else Media(url, title, images = listOf(pics), referer = url)
        }
    }.getOrNull()

    /** The person or the app stopped this download on purpose. */
    class Stopped : Exception()

    /**
     * Downloads into the folder [into], which keeps half-finished files. Calling it again with the
     * same folder goes on where it stopped. [go] turns false when the download should stop.
     */
    suspend fun download(c: Context, id: Long, m: Media, ch: Choice, into: File, go: () -> Boolean, progress: (Int) -> Unit): List<File> {
        prepare(c)
        var problem: Exception? = null
        fun attempt(choice: Choice, r: YoutubeDLRequest): List<File>? {
            if (!go()) throw Stopped()
            try {
                run(id, r, choice, into, go, progress)
                results(into).let { if (it.isNotEmpty()) return it }
            } catch (e: Exception) {
                if (!go()) throw Stopped()
                if (stopped(e)) throw e
                if (problem == null) problem = e
                if (final(e) || Net.problem(c) != null || "no space left" in e.message.orEmpty().lowercase()) throw e
            }
            return null
        }
        // Starting from the description we already have skips reading the page a second time.
        val info = m.info?.let { infoFile(c, it) }?.takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < DAY / 6 }
        if (info != null) attempt(ch, YoutubeDLRequest(emptyList<String>()).addOption("--load-info-json", info.absolutePath))?.let { return it }
        for (way in ways(m.url)) attempt(ch, YoutubeDLRequest(m.url).way(way))?.let { return it }
        // A video without its subtitles is better than no video.
        if (ch.sub.isNotEmpty()) attempt(ch.copy(sub = ""), YoutubeDLRequest(m.url))?.let { return it }
        throw problem ?: GrabError(R.string.err_generic)
    }

    /** The finished files, the main one first. Pieces of an interrupted download are left out. */
    private fun results(dir: File) = dir.listFiles()?.filter { it.isFile && it.length() > 0 && Plan.isFinished(it.name) }.orEmpty().sortedBy { it.extension == "srt" }

    private fun process(id: Long) = "download-$id"

    private fun run(id: Long, r: YoutubeDLRequest, ch: Choice, into: File, go: () -> Boolean, progress: (Int) -> Unit) {
        r.addOption("--no-playlist").addOption("--no-mtime").addOption("--windows-filenames")
        r.addOption("--playlist-items", "1:20").addOption("--socket-timeout", "20").addOption("--retries", "10")
        r.addOption("--continue").addOption("--concurrent-fragments", "8").addOption("--buffer-size", "64K")
        r.addOption("-o", "${into.absolutePath}/${Plan.TEMPLATE}")
        for ((k, v) in Plan.options(ch)) if (v == null) r.addOption(k) else r.addOption(k, v)
        var shown = 0
        // While cutting, the site sends no percentage.
        if (ch.isCut) progress(-1)
        YoutubeDL.execute(r, process(id)) { p, _, _ ->
            if (!go()) stopDownload(id)
            val now = p.toInt().coerceIn(0, 100)
            if (now > shown && !ch.isCut) { shown = now; progress(now) }
        }
    }

    fun images(m: Media, ch: Choice, into: File, go: () -> Boolean, progress: (Int) -> Unit): List<File> {
        val files = mutableListOf<File>()
        m.images.forEachIndexed { i, copies ->
            if (!go()) throw Stopped()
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

    /** Makes an MP3 of one part of a saved file, with a soft ending. */
    suspend fun ringtone(c: Context, from: File, to: File, start: Int, end: Int) {
        prepare(c)
        val bin = c.applicationInfo.nativeLibraryDir
        val base = File(c.noBackupFilesDir, "${YoutubeDL.baseName}/packages")
        val length = end - start
        val p = ProcessBuilder("$bin/libffmpeg.so", "-v", "error", "-y", "-ss", "$start", "-t", "$length", "-i", from.path, "-vn",
            "-af", "afade=t=out:st=${maxOf(0, length - 1)}:d=1", "-c:a", "libmp3lame", "-b:a", "192k", to.path).redirectErrorStream(true)
        p.environment()["LD_LIBRARY_PATH"] = "$base/python/usr/lib:$base/ffmpeg/usr/lib"
        val run = p.start()
        run.outputStream.close()
        run.inputStream.use { it.readBytes() }
        if (run.waitFor() != 0 || to.length() == 0L) throw GrabError(R.string.err_storage)
    }

    fun stopReading() { YoutubeDL.destroyProcessById("inspect") }
    fun stopDownload(id: Long) { YoutubeDL.destroyProcessById(process(id)) }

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
        return File(into, "$safe~~$n.$ext")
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
            listOf("not a bot", "no formats shared", "needs to be reloaded", "requested format is not available", "http error 403", "http error 429").any { it in m } -> R.string.err_video
            listOf("private", "members-only", "confirm your age", "log in", "login", "sign in", "cookies", "registered users").any { it in m } -> R.string.err_private
            listOf("unsupported url", "no video", "is not a valid url").any { it in m } -> R.string.err_unsupported
            "no space left" in m -> R.string.err_storage
            listOf("resolve host", "failed to resolve", "name resolution", "no address associated", "network is unreachable", "timed out").any { it in m } -> R.string.err_network
            else -> R.string.err_generic
        }
    }
}
