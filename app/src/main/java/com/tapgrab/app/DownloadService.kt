package com.tapgrab.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.launch
import java.io.File

/** Keeps downloading when the person leaves the app. */
class DownloadService : Service() {
    override fun onBind(i: Intent?) = null
    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("dl", getString(R.string.downloading), NotificationManager.IMPORTANCE_LOW))
        startForeground(1, note(getString(R.string.downloading), 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val media = pending
        pending = null
        if (media == null || i == null) { stopSelf(id); return START_NOT_STICKY }
        val kind = Kind.valueOf(i.getStringExtra("kind")!!)
        cancelled = false
        Engine.state.value = State.Downloading(0)
        Engine.scope.launch {
            val dir = File(cacheDir, "job").apply { deleteRecursively(); mkdirs() }
            val result = try {
                val step = { p: Int ->
                    if (!cancelled) {
                        Engine.state.value = if (p >= 100) State.Saving else State.Downloading(p)
                        notify(1, note(media.title, p))
                    }
                }
                val files = if (kind == Kind.IMAGE) Engine.images(media.images, media.title, dir, step)
                    else Engine.download(this@DownloadService, media.url, kind, i.getIntExtra("w", 0), i.getIntExtra("h", 0), dir, step)
                if (cancelled) State.Idle
                else if (files.isEmpty()) State.Failed(R.string.err_generic)
                else {
                    Engine.state.value = State.Saving
                    State.Done(kind, files.map { Store.save(this@DownloadService, it, kind) }.first())
                }
            } catch (e: YoutubeDL.CanceledException) { State.Idle }
            catch (e: Exception) { if (cancelled) State.Idle else State.Failed(Engine.explain(e)) }
            dir.deleteRecursively()
            Engine.state.value = result
            stopForeground(STOP_FOREGROUND_REMOVE)
            if (result is State.Done) notify(2, note(getString(R.string.saved_to, Store.path(kind)), -1))
            if (result is State.Failed) notify(2, note(getString(result.message), -1))
            stopSelf(id)
        }
        return START_NOT_STICKY
    }

    /** Android 15 stops very long background transfers; end cleanly instead of crashing. */
    override fun onTimeout(startId: Int, type: Int) { cancel(); stopSelf() }

    private fun notify(id: Int, n: Notification) = getSystemService(NotificationManager::class.java).notify(id, n)

    private fun note(text: String, percent: Int): Notification = Notification.Builder(this, "dl")
        .setSmallIcon(if (percent in 0..99) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_download_done)
        .setContentTitle("TapGrab").setContentText(text).setOnlyAlertOnce(true).setOngoing(percent >= 0).setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .apply { if (percent >= 0) setProgress(100, percent, percent == 0 || percent >= 100) }.build()

    companion object {
        @Volatile private var cancelled = false
        @Volatile private var pending: Media? = null
        fun start(c: Context, m: Media, kind: Kind, w: Int, h: Int) {
            pending = m
            c.startForegroundService(Intent(c, DownloadService::class.java).putExtra("kind", kind.name).putExtra("w", w).putExtra("h", h))
        }
        fun cancel() { cancelled = true; Engine.cancel() }
    }
}
