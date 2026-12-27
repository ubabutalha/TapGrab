package com.tapgrab.app

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.BounceInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*

class MainActivity : Activity() {
    private val ui = MainScope()
    private lateinit var orb: Orb
    private lateinit var status: TextView
    private lateinit var action: TextView
    private val counts = mutableMapOf<Kind, TextView>()
    private var popup: Dialog? = null
    private var shownLanguage = "en"

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        shownLanguage = Lang.current(this)
        edgeToEdge()
        val root = FrameLayout(this)
        root.addView(home(), MATCH_PARENT, MATCH_PARENT)
        setContentView(root)
        showSplashOnce(root)
        ui.launch { Engine.state.collect(::render) }
        if (b == null) { takeShared(intent); Update.checkQuietly(this, ui) }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); takeShared(i) }
    override fun onResume() {
        super.onResume()
        if (shownLanguage != Lang.current(this)) recreate() else refreshCounts()
    }
    override fun onDestroy() { popup?.dismiss(); ui.cancel(); super.onDestroy() }

    // ---------- Home ----------

    private fun home(): View {
        val page = column().apply { padForBars(); gravity = Gravity.CENTER_HORIZONTAL }
        val top = row()
        top.addView(label("TapGrab", 26f, heavy = true).atStart(), size(0, WRAP_CONTENT, 1f))
        top.addView(icon(R.drawable.ic_menu).apply {
            background = box(R.color.raised, 24); contentDescription = getString(R.string.settings)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }, dp(48), dp(48))
        page.addView(top, size(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(24), dp(16), dp(24), 0) })

        page.addView(View(this), size(1, 0, 1f))
        orb = Orb(this).apply { setOnClickListener { tapped() } }
        page.addView(orb, dp(240), dp(240))
        status = label("", 17f).apply { gravity = Gravity.CENTER; maxLines = 4; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        page.addView(status, size(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(36), dp(24), dp(36), 0) })
        action = label("", 16f, R.color.coral, true).apply { gravity = Gravity.CENTER; background = bare(); setPadding(dp(24), 0, dp(24), 0) }
        page.addView(action, WRAP_CONTENT, dp(48))
        page.addView(View(this), size(1, 0, 1f))

        val find = row().apply {
            background = box(R.color.raised, 26); setPadding(dp(18), 0, dp(18), 0)
            addView(icon(R.drawable.ic_search, R.color.muted), dp(22), dp(22))
            addView(label(getString(R.string.search_hint), 16f, R.color.muted).atStart().apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
            setOnClickListener { startActivity(Intent(this@MainActivity, SearchActivity::class.java)) }
        }
        page.addView(find, size(MATCH_PARENT, dp(52)).apply { setMargins(dp(20), 0, dp(20), dp(12)) })

        val shelf = row()
        for (k in Kind.entries) {
            val cell = column().apply {
                background = box(R.color.raised, 20); setPadding(dp(16), dp(14), dp(16), dp(12))
                setOnClickListener { startActivity(Intent(this@MainActivity, LibraryActivity::class.java).putExtra("kind", k.name)) }
            }
            val head = row()
            head.addView(icon(k.icon()), dp(24), dp(24))
            head.addView(View(this), size(0, 1, 1f))
            counts[k] = label("0", 18f, heavy = true).also { head.addView(it) }
            cell.addView(head, MATCH_PARENT, WRAP_CONTENT)
            cell.addView(label(getString(k.title()), 14f, R.color.muted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, size(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10) })
            shelf.addView(cell, size(0, WRAP_CONTENT, 1f).apply { setMargins(dp(5), 0, dp(5), 0) })
        }
        page.addView(shelf, size(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(15), 0, dp(15), dp(16)) })
        return page
    }

    private fun refreshCounts() {
        ui.launch {
            for (k in Kind.entries) counts[k]?.text = withContext(Dispatchers.IO) { Store.list(this@MainActivity, k).size }.toString()
        }
    }

    private fun render(s: State) {
        action.visibility = View.INVISIBLE; action.setOnClickListener(null)
        when (s) {
            State.Idle -> { orb.show(Orb.Face.ARROW); status.setText(R.string.hint) }
            is State.Reading -> { orb.show(Orb.Face.BUSY); status.setText(if (s.firstTime) R.string.preparing else R.string.reading); offer(R.string.cancel) { stopReading() } }
            is State.Downloading -> { orb.show(Orb.Face.PERCENT, s.percent); status.setText(R.string.downloading); offer(R.string.cancel) { DownloadService.cancel() } }
            State.Saving -> { orb.show(Orb.Face.BUSY); status.setText(R.string.saving) }
            is State.Done -> {
                orb.show(Orb.Face.TICK); status.text = getString(R.string.saved_to, s.place); refreshCounts()
                offer(R.string.open) { openFile(s.uri, contentResolver.getType(s.uri) ?: "*/*") }
            }
            is State.Failed -> {
                orb.show(Orb.Face.ARROW); status.setText(s.message)
                if (s.message == R.string.err_wifi || s.message == R.string.err_mobile) offer(R.string.settings) { startActivity(Intent(this, SettingsActivity::class.java)) }
                else if (s.link?.startsWith("http") == true && s.message != R.string.err_network) offer(R.string.open_browser) { startActivity(Intent(this, SearchActivity::class.java).putExtra("url", s.link)) }
            }
        }
    }

    private fun offer(text: Int, run: () -> Unit) { action.setText(text); action.visibility = View.VISIBLE; action.setOnClickListener { run() } }

    // ---------- Tap → paste → choose → download ----------

    private var reading: Job? = null

    private fun tapped() {
        if (Engine.busy) return
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val link = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.let { Plan.findLink(it.coerceToText(this)) }
        if (link == null) Engine.state.value = State.Failed(R.string.no_link) else read(link)
    }

    /** Links from the Share button of another app, and pages or pictures from our own search screen. */
    private fun takeShared(i: Intent?) {
        if (i == null || Engine.busy) return
        val picture = i.getStringExtra("picture")
        if (picture != null) { if (allowed()) choose(Engine.picture(picture, i.getStringExtra("referer"))) }
        else if (i.action == Intent.ACTION_SEND) Plan.findLink(i.getStringExtra(Intent.EXTRA_TEXT))?.let(::read)
    }

    private fun allowed(): Boolean {
        val problem = Net.problem(this) ?: return true
        Engine.state.value = State.Failed(problem)
        return false
    }

    private fun read(link: String) {
        if (!allowed()) return
        askForNotifications()
        Engine.state.value = State.Reading(Engine.isFirstTime(this))
        reading = ui.launch {
            try {
                val media = withContext(Dispatchers.IO) { Engine.inspect(applicationContext, link) }
                Engine.state.value = State.Idle
                choose(media)
            } catch (e: CancellationException) { throw e }
            catch (e: YoutubeDL.CanceledException) { Engine.state.value = State.Idle }
            catch (e: Exception) { Engine.state.value = State.Failed(Engine.explain(e), link) }
        }
        reading!!.invokeOnCompletion { if (it is CancellationException) Engine.state.value = State.Idle }
    }

    private fun askForNotifications() { if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }

    private fun stopReading() { reading?.cancel(); Engine.cancel(); Engine.state.value = State.Idle }

    fun choose(m: Media, open: Kind? = null) {
        val kinds = buildList {
            if (m.qualities.isNotEmpty()) add(Kind.VIDEO)
            if (m.hasAudio) add(Kind.MUSIC)
            if (m.images.isNotEmpty()) add(Kind.IMAGE)
        }
        if (kinds.isEmpty()) { Engine.state.value = State.Failed(R.string.err_unsupported, m.url); return }
        val body = column().apply { setPadding(dp(20), dp(24), dp(20), dp(24)) }
        val dialog = sheet(body)
        fun fill(kind: Kind) {
            body.removeAllViews()
            body.addView(label(m.title, 16f, R.color.ground).atStart().apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END },
                size(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(4), 0, dp(4), dp(14)) })
            val tabs = row()
            for (k in kinds) tabs.addView(pill(getString(k.title()), k == kind) { fill(k) }, size(0, dp(44), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            body.addView(tabs, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(6) })
            rows(m, kind).forEachIndexed { i, (name, detail, choice) ->
                body.addView(option(kind, name, detail, i == 0) { dialog.dismiss(); askForNotifications(); DownloadService.start(this, m, choice) },
                    size(MATCH_PARENT, dp(52)).apply { topMargin = dp(8) })
            }
        }
        fill(open ?: kinds.first())
        popup = dialog
        dialog.show()
    }

    /** Name, detail and result of each line in the pop-up; the first line is always the best one. */
    private fun rows(m: Media, kind: Kind): List<Triple<String, String, Choice>> = when (kind) {
        Kind.VIDEO -> m.qualities.map { q ->
            val detail = listOfNotNull(if (q.width > 0) "${q.width} × ${q.height}" else null, if (q.fast) "60 fps" else null, if (q.bytes > 0) "≈ " + Formatter.formatShortFileSize(this, q.bytes) else null)
            Triple(q.label.ifEmpty { getString(R.string.original) }, detail.joinToString(" · "), Choice(kind, q.width, q.height))
        }
        Kind.MUSIC -> listOf(Triple(getString(R.string.original), m.audioDetail, Choice(kind))) +
            Plan.MP3.map { Triple("MP3", "$it kbps", Choice(kind, format = "mp3", kbps = it)) } +
            Triple("M4A", "", Choice(kind, format = "m4a")) + Triple("WAV", "", Choice(kind, format = "wav")) +
            Triple(getString(R.string.smallest), "", Choice(kind, smallest = true))
        Kind.IMAGE -> {
            val copies = m.images.first()
            val sizes = if (m.images.size > 1) emptyList() else copies.withIndex().filter { it.value.w > 0 }.distinctBy { it.value.w to it.value.h }.sortedByDescending { it.value.w }
            val detail = if (m.images.size > 1) "× ${m.images.size}" else sizes.firstOrNull()?.value?.let { "${it.w} × ${it.h}" }.orEmpty()
            listOf(Triple(getString(R.string.original), detail, Choice(kind))) +
                listOf("jpg", "png", "webp").map { Triple(it.uppercase(), detail, Choice(kind, format = it)) } +
                sizes.drop(1).take(4).map { (i, p) -> Triple("${p.w} × ${p.h}", "", Choice(kind, from = i)) }
        }
    }

    private fun option(k: Kind, name: String, detail: String, best: Boolean, run: () -> Unit) = row().apply {
        background = box(if (best) R.color.coral else R.color.ground, 16)
        setPadding(dp(18), 0, dp(18), 0)
        val ink = if (best) R.color.ground else R.color.cream
        addView(icon(k.icon(), ink), dp(22), dp(22))
        addView(label(name, 17f, ink, true).atStart().apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        addView(label(detail, 13f, ink).apply { maxLines = 1 })
        setOnClickListener { run() }
    }

    // ---------- Splash ----------

    /** Shown only the very first time the app is opened. */
    private fun showSplashOnce(root: FrameLayout) {
        val prefs = Prefs.of(this)
        if (prefs.getBoolean("welcomed", false)) return
        prefs.edit().putBoolean("welcomed", true).apply()
        val splash = column().apply { gravity = Gravity.CENTER; setBackgroundColor(getColor(R.color.coral)); isClickable = true }
        val mark = ImageView(this).apply { setImageResource(R.drawable.ic_mark) }
        val name = label("TapGrab", 48f, R.color.ground, true).apply { gravity = Gravity.CENTER }
        val tag = label(getString(R.string.tagline), 17f, R.color.ground).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(6), dp(32), 0) }
        splash.addView(mark, dp(200), dp(200))
        splash.addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)); splash.addView(tag, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(splash, MATCH_PARENT, MATCH_PARENT)
        mark.translationY = -dp(90).toFloat()
        mark.animate().translationY(0f).setDuration(700).setInterpolator(BounceInterpolator()).start()
        for (v in listOf(name, tag)) { v.alpha = 0f; v.animate().alpha(1f).setStartDelay(450).setDuration(350).start() }
        splash.postDelayed({ splash.animate().alpha(0f).setDuration(300).withEndAction { root.removeView(splash) }.start() }, 2300)
    }
}
