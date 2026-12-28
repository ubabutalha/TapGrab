package com.tapgrab.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One download. [at] is the chosen start time, or 0 for as soon as possible.
 * A paused download has a text in [why] when the app paused it itself and will go on by itself;
 * 0 means the person paused it. [force] is set when the person resumed it in spite of a low battery.
 */
data class Job(
    val id: Long, val media: Media, val choice: Choice, val at: Long = 0, val step: Step = Step.WAITING,
    val percent: Int = 0, val error: Int = 0, val uri: Uri? = null, val place: String = "", val why: Int = 0, val force: Boolean = false,
) {
    enum class Step { WAITING, RUNNING, PAUSED, DONE, FAILED }
    val open get() = step == Step.WAITING || step == Step.RUNNING || step == Step.PAUSED
    /** May start now, as far as its own time and state go. */
    fun ready(now: Long) = (step == Step.WAITING && at <= now) || (step == Step.PAUSED && why != 0)
}

/** All downloads in order. Unfinished ones survive closing the app and restarting the phone. */
object Queue {
    val jobs = MutableStateFlow<List<Job>>(emptyList())
    private var nextId = System.currentTimeMillis()

    val running get() = jobs.value.filter { it.step == Job.Step.RUNNING }
    fun ready(now: Long = System.currentTimeMillis()) = jobs.value.filter { it.ready(now) }

    /** Half-finished files stay here, so a download can go on where it stopped. */
    fun folder(c: Context, id: Long) = File(c.noBackupFilesDir, "jobs/$id")

    fun load(c: Context) {
        val saved = runCatching { JSONArray(Prefs.of(c).getString("queue", "[]")).let { a -> (0 until a.length()).map { read(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
        jobs.value = saved
        val known = saved.map { it.id.toString() }
        File(c.noBackupFilesDir, "jobs").listFiles()?.filter { it.name !in known }?.forEach { it.deleteRecursively() }
    }

    @Synchronized fun add(c: Context, media: Media, choice: Choice, at: Long = 0) {
        jobs.update { it + Job(nextId++, media, choice, at) }
        save(c)
        if (at > 0) Alarms.set(c) else DownloadService.start(c)
    }

    fun change(c: Context, id: Long, edit: (Job) -> Job) {
        jobs.update { l -> l.map { if (it.id == id) edit(it) else it } }
        save(c)
    }

    /** Progress changes many times a second, so it is not written to storage. */
    fun progress(id: Long, percent: Int) = jobs.update { l -> l.map { if (it.id == id) it.copy(percent = percent) else it } }

    fun pause(c: Context, id: Long) {
        if (running.any { it.id == id }) DownloadService.stop(id, DownloadService.Stop.Pause(0))
        else change(c, id) { it.copy(step = Job.Step.PAUSED, why = 0) }
    }

    fun resume(c: Context, id: Long) {
        change(c, id) { it.copy(step = Job.Step.WAITING, why = 0, at = 0, error = 0, force = true) }
        DownloadService.start(c)
    }

    fun remove(c: Context, id: Long) { if (running.any { it.id == id }) DownloadService.stop(id, DownloadService.Stop.Cancel) else { drop(c, id); Alarms.set(c) } }
    fun drop(c: Context, id: Long) { jobs.update { l -> l.filter { it.id != id } }; save(c); folder(c, id).deleteRecursively() }

    private fun save(c: Context) = Prefs.put(c, "queue", JSONArray(jobs.value.filter { it.step != Job.Step.DONE }.map(::write)).toString())

    fun write(j: Job): JSONObject = JSONObject().put("id", j.id).put("at", j.at).put("failed", j.error != 0)
        .put("paused", j.step == Job.Step.PAUSED).put("auto", j.why != 0).put("force", j.force).put("percent", j.percent)
        .put("url", j.media.url).put("title", j.media.title).put("referer", j.media.referer.orEmpty())
        .put("images", JSONArray(if (j.choice.kind == Kind.IMAGE) j.media.images.map { l -> JSONArray(l.map { it.url }) } else emptyList<JSONArray>()))
        .put("kind", j.choice.kind.name).put("w", j.choice.width).put("h", j.choice.height).put("format", j.choice.format).put("kbps", j.choice.kbps)
        .put("smallest", j.choice.smallest).put("from", j.choice.from).put("cap", j.choice.cap).put("start", j.choice.start).put("end", j.choice.end).put("sub", j.choice.sub)

    fun read(o: JSONObject): Job {
        fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
        val images = o.getJSONArray("images").let { a -> (0 until a.length()).map { strings(a.getJSONArray(it)).map { u -> Pic(u) } } }
        // Version 1.2 stored a number here.
        val failed = o.opt("failed").let { it == true || (it is Int && it != 0) }
        val paused = o.optBoolean("paused")
        return Job(o.getLong("id"), Media(o.getString("url"), o.getString("title"), images = images, referer = o.getString("referer").ifEmpty { null }),
            Choice(Kind.valueOf(o.getString("kind")), o.getInt("w"), o.getInt("h"), o.getString("format"), o.getInt("kbps"), o.getBoolean("smallest"), o.getInt("from"), o.getInt("cap"), o.getInt("start"), o.getInt("end"), o.getString("sub")),
            o.getLong("at"), if (failed) Job.Step.FAILED else if (paused) Job.Step.PAUSED else Job.Step.WAITING, percent = o.optInt("percent"),
            error = if (failed) R.string.err_generic else 0, why = if (paused && o.optBoolean("auto")) R.string.paused else 0, force = o.optBoolean("force"))
    }
}

/** Wakes the app for downloads with a start time. */
object Alarms {
    fun set(c: Context) {
        val manager = c.getSystemService(AlarmManager::class.java)
        val wake = PendingIntent.getBroadcast(c, 5, Intent(c, AlarmReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val next = Queue.jobs.value.filter { it.step == Job.Step.WAITING && it.at > 0 }.minOfOrNull { it.at }
        if (next == null) { manager.cancel(wake); return }
        // A time that passed while the phone was off starts a minute from now.
        val at = maxOf(next, System.currentTimeMillis() + if (next < System.currentTimeMillis()) 60_000 else 0)
        if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, wake)
        else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, wake)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == null) {
            // The time has come: these no longer count when the next wake-up is planned.
            val now = System.currentTimeMillis()
            for (j in Queue.jobs.value) if (j.step == Job.Step.WAITING && j.at in 1..now) Queue.change(c, j.id) { it.copy(at = 0) }
            DownloadService.start(c)
        }
        Alarms.set(c)
    }
}
