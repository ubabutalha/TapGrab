package com.tapgrab.app

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.content.res.ColorStateList
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Running, waiting, timed, failed and just finished downloads. */
class QueueActivity : Activity() {
    private val ui = MainScope()
    private lateinit var list: LinearLayout

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onDestroy() { ui.cancel(); super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        edgeToEdge()
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(R.string.queue)))
        list = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
        page.addView(ScrollView(this).apply { addView(list) }, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
        ui.launch { Queue.jobs.collect(::draw) }
    }

    fun draw(jobs: List<Job>) {
        list.removeAllViews()
        if (jobs.isEmpty()) list.addView(label(getString(R.string.empty), 16f, R.color.muted).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, dp(200)))
        for (j in jobs.sortedBy { listOf(Job.Step.RUNNING, Job.Step.PAUSED, Job.Step.WAITING, Job.Step.FAILED, Job.Step.DONE).indexOf(it.step) }) {
            val card = row().apply { background = box(R.color.raised, 20); setPadding(dp(16), dp(12), dp(4), dp(12)) }
            card.addView(icon(j.choice.kind.icon(), R.color.coral), dp(24), dp(24))
            val words = column()
            words.addView(label(j.media.title, 15f).atStart().apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            words.addView(label(when (j.step) {
                Job.Step.RUNNING -> if (j.percent >= 100) getString(R.string.saving) else getString(R.string.downloading) + if (j.percent >= 0) " · ${j.percent}%" else ""
                Job.Step.WAITING -> if (j.at > 0) getString(R.string.starts_at, clockTime(j.at)) else getString(R.string.waiting)
                Job.Step.PAUSED -> getString(if (j.why != 0) j.why else R.string.paused) + if (j.percent > 0) " · ${j.percent}%" else ""
                Job.Step.FAILED -> getString(j.error)
                Job.Step.DONE -> getString(R.string.saved_to, j.place)
            }, 13f, R.color.muted).atStart())
            if (j.step == Job.Step.RUNNING) words.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; progress = j.percent; isIndeterminate = j.percent !in 0..99; progressTintList = ColorStateList.valueOf(getColor(R.color.coral))
            }, size(MATCH_PARENT, dp(16)))
            if (j.step == Job.Step.FAILED) words.addView(label(getString(R.string.retry), 15f, R.color.link, true).atStart().apply {
                gravity = Gravity.CENTER_VERTICAL; background = bare(); setOnClickListener { Queue.resume(this@QueueActivity, j.id) }
            }, size(WRAP_CONTENT, dp(44)))
            card.addView(words, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
            if (j.step == Job.Step.RUNNING || (j.step == Job.Step.WAITING && j.at == 0L)) card.addView(icon(R.drawable.ic_pause).apply { background = bare(); contentDescription = getString(R.string.pause); setOnClickListener { Queue.pause(this@QueueActivity, j.id) } }, dp(48), dp(48))
            if (j.step == Job.Step.PAUSED) card.addView(icon(R.drawable.ic_play).apply { background = bare(); contentDescription = getString(R.string.resume); setOnClickListener { Queue.resume(this@QueueActivity, j.id) } }, dp(48), dp(48))
            card.addView(icon(R.drawable.ic_close, R.color.muted).apply { background = bare(); contentDescription = getString(R.string.remove); setOnClickListener { Queue.remove(this@QueueActivity, j.id) } }, dp(48), dp(48))
            if (j.step == Job.Step.DONE) card.setOnClickListener { j.uri?.let { openFile(it, contentResolver.getType(it) ?: "*/*") } }
            list.addView(card, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
        }
    }
}

/** Tick the videos of a playlist and download them together. */
class PlaylistActivity : Activity() {
    private lateinit var go: TextView
    private lateinit var everything: TextView
    private val chosen = sortedSetOf<Int>()

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val found = listing ?: run { finish(); return }
        edgeToEdge()
        val page = column().apply { padForBars() }
        page.addView(titleBar(found.title).apply { ((getChildAt(1)) as TextView).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END } })
        everything = label(getString(R.string.select_all), 16f, R.color.link, true).atStart().apply { gravity = Gravity.CENTER_VERTICAL; background = bare(); setPadding(dp(24), 0, dp(24), 0) }
        page.addView(everything, size(MATCH_PARENT, dp(48)))
        chosen.addAll(found.items.indices)
        val adapter = object : BaseAdapter() {
            override fun getCount() = found.items.size
            override fun getItem(p: Int) = found.items[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, old: View?, parent: ViewGroup): View = row().apply {
                val it = found.items[p]; val on = p in chosen
                setPadding(dp(24), dp(8), dp(24), dp(8)); minimumHeight = dp(60)
                addView(tick(on), dp(28), dp(28))
                addView(label(it.title, 15f).atStart().apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(16); marginEnd = dp(12) })
                if (it.seconds > 0) addView(label(Plan.clock(it.seconds), 13f, R.color.muted))
                contentDescription = it.title; isSelected = on
            }
        }
        val list = ListView(this).apply { divider = null; this.adapter = adapter; setOnItemClickListener { _, _, p, _ -> if (!chosen.remove(p)) chosen.add(p); adapter.notifyDataSetChanged(); count() } }
        page.addView(list, size(MATCH_PARENT, 0, 1f))
        everything.setOnClickListener { if (chosen.size == found.items.size) chosen.clear() else chosen.addAll(found.items.indices); adapter.notifyDataSetChanged(); count() }
        go = label("", 17f, R.color.ink, true).apply { gravity = Gravity.CENTER; background = box(R.color.coral, 18); setOnClickListener { if (chosen.isNotEmpty()) formats(found) } }
        page.addView(go, size(MATCH_PARENT, dp(56)).apply { setMargins(dp(20), dp(10), dp(20), dp(16)) })
        setContentView(page)
        count()
    }

    private fun count() { go.text = getString(R.string.download_n, chosen.size); go.alpha = if (chosen.isEmpty()) .5f else 1f }

    /** The videos are not read yet, so these are upper limits: a smaller video is saved as it is. */
    fun formats(found: Listing, kind: Kind = Kind.VIDEO, at: Long = 0) {
        val body = column().apply { setPadding(dp(20), dp(22), dp(20), dp(24)) }
        val dialog = sheet(body)
        fun fill(kind: Kind, at: Long) {
            body.removeAllViews()
            val tabs = row()
            for (k in listOf(Kind.VIDEO, Kind.MUSIC)) tabs.addView(pill(getString(k.chooserTitle()), k == kind) { fill(k, at) }, size(0, dp(44), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            body.addView(tabs)
            body.addView(pill("${getString(R.string.`when`)}: ${if (at == 0L) getString(R.string.now) else clockTime(at)}", at != 0L) { pickStart(at) { fill(kind, it) } }, size(WRAP_CONTENT, dp(40)).apply { topMargin = dp(10) })
            val rows = if (kind == Kind.MUSIC) soundRows(this, "") else listOf(Triple(getString(R.string.best), "", Choice(kind))) + listOf(1080, 720, 480, 360, 240, 144).map { Triple("${it}p", "", Choice(kind, cap = it)) }
            rows.forEachIndexed { i, (name, detail, choice) ->
                body.addOption(option(kind.icon(), name, detail, i == 0) {
                    dialog.dismiss()
                    for (p in chosen) found.items[p].let { Queue.add(this, Media(it.url, it.title, seconds = it.seconds), choice, at) }
                    startActivity(android.content.Intent(this, QueueActivity::class.java)); finish()
                })
            }
        }
        fill(kind, at)
        dialog.show()
    }

    companion object { var listing: Listing? = null }
}
