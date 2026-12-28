package com.tapgrab.app

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Works through the queue, one to five downloads side by side, also when the person leaves the app.
 * All decisions happen on the main thread; only the downloads themselves run elsewhere.
 */
class DownloadService : Service() {
    sealed interface Stop { data object Cancel : Stop; class Pause(val why: Int) : Stop }

    private val main = MainScope()
    private val active = mutableSetOf<Long>()
    private var check: kotlinx.coroutines.Job? = null
    private var patience: kotlinx.coroutines.Job? = null
    private var lastNote = 0L
    private var lastBytes = -1L

    override fun onBind(i: Intent?) = null
    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) = reviewSoon()
        override fun onLost(n: Network) = reviewSoon()
    }
    private val battery = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = reviewSoon() }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("dl", getString(R.string.downloading), NotificationManager.IMPORTANCE_LOW))
        runCatching { Net.manager(this).registerDefaultNetworkCallback(network) }
        registerReceiver(battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        lastBytes = received()
    }

    override fun onDestroy() {
        runCatching { Net.manager(this).unregisterNetworkCallback(network) }
        runCatching { unregisterReceiver(battery) }
        main.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            "cancel" -> { Queue.running.singleOrNull()?.let { stop(it.id, Stop.Cancel) }; return START_NOT_STICKY }
            "pause" -> { Queue.running.forEach { stop(it.id, Stop.Pause(0)) }; return START_NOT_STICKY }
        }
        startForeground(1, state(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        fill()
        return START_NOT_STICKY
    }

    /** Networks change in bursts, so wait for things to settle. */
    private fun reviewSoon() { main.launch { check?.cancel(); check = main.launch { delay(1500); review() } } }

    private fun review() {
        for (j in Queue.running) Guard.problem(this, j.force)?.let { stop(j.id, Stop.Pause(it)) }
        fill()
    }

    /** Starts as many downloads as allowed, or ends the service when there is nothing left to do or wait for. */
    private fun fill() {
        for (j in Queue.ready()) {
            if (j.id in active) continue
            val problem = Guard.problem(this, j.force)
            if (problem != null) { if (j.step != Job.Step.PAUSED || j.why != problem) Queue.change(this, j.id) { it.copy(step = Job.Step.PAUSED, why = problem, at = 0) }; continue }
            if (active.size >= Prefs.parallel(this)) break
            active += j.id
            wanted.remove(j.id)
            Engine.notice.value = null
            Queue.change(this, j.id) { it.copy(step = Job.Step.RUNNING, why = 0, at = 0) }
            main.launch { one(j); active -= j.id; count(); fill() }
        }
        if (active.isNotEmpty()) { patience?.cancel(); patience = null; notify(1, state()); return }
        if (Queue.jobs.value.none { it.step == Job.Step.PAUSED && it.why != 0 }) { finish(); return }
        // Wait for the network or the charger, but not for ever.
        notify(1, state())
        if (patience == null) patience = main.launch { delay(3 * 3600 * 1000L); finish() }
    }

    private fun finish() { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }

    private suspend fun one(job: Job) {
        val dir = Queue.folder(this, job.id).apply { mkdirs() }
        val go = { !wanted.containsKey(job.id) }
        val step = { p: Int ->
            if (go()) {
                Queue.progress(job.id, p)
                // Android drops notifications that change too often.
                val now = SystemClock.elapsedRealtime()
                if (now - lastNote > 400 || p >= 100) { lastNote = now; notify(1, state()) }
            }
        }
        val end: Job? = withContext(Dispatchers.IO) {
            try {
                val files = if (job.choice.kind == Kind.IMAGE) Engine.images(job.media, job.choice, dir, go, step) else Engine.download(this@DownloadService, job.id, job.media, job.choice, dir, go, step)
                if (files.isEmpty()) job.copy(step = Job.Step.FAILED, error = R.string.err_generic)
                else {
                    Queue.progress(job.id, 100)
                    val saved = files.map { f -> Plan.finalName(f.name).let { n -> Triple(n, f.length(), Store.save(this@DownloadService, f, job.choice.kind, n)) } }
                    for ((name, size, spot) in saved) if (!name.endsWith(".srt")) Log.add(this@DownloadService, job.media, name, spot.first, job.choice.kind, size)
                    job.copy(step = Job.Step.DONE, percent = 100, uri = saved[0].third.first, place = saved[0].third.second)
                }
            } catch (e: Throwable) {
                when (val stop = wanted[job.id]) {
                    Stop.Cancel -> null
                    is Stop.Pause -> paused(job, stop.why)
                    // Failing because the network went away is a pause, not a failure.
                    null -> Guard.problem(this@DownloadService, job.force)?.let { paused(job, it) }
                        ?: job.copy(step = Job.Step.FAILED, error = if (e is OutOfMemoryError) R.string.err_storage else if (e is YoutubeDL.CanceledException) R.string.err_generic else Engine.explain(e))
                }
            }
        }
        wanted.remove(job.id)
        if (end == null) { Queue.drop(this, job.id); return }
        Queue.change(this, job.id) { end }
        val note = (job.id % 100_000).toInt() + 10
        if (end.step == Job.Step.DONE) {
            dir.deleteRecursively()
            Engine.notice.value = Notice.Done(end.uri!!, end.place)
            // Tapping it opens the file itself.
            val open = Intent(Intent.ACTION_VIEW).setDataAndType(end.uri, contentResolver.getType(end.uri) ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            notify(note, finished(job.media.title, getString(R.string.saved_to, end.place), open))
        }
        if (end.step == Job.Step.FAILED) { Engine.notice.value = Notice.Failed(end.error, job.media.url); notify(note, finished(job.media.title, getString(end.error), home())) }
    }

    private fun paused(job: Job, why: Int) = job.copy(step = Job.Step.PAUSED, why = why, percent = Queue.jobs.value.firstOrNull { it.id == job.id }?.percent ?: 0)

    /** Android counts what this app receives, including the download engine. */
    private fun received() = TrafficStats.getUidRxBytes(Process.myUid())
    private fun count() {
        val now = received()
        val more = now - lastBytes
        if (lastBytes >= 0 && more > 0) Engine.scope.launch { Log.traffic(this@DownloadService, more) }
        lastBytes = now
    }

    /** Android 15 stops very long background transfers; pause cleanly instead of crashing. */
    override fun onTimeout(startId: Int, type: Int) { Queue.running.forEach { stop(it.id, Stop.Pause(R.string.paused)) }; stopSelf() }

    // ---------- Notifications ----------

    private fun notify(id: Int, n: Notification) = getSystemService(NotificationManager::class.java).notify(id, n)
    private fun home() = Intent(this, MainActivity::class.java)
    private fun note(title: String, text: String, tap: Intent, code: Int = 0) = Notification.Builder(this, "dl").setContentTitle(title).setContentText(text).setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(this, code, tap, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    private fun button(text: Int, action: String) = Notification.Action.Builder(null, getString(text),
        PendingIntent.getService(this, action.hashCode(), Intent(this, DownloadService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)).build()

    private fun words(percent: Int) = when { percent >= 100 -> getString(R.string.saving); percent < 0 -> getString(R.string.downloading); else -> "$percent% · ${getString(R.string.downloading)}" }

    /** The one lasting notification: what is running, or what the queue waits for. */
    fun state(): Notification {
        val run = Queue.running
        if (run.isEmpty()) {
            val held = Queue.jobs.value.firstOrNull { it.step == Job.Step.PAUSED && it.why != 0 }
            return if (held == null) note("TapGrab", getString(R.string.waiting), home()).setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).build()
            else note(held.media.title, getString(held.why), home()).setStyle(Notification.BigTextStyle().bigText(getString(held.why))).setSmallIcon(android.R.drawable.ic_media_pause).setOngoing(true).build()
        }
        val now = System.currentTimeMillis()
        val waiting = Queue.jobs.value.count { it.step == Job.Step.WAITING && it.at <= now }
        val percent = average(run)
        val text = words(percent) + if (waiting > 0) " · ${getString(R.string.n_waiting, waiting)}" else ""
        val n = note(if (run.size == 1) run[0].media.title else "TapGrab · ${run.size}", text, home())
            .setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).setProgress(100, maxOf(percent, 0), percent !in 0..99)
            .addAction(button(R.string.pause, "pause"))
        if (run.size == 1) n.addAction(button(R.string.cancel, "cancel"))
        else n.setStyle(Notification.InboxStyle().also { s -> run.forEach { s.addLine((if (it.percent in 0..99) "${it.percent}%  " else "") + it.media.title) } })
        return n.build()
    }

    private fun finished(title: String, text: String, tap: Intent): Notification =
        note(title, text, tap, title.hashCode()).setSmallIcon(android.R.drawable.stat_sys_download_done).setAutoCancel(true).build()

    companion object {
        /** Downloads that were asked to stop, and how. */
        private val wanted = ConcurrentHashMap<Long, Stop>()

        /** Android may refuse a start from the background; the queue then waits for the next opening. */
        fun start(c: Context) { runCatching { c.startForegroundService(Intent(c, DownloadService::class.java)) } }

        fun stop(id: Long, how: Stop) {
            if (wanted.putIfAbsent(id, how) != null && how is Stop.Cancel) wanted[id] = how
            Engine.scope.launch { Engine.stopDownload(id) }
        }

        /** Shared progress of several downloads; -1 when none of them can tell. */
        fun average(run: List<Job>): Int = run.filter { it.percent >= 0 }.let { if (it.isEmpty()) -1 else it.sumOf { j -> j.percent } / it.size }
    }
}
