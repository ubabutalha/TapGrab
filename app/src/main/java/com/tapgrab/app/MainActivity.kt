package com.tapgrab.app

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.textclassifier.TextClassifier
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.BounceInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : Activity() {
    private val ui = MainScope()
    private lateinit var orb: Orb
    private lateinit var status: TextView
    private lateinit var actions: LinearLayout
    private lateinit var copied: LinearLayout
    private val counts = mutableMapOf<Kind, TextView>()
    private var popup: Dialog? = null
    private var look = ""

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        look = Prefs.look(this)
        edgeToEdge()
        val root = FrameLayout(this)
        root.addView(home(), MATCH_PARENT, MATCH_PARENT)
        setContentView(root)
        showSplashOnce(root)
        ui.launch { combine(Engine.reading, Queue.jobs, Engine.notice) { r, j, n -> Triple(r, j, n) }.collect { render(it.first, it.second, it.third) } }
        if (b == null) { takeShared(intent); Update.checkQuietly(this, ui) }
        // Downloads that were cut off when the app was closed go on now.
        if (Queue.ready().isNotEmpty()) DownloadService.start(this)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); takeShared(i) }
    override fun onResume() {
        super.onResume()
        if (look != Prefs.look(this)) recreate() else refreshCounts()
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
        actions = row().apply { gravity = Gravity.CENTER }
        page.addView(actions, size(MATCH_PARENT, dp(48)).apply { setMargins(dp(12), 0, dp(12), 0) })
        page.addView(View(this), size(1, 0, 1f))

        copied = row().apply { background = box(R.color.raised, 20); setPadding(dp(18), dp(8), dp(4), dp(8)); visibility = View.GONE }
        page.addView(copied, size(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(20), 0, dp(20), dp(12)) })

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

    fun render(reading: Reading?, jobs: List<Job>, notice: Notice?) {
        actions.removeAllViews()
        val run = jobs.filter { it.step == Job.Step.RUNNING }
        val held = jobs.filter { it.step == Job.Step.PAUSED }
        val waiting = jobs.count { it.step == Job.Step.WAITING }
        when {
            reading != null -> { orb.show(Orb.Face.BUSY); status.setText(if (reading.firstTime) R.string.preparing else R.string.reading); offer(R.string.cancel) { stopReading() } }
            run.isNotEmpty() -> {
                val percent = DownloadService.average(run)
                if (percent in 0..99) orb.show(Orb.Face.PERCENT, percent) else orb.show(Orb.Face.BUSY)
                val text = getString(if (percent >= 100) R.string.saving else R.string.downloading) + if (run.size > 1) " (${run.size})" else ""
                status.text = if (waiting > 0) "$text · ${getString(R.string.n_waiting, waiting)}" else text
                offer(R.string.pause) { run.forEach { Queue.pause(this, it.id) } }
                offer(R.string.queue) { openQueue() }
            }
            held.isNotEmpty() && notice == null -> {
                val percent = DownloadService.average(held)
                if (percent in 1..99) orb.show(Orb.Face.PERCENT, percent) else orb.show(Orb.Face.ARROW)
                status.setText(held.firstOrNull { it.why != 0 }?.why ?: R.string.paused)
                offer(R.string.resume) { held.forEach { Queue.resume(this, it.id) } }
                offer(R.string.queue) { openQueue() }
            }
            notice is Notice.Done -> {
                orb.show(Orb.Face.TICK); status.text = getString(R.string.saved_to, notice.place)
                offer(R.string.open) { openFile(notice.uri, contentResolver.getType(notice.uri) ?: "*/*") }
            }
            notice is Notice.Failed -> {
                orb.show(Orb.Face.ARROW); status.setText(notice.message)
                if (notice.message == R.string.err_wifi || notice.message == R.string.err_mobile) offer(R.string.settings) { startActivity(Intent(this, SettingsActivity::class.java)) }
                else if (notice.link?.startsWith("http") == true && notice.message != R.string.err_network) {
                    if (notice.message == R.string.err_video || notice.message == R.string.err_generic) offer(R.string.retry) { read(notice.link) }
                    offer(R.string.open_browser) { startActivity(Intent(this, SearchActivity::class.java).putExtra("url", notice.link)) }
                }
            }
            else -> { orb.show(Orb.Face.ARROW); status.setText(R.string.hint); if (waiting > 0) offer(R.string.queue) { openQueue() } }
        }
        if (notice is Notice.Done && notice !== counted) { counted = notice; refreshCounts() }
    }
    private var counted: Notice? = null

    private fun openQueue() = startActivity(Intent(this, QueueActivity::class.java))
    private fun offer(text: Int, run: () -> Unit) = actions.addView(label(getString(text), 16f, R.color.link, true).apply {
        gravity = Gravity.CENTER; background = bare(); maxLines = 1; setPadding(dp(18), 0, dp(18), 0); setOnClickListener { run() }
    }, size(WRAP_CONTENT, MATCH_PARENT))

    // ---------- Tap → paste → choose → download ----------

    private var reading: kotlinx.coroutines.Job? = null

    private fun tapped() {
        if (Engine.reading.value != null) return
        copied.visibility = View.GONE
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val link = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.let { Plan.findLink(it.coerceToText(this)) }
        if (link == null) Engine.notice.value = Notice.Failed(R.string.no_link) else read(link)
    }

    /** Links from the Share button of another app, and pages or pictures from our own search screen. */
    private fun takeShared(i: Intent?) {
        if (i == null || Engine.reading.value != null) return
        if (i.action == PasteWidget.PASTE) { pasteNow = true; if (hasWindowFocus()) lookAtClipboard(); return }
        val picture = i.getStringExtra("picture")
        if (picture != null) { if (allowed()) choose(Engine.picture(picture, i.getStringExtra("referer"))) }
        else if (i.action == Intent.ACTION_SEND) Plan.findLink(i.getStringExtra(Intent.EXTRA_TEXT))?.let(::read)
    }

    private fun allowed(): Boolean {
        val problem = Net.problem(this) ?: return true
        Engine.notice.value = Notice.Failed(problem)
        return false
    }

    private fun read(link: String) {
        if (!allowed()) return
        Prefs.put(this, "lastLink", link)
        askForNotifications()
        Engine.notice.value = null
        Engine.reading.value = Reading(Engine.isFirstTime(this))
        reading = ui.launch {
            try {
                val found = withContext(Dispatchers.IO) { Engine.inspect(applicationContext, link) }
                Engine.reading.value = null
                if (found is Listing) { PlaylistActivity.listing = found; startActivity(Intent(this@MainActivity, PlaylistActivity::class.java)) } else choose(found as Media)
            } catch (e: CancellationException) { throw e }
            catch (e: YoutubeDL.CanceledException) { }
            catch (e: Exception) { Engine.notice.value = Notice.Failed(Engine.explain(e), link) }
            finally { Engine.reading.value = null }
        }
    }

    private fun askForNotifications() { if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }

    private fun stopReading() { reading?.cancel(); Engine.stopReading(); Engine.reading.value = null }

    fun choose(m: Media) {
        popup = Chooser(this, m) { choice, at ->
            val busy = Queue.running.size >= Prefs.parallel(this)
            Queue.add(this, m, choice, at)
            if (at > 0) Toast.makeText(this, getString(R.string.starts_at, clockTime(at)), Toast.LENGTH_LONG).show() else if (busy) toast(R.string.added)
        }.show()
    }

    // ---------- Copied links ----------

    /** The clipboard can only be read while this screen has the focus. */
    override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on) lookAtClipboard() }

    private var pasteNow = false

    private fun lookAtClipboard() {
        // The widget was tapped: no question, go straight to the link.
        if (pasteNow) { pasteNow = false; tapped(); return }
        if (!Prefs.suggestsCopied(this) || Engine.reading.value != null) return
        val board = getSystemService(ClipboardManager::class.java)
        val about = board.primaryClipDescription ?: return
        val prefs = Prefs.of(this)
        // Each copy is looked at once, so Android's "pasted" note does not keep coming back.
        if (about.timestamp == prefs.getLong("seenCopy", 0) || !about.hasMimeType("text/*")) return
        prefs.edit().putLong("seenCopy", about.timestamp).apply()
        // Android can tell that a text has no link in it without us reading it.
        if (Build.VERSION.SDK_INT >= 31 && about.classificationStatus == ClipDescription.CLASSIFICATION_COMPLETE && about.getConfidenceScore(TextClassifier.TYPE_URL) == 0f) return
        val link = board.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.let { Plan.findLink(it.coerceToText(this)) } ?: return
        if (link != prefs.getString("lastLink", null)) suggest(link)
    }

    fun suggest(link: String) {
        copied.removeAllViews()
        val words = column()
        words.addView(label(getString(R.string.clip_ask), 15f).atStart())
        words.addView(label(link.substringAfter("://"), 13f, R.color.muted).atStart().apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        copied.addView(words, size(0, WRAP_CONTENT, 1f))
        copied.addView(label(getString(R.string.download), 15f, R.color.link, true).apply {
            gravity = Gravity.CENTER; background = bare(); setPadding(dp(14), 0, dp(14), 0); setOnClickListener { copied.visibility = View.GONE; read(link) }
        }, size(WRAP_CONTENT, dp(48)))
        copied.addView(icon(R.drawable.ic_close, R.color.muted).apply { background = bare(); contentDescription = getString(R.string.remove); setOnClickListener { copied.visibility = View.GONE } }, dp(48), dp(48))
        copied.visibility = View.VISIBLE
    }

    // ---------- Splash ----------

    /** Shown only the very first time the app is opened. */
    private fun showSplashOnce(root: FrameLayout) {
        val prefs = Prefs.of(this)
        if (prefs.getBoolean("welcomed", false)) return
        prefs.edit().putBoolean("welcomed", true).apply()
        val splash = column().apply { gravity = Gravity.CENTER; setBackgroundColor(getColor(R.color.coral)); isClickable = true }
        val mark = ImageView(this).apply { setImageResource(R.drawable.ic_mark) }
        val name = label("TapGrab", 48f, R.color.ink, true).apply { gravity = Gravity.CENTER }
        val tag = label(getString(R.string.tagline), 17f, R.color.ink).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(6), dp(32), 0) }
        splash.addView(mark, dp(200), dp(200))
        splash.addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)); splash.addView(tag, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(splash, MATCH_PARENT, MATCH_PARENT)
        mark.translationY = -dp(90).toFloat()
        mark.animate().translationY(0f).setDuration(700).setInterpolator(BounceInterpolator()).start()
        for (v in listOf(name, tag)) { v.alpha = 0f; v.animate().alpha(1f).setStartDelay(450).setDuration(350).start() }
        splash.postDelayed({ splash.animate().alpha(0f).setDuration(300).withEndAction { root.removeView(splash) }.start() }, 2300)
    }
}
