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

/** One download. [at] is the chosen start time, or 0 for as soon as possible. */
data class Job(
    val id: Long, val media: Media, val choice: Choice, val at: Long = 0, val step: Step = Step.WAITING,
    val percent: Int = 0, val error: Int = 0, val uri: Uri? = null, val place: String = "",
) {
    enum class Step { WAITING, RUNNING, DONE, FAILED }
    val open get() = step == Step.WAITING || step == Step.RUNNING
}

/** All downloads in order. Unfinished ones survive closing the app and restarting the phone. */
object Queue {
    val jobs = MutableStateFlow<List<Job>>(emptyList())
    private var nextId = System.currentTimeMillis()

    val running get() = jobs.value.firstOrNull { it.step == Job.Step.RUNNING }
    fun due(now: Long = System.currentTimeMillis()) = jobs.value.firstOrNull { it.step == Job.Step.WAITING && it.at <= now }

    fun load(c: Context) {
        val saved = runCatching { JSONArray(Prefs.of(c).getString("queue", "[]")).let { a -> (0 until a.length()).map { read(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
        jobs.value = saved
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

    fun remove(c: Context, id: Long) {
        if (running?.id == id) DownloadService.cancel() else { jobs.update { l -> l.filter { it.id != id } }; save(c); Alarms.set(c) }
    }
    fun drop(c: Context, id: Long) { jobs.update { l -> l.filter { it.id != id } }; save(c) }

    fun retry(c: Context, id: Long) {
        change(c, id) { it.copy(step = Job.Step.WAITING, error = 0, percent = 0, at = 0, media = it.media.copy(info = null)) }
        DownloadService.start(c)
    }

    private fun save(c: Context) = Prefs.put(c, "queue", JSONArray(jobs.value.filter { it.step != Job.Step.DONE }.map(::write)).toString())

    fun write(j: Job): JSONObject = JSONObject().put("id", j.id).put("at", j.at).put("failed", j.error)
        .put("url", j.media.url).put("title", j.media.title).put("referer", j.media.referer.orEmpty())
        .put("images", JSONArray(if (j.choice.kind == Kind.IMAGE) j.media.images.map { l -> JSONArray(l.map { it.url }) } else emptyList<JSONArray>()))
        .put("kind", j.choice.kind.name).put("w", j.choice.width).put("h", j.choice.height).put("format", j.choice.format).put("kbps", j.choice.kbps)
        .put("smallest", j.choice.smallest).put("from", j.choice.from).put("cap", j.choice.cap).put("start", j.choice.start).put("end", j.choice.end).put("sub", j.choice.sub)

    fun read(o: JSONObject): Job {
        fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
        val images = o.getJSONArray("images").let { a -> (0 until a.length()).map { strings(a.getJSONArray(it)).map { u -> Pic(u) } } }
        val error = o.optInt("failed")
        return Job(o.getLong("id"), Media(o.getString("url"), o.getString("title"), images = images, referer = o.getString("referer").ifEmpty { null }),
            Choice(Kind.valueOf(o.getString("kind")), o.getInt("w"), o.getInt("h"), o.getString("format"), o.getInt("kbps"), o.getBoolean("smallest"), o.getInt("from"), o.getInt("cap"), o.getInt("start"), o.getInt("end"), o.getString("sub")),
            o.getLong("at"), if (error != 0) Job.Step.FAILED else Job.Step.WAITING, error = if (error != 0) R.string.err_generic else 0)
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
        if (i.action == null) DownloadService.start(c)
        Alarms.set(c)
    }
}
