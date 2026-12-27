package com.tapgrab.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.launch
import java.io.File

/** Keeps downloading when the person leaves the app. */
class DownloadService : Service() {
    override fun onBind(i: Intent?) = null
    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "cancel") { cancel(); return START_NOT_STICKY }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("dl", getString(R.string.downloading), NotificationManager.IMPORTANCE_LOW))
        val (media, choice) = pending ?: (null to null)
        startForeground(1, working(media?.title ?: "TapGrab", 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        pending = null
        if (media == null || choice == null) { stopSelf(id); return START_NOT_STICKY }
        cancelled = false
        blocked = null
        Engine.state.value = State.Downloading(0)
        // Stops if the phone moves to a network the person did not allow, such as Wi-Fi to mobile data.
        val watch = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
                Net.problem(this@DownloadService, caps)?.let { blocked = it; cancel() }
            }
        }
        val net = Net.manager(this)
        runCatching { net.registerDefaultNetworkCallback(watch) }
        Engine.scope.launch {
            val dir = File(cacheDir, "job").apply { deleteRecursively(); mkdirs() }
            var lastNote = 0L
            val step = { p: Int ->
                if (!cancelled) {
                    Engine.state.value = if (p >= 100) State.Saving else State.Downloading(p)
                    // Android drops notifications that change too often.
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastNote > 400 || p >= 100) { lastNote = now; notify(1, working(media.title, p)) }
                }
            }
            val result = try {
                val files = if (choice.kind == Kind.IMAGE) Engine.images(media, choice, dir, step) else Engine.download(this@DownloadService, media, choice, dir, step)
                if (cancelled) ended()
                else if (files.isEmpty()) State.Failed(R.string.err_generic, media.url)
                else {
                    Engine.state.value = State.Saving
                    val (uri, place) = files.map { Store.save(this@DownloadService, it, choice.kind) }.first()
                    State.Done(choice.kind, uri, place)
                }
            } catch (e: YoutubeDL.CanceledException) { ended() }
            catch (e: Throwable) { if (cancelled) ended() else State.Failed(if (e is OutOfMemoryError) R.string.err_storage else Engine.explain(e), media.url) }
            runCatching { net.unregisterNetworkCallback(watch) }
            dir.deleteRecursively()
            Engine.state.value = result
            stopForeground(STOP_FOREGROUND_REMOVE)
            if (result is State.Done) notify(2, finished(media.title, getString(R.string.saved_to, result.place)))
            if (result is State.Failed) notify(2, finished(media.title, getString(result.message)))
            stopSelf(id)
        }
        return START_NOT_STICKY
    }

    private fun ended(): State = blocked?.let { State.Failed(it) } ?: State.Idle

    /** Android 15 stops very long background transfers; end cleanly instead of crashing. */
    override fun onTimeout(startId: Int, type: Int) { cancel(); stopSelf() }

    private fun notify(id: Int, n: Notification) = getSystemService(NotificationManager::class.java).notify(id, n)
    private fun note(title: String, text: String) = Notification.Builder(this, "dl").setContentTitle(title).setContentText(text).setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))

    fun working(title: String, percent: Int): Notification = note(title, if (percent >= 100) getString(R.string.saving) else "$percent% · ${getString(R.string.downloading)}")
        .setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).setProgress(100, percent, percent >= 100)
        .addAction(Notification.Action.Builder(null, getString(R.string.cancel),
            PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction("cancel"), PendingIntent.FLAG_IMMUTABLE)).build())
        .build()

    private fun finished(title: String, text: String): Notification = note(title, text).setSmallIcon(android.R.drawable.stat_sys_download_done).setAutoCancel(true).build()

    companion object {
        @Volatile private var cancelled = false
        @Volatile private var blocked: Int? = null
        @Volatile private var pending: Pair<Media, Choice>? = null
        fun start(c: Context, m: Media, ch: Choice) {
            pending = m to ch
            c.startForegroundService(Intent(c, DownloadService::class.java))
        }
        fun cancel() { cancelled = true; Engine.cancel() }
    }
}
