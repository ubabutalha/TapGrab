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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Works through the queue, one download at a time, also when the person leaves the app. */
class DownloadService : Service() {
    private var active = false
    private var lastStart = 0

    override fun onBind(i: Intent?) = null
    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "cancel") { cancel(); return START_NOT_STICKY }
        lastStart = id
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("dl", getString(R.string.downloading), NotificationManager.IMPORTANCE_LOW))
        startForeground(1, working(Queue.running?.media?.title ?: Queue.due()?.media?.title ?: "TapGrab", 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (!active) { active = true; Engine.scope.launch { work() } }
        return START_NOT_STICKY
    }

    private suspend fun work() {
        while (true) {
            // Deciding to stop and starting again both happen on the main thread, so no download is missed.
            val job = withContext(Dispatchers.Main) {
                Queue.due() ?: run { active = false; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(lastStart); null }
            } ?: return
            one(job)
        }
    }

    private suspend fun one(job: Job) {
        cancelled = false
        blocked = null
        Engine.notice.value = null
        Queue.change(this, job.id) { it.copy(step = Job.Step.RUNNING, percent = 0) }
        // Stops if the phone moves to a network the person did not allow, such as Wi-Fi to mobile data.
        val watch = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
                Net.problem(this@DownloadService, caps)?.let { blocked = it; cancel() }
            }
        }
        val net = Net.manager(this)
        val dir = File(cacheDir, "job").apply { deleteRecursively(); mkdirs() }
        var lastNote = 0L
        val step = { p: Int ->
            if (!cancelled) {
                Queue.progress(job.id, p)
                // Android drops notifications that change too often.
                val now = SystemClock.elapsedRealtime()
                if (now - lastNote > 400 || p >= 100) { lastNote = now; notify(1, working(job.media.title, p)) }
            }
        }
        notify(1, working(job.media.title, 0))
        val end: Job? = try {
            Net.problem(this)?.let { throw GrabError(it) }
            runCatching { net.registerDefaultNetworkCallback(watch) }
            val files = if (job.choice.kind == Kind.IMAGE) Engine.images(job.media, job.choice, dir, step) else Engine.download(this, job.media, job.choice, dir, step)
            if (cancelled) stopped(job)
            else if (files.isEmpty()) job.copy(step = Job.Step.FAILED, error = R.string.err_generic)
            else {
                Queue.progress(job.id, 100)
                val (uri, place) = files.map { Store.save(this, it, job.choice.kind) }.first()
                job.copy(step = Job.Step.DONE, percent = 100, uri = uri, place = place)
            }
        } catch (e: YoutubeDL.CanceledException) { stopped(job) }
        catch (e: Throwable) { if (cancelled) stopped(job) else job.copy(step = Job.Step.FAILED, error = if (e is OutOfMemoryError) R.string.err_storage else Engine.explain(e)) }
        runCatching { net.unregisterNetworkCallback(watch) }
        dir.deleteRecursively()
        if (end == null) Queue.drop(this, job.id) else Queue.change(this, job.id) { end }
        val note = (job.id % 100_000).toInt() + 10
        if (end?.step == Job.Step.DONE) { Engine.notice.value = Notice.Done(job.choice.kind, end.uri!!, end.place); notify(note, finished(job.media.title, getString(R.string.saved_to, end.place))) }
        if (end?.step == Job.Step.FAILED) { Engine.notice.value = Notice.Failed(end.error, job.media.url); notify(note, finished(job.media.title, getString(end.error))) }
    }

    /** Null when the person cancelled; a failure they can retry when the network was not allowed. */
    private fun stopped(job: Job) = blocked?.let { job.copy(step = Job.Step.FAILED, error = it) }

    /** Android 15 stops very long background transfers; end cleanly instead of crashing. */
    override fun onTimeout(startId: Int, type: Int) { cancel(); stopSelf() }

    private fun notify(id: Int, n: Notification) = getSystemService(NotificationManager::class.java).notify(id, n)
    private fun note(title: String, text: String) = Notification.Builder(this, "dl").setContentTitle(title).setContentText(text).setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))

    /** [percent] is -1 when it cannot be known. */
    fun working(title: String, percent: Int): Notification {
        val waiting = Queue.jobs.value.count { it.step == Job.Step.WAITING && it.at <= System.currentTimeMillis() }
        val text = when { percent >= 100 -> getString(R.string.saving); percent < 0 -> getString(R.string.downloading); else -> "$percent% · ${getString(R.string.downloading)}" }
        return note(title, if (waiting > 0) "$text · ${getString(R.string.n_waiting, waiting)}" else text)
            .setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).setProgress(100, maxOf(percent, 0), percent !in 0..99)
            .addAction(Notification.Action.Builder(null, getString(R.string.cancel),
                PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction("cancel"), PendingIntent.FLAG_IMMUTABLE)).build())
            .build()
    }

    private fun finished(title: String, text: String): Notification = note(title, text).setSmallIcon(android.R.drawable.stat_sys_download_done).setAutoCancel(true).build()

    companion object {
        @Volatile private var cancelled = false
        @Volatile private var blocked: Int? = null
        /** Android may refuse a start from the background; the queue then waits for the next opening. */
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, DownloadService::class.java)) } }
        fun cancel() { cancelled = true; Engine.stopDownload() }
    }
}
