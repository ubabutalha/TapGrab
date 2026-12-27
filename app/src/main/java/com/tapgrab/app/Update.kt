package com.tapgrab.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.widget.ProgressBar
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Looks at the official GitHub page for a newer release and offers to install it. */
object Update {
    private const val LATEST = "https://api.github.com/repos/ubabutalha/TapGrab/releases/latest"
    private const val PAUSE = 6 * 3600 * 1000L

    class Release(val version: String, val apk: String)

    fun newer(found: String, mine: String): Boolean {
        fun parts(s: String) = Regex("""\d+""").findAll(s).map { it.value.toIntOrNull() ?: 0 }.toList()
        val a = parts(found); val b = parts(mine)
        for (i in 0 until maxOf(a.size, b.size)) { val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }; if (x != y) return x > y }
        return false
    }

    /** Picks the file made for this phone type. */
    fun parse(json: JSONObject, arm64: Boolean): Release? {
        val assets = json.optJSONArray("assets") ?: return null
        val apks = (0 until assets.length()).map { assets.getJSONObject(it) }.filter { it.optString("name").endsWith(".apk") }
        val apk = apks.firstOrNull { ("old" in it.optString("name").lowercase()) != arm64 } ?: return null
        val url = apk.optString("browser_download_url").takeIf { it.startsWith("https://github.com/ubabutalha/TapGrab/", true) } ?: return null
        return Release(json.optString("tag_name").trimStart('v', 'V'), url)
    }

    /** Null means there is no release yet. */
    private fun latest(): Release? = (URL(LATEST).openConnection() as HttpURLConnection).run {
        connectTimeout = 10000; readTimeout = 10000
        setRequestProperty("Accept", "application/vnd.github+json")
        if (responseCode == 404) null else parse(JSONObject(inputStream.use { String(it.readBytes()) }), "arm64-v8a" in Build.SUPPORTED_ABIS)
    }

    fun checkQuietly(a: Activity, scope: CoroutineScope) {
        val prefs = Prefs.of(a)
        if (System.currentTimeMillis() - prefs.getLong("checked", 0) < PAUSE) return
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { latest() }.getOrNull() } ?: return@launch
            prefs.edit().putLong("checked", System.currentTimeMillis()).apply()
            if (newer(r.version, About.version(a))) offer(a, scope, r)
        }
    }

    /** The button in Settings: a newer version downloads right away and opens the installer. */
    fun checkNow(a: Activity, scope: CoroutineScope) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { latest() } }
            val found = r.getOrNull()
            if (r.isFailure) a.toast(R.string.err_network)
            else if (found != null && newer(found.version, About.version(a))) install(a, scope, found)
            else a.toast(R.string.latest)
        }
    }

    private fun offer(a: Activity, scope: CoroutineScope, r: Release) {
        if (a.isFinishing) return
        AlertDialog.Builder(a).setTitle(R.string.update_new).setMessage("TapGrab ${r.version}")
            .setNegativeButton(R.string.later, null).setPositiveButton(R.string.update_now) { _, _ -> install(a, scope, r) }.show()
    }

    private fun install(a: Activity, scope: CoroutineScope, r: Release) {
        Net.problem(a)?.let { a.toast(it); return }
        val bar = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; setPadding(a.dp(24), a.dp(16), a.dp(24), a.dp(8)) }
        var job: kotlinx.coroutines.Job? = null
        val dialog = AlertDialog.Builder(a).setTitle(R.string.downloading).setView(bar).setCancelable(false).setNegativeButton(R.string.cancel) { _, _ -> job?.cancel() }.show()
        job = scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) { fetch(a, r.apk) { p -> bar.post { bar.progress = p } } }
                // Android itself refuses the file unless it carries the same signing key as this app.
                val uri = FileProvider.getUriForFile(a, "${a.packageName}.files", apk)
                a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { a.toast(Engine.explain(e)) }
            finally { runCatching { dialog.dismiss() } }
        }
    }

    private suspend fun fetch(a: Activity, url: String, progress: (Int) -> Unit): File {
        val dir = File(a.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "TapGrab.apk")
        (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 15000; readTimeout = 30000
            val total = contentLengthLong
            inputStream.use { i -> out.outputStream().use { o ->
                val buf = ByteArray(1 shl 16); var done = 0L; var shown = -1
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = i.read(buf); if (n < 0) break
                    o.write(buf, 0, n); done += n
                    if (total > 0) (done * 100 / total).toInt().let { if (it != shown) { shown = it; progress(it) } }
                }
            } }
        }
        if (a.packageManager.getPackageArchiveInfo(out.path, 0)?.packageName != a.packageName) throw GrabError(R.string.err_generic)
        return out
    }
}
