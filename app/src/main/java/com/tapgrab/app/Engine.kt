package com.tapgrab.app

import android.content.Context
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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class GrabError(val textId: Int) : Exception()

sealed interface State {
    data object Idle : State
    data class Reading(val firstTime: Boolean) : State
    data class Downloading(val percent: Int) : State
    data object Saving : State
    data class Done(val kind: Kind, val uri: android.net.Uri) : State
    data class Failed(val message: Int) : State
}

object Engine {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val state = MutableStateFlow<State>(State.Idle)
    private val setup = Mutex()
    private var ready = false
    private const val DAY = 24 * 3600 * 1000L
    private fun prefs(c: Context) = c.getSharedPreferences("engine", Context.MODE_PRIVATE)

    fun isFirstTime(c: Context) = prefs(c).getLong("updated", 0) == 0L

    fun warmUp(c: Context) { scope.launch { runCatching { prepare(c) } } }

    /** Unpacks the engine, and refreshes it daily because sites change often. */
    private suspend fun prepare(c: Context, forceUpdate: Boolean = false) = setup.withLock {
        if (!ready) {
            YoutubeDL.init(c.applicationContext)
            FFmpeg.init(c.applicationContext)
            ready = true
        }
        val last = prefs(c).getLong("updated", 0)
        val age = System.currentTimeMillis() - last
        if (age > DAY || (forceUpdate && age > 600_000)) {
            runCatching { YoutubeDL.updateYoutubeDL(c.applicationContext, YoutubeDL.UpdateChannel.STABLE) }
                .onSuccess { prefs(c).edit().putLong("updated", System.currentTimeMillis()).apply() }
        }
    }

    suspend fun inspect(c: Context, url: String): Media {
        prepare(c)
        // A link straight to a picture needs no engine.
        if (Regex("""\.(jpe?g|png|webp|gif)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url))
            return Media(url, url.substringBefore('?').substringAfterLast('/').substringBeforeLast('.'), emptyList(), false, false, listOf(listOf(url)))
        return try {
            try { ask(url) } catch (e: Exception) {
                if (e is YoutubeDL.CanceledException || e is InterruptedException) throw e
                prepare(c, forceUpdate = true)
                ask(url)
            }
        } catch (e: Exception) {
            if (e is YoutubeDL.CanceledException || e is InterruptedException) throw e
            val pictures = runCatching { Plan.pageImages(fetchText(url)) }.getOrDefault(emptyList())
            if (pictures.isEmpty()) throw GrabError(explain(e))
            Media(url, "Photo", emptyList(), false, false, listOf(pictures))
        }
    }

    private fun ask(url: String): Media {
        val r = YoutubeDLRequest(url)
        r.addOption("-J").addOption("--no-playlist").addOption("--ignore-no-formats-error")
        r.addOption("--playlist-items", "1:10").addOption("--socket-timeout", "20")
        val media = Plan.read(url, JSONObject(YoutubeDL.execute(r, "inspect").out.trim().lines().last { it.startsWith("{") }))
        if (!media.hasVideo && !media.hasAudio && media.images.isEmpty()) throw GrabError(R.string.err_unsupported)
        return media
    }

    fun download(c: Context, url: String, kind: Kind, w: Int, h: Int, into: File, progress: (Int) -> Unit): List<File> {
        val r = YoutubeDLRequest(url)
        r.addOption("--no-playlist").addOption("--no-mtime").addOption("--windows-filenames")
        r.addOption("--playlist-items", "1:10").addOption("--socket-timeout", "20").addOption("--retries", "10")
        r.addOption("--concurrent-fragments", "4")
        r.addOption("-o", "${into.absolutePath}/%(title).80B [%(id).20B].%(ext)s")
        if (kind == Kind.MUSIC) {
            // Keeps the original sound; "best" only unwraps it, it does not compress it again.
            r.addOption("-f", "ba[ext=m4a]/ba/b").addOption("-x").addOption("--audio-format", "best")
        } else {
            r.addOption("-f", Plan.videoFormat(w, h)).addOption("-S", Plan.SORT)
            r.addOption("--merge-output-format", "mp4")
        }
        var shown = 0
        YoutubeDL.execute(r, "download") { p, _, _ ->
            val now = p.toInt().coerceIn(0, 100)
            if (now > shown) { shown = now; progress(now) }
        }
        return into.listFiles()?.filter { it.isFile && it.length() > 0 && !it.name.endsWith(".part") }.orEmpty()
    }

    fun images(groups: List<List<String>>, title: String, into: File, progress: (Int) -> Unit): List<File> {
        val files = mutableListOf<File>()
        groups.forEachIndexed { i, options ->
            for (u in options) {
                val f = runCatching { fetchImage(u, into, title, i + 1) }.getOrNull() ?: continue
                files += f; break
            }
            progress((i + 1) * 100 / groups.size)
        }
        return files
    }

    fun cancel() { YoutubeDL.destroyProcessById("inspect"); YoutubeDL.destroyProcessById("download") }

    private fun open(url: String) = (URL(url.replaceFirst("http://", "https://")).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000; readTimeout = 20000
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36")
    }

    private fun fetchText(url: String): String = open(url).run {
        inputStream.use { s -> String(s.readNBytesCompat(2_000_000)) }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384)
        while (out.size() < limit) { val n = read(buf); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    private fun fetchImage(url: String, into: File, title: String, n: Int): File? = open(url).run {
        val type = contentType?.substringBefore(';')?.trim().orEmpty()
        if (responseCode != 200 || !type.startsWith("image/")) return null
        val ext = when (type) { "image/jpeg" -> "jpg"; "image/svg+xml" -> return null; else -> type.substringAfter('/') }
        val safe = title.replace(Regex("""[\\/:*?"<>|\n\r]"""), " ").trim().take(60).ifEmpty { "Photo" }
        File(into, "$safe $n.$ext").also { f -> inputStream.use { i -> f.outputStream().use { i.copyTo(it) } } }
    }

    fun explain(e: Throwable): Int {
        if (e is GrabError) return e.textId
        val m = e.message.orEmpty().lowercase()
        return when {
            listOf("private", "log in", "login", "sign in", "cookies", "registered users").any { it in m } -> R.string.err_private
            listOf("unsupported url", "no video", "is not a valid url").any { it in m } -> R.string.err_unsupported
            listOf("no space left").any { it in m } -> R.string.err_storage
            listOf("resolve host", "failed to resolve", "name resolution", "no address associated", "network is unreachable", "timed out").any { it in m } -> R.string.err_network
            else -> R.string.err_generic
        }
    }
}
