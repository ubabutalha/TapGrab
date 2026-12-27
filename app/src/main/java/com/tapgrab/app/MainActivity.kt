package com.tapgrab.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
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

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        val root = FrameLayout(this)
        root.addView(home(), MATCH_PARENT, MATCH_PARENT)
        setContentView(root)
        showSplashOnce(root)
        ui.launch { Engine.state.collect(::render) }
        if (b == null) takeShared(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); takeShared(i) }
    override fun onResume() { super.onResume(); refreshCounts() }
    override fun onDestroy() { popup?.dismiss(); ui.cancel(); super.onDestroy() }

    // ---------- Home ----------

    private fun home(): View {
        val page = column().apply { padForBars(); gravity = Gravity.CENTER_HORIZONTAL }
        val top = row()
        top.addView(label("TapGrab", 26f, heavy = true).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        top.addView(icon(R.drawable.ic_globe).apply {
            background = box(R.color.raised, 24); contentDescription = getString(R.string.language)
            setOnClickListener { pickLanguage() }
        }, dp(48), dp(48))
        page.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(24), dp(16), dp(24), 0) })

        page.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        orb = Orb(this).apply { setOnClickListener { tapped() } }
        page.addView(orb, dp(248), dp(248))
        status = label("", 17f).apply { gravity = Gravity.CENTER; maxLines = 4; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        page.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(36), dp(28), dp(36), 0) })
        action = label("", 16f, R.color.coral, true).apply { gravity = Gravity.CENTER; setPadding(dp(24), dp(12), dp(24), dp(12)) }
        page.addView(action, WRAP_CONTENT, dp(48))
        page.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        val shelf = row()
        for (k in Kind.entries) {
            val cell = column().apply {
                background = box(R.color.raised, 20); setPadding(dp(16), dp(16), dp(16), dp(14))
                setOnClickListener { startActivity(Intent(this@MainActivity, LibraryActivity::class.java).putExtra("kind", k.name)) }
            }
            val head = row()
            head.addView(icon(k.icon()), dp(24), dp(24))
            head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            counts[k] = label("0", 18f, heavy = true).also { head.addView(it) }
            cell.addView(head, MATCH_PARENT, WRAP_CONTENT)
            cell.addView(label(getString(k.title()), 14f, R.color.muted), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(12) })
            shelf.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(5), 0, dp(5), 0) })
        }
        page.addView(shelf, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(15), 0, dp(15), dp(16)) })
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
                orb.show(Orb.Face.TICK); status.text = getString(R.string.saved_to, Store.path(s.kind)); refreshCounts()
                offer(R.string.open) { openFile(s.uri, contentResolver.getType(s.uri) ?: "*/*") }
            }
            is State.Failed -> { orb.show(Orb.Face.ARROW); status.setText(s.message) }
        }
    }

    private fun offer(text: Int, run: () -> Unit) { action.setText(text); action.visibility = View.VISIBLE; action.setOnClickListener { run() } }

    // ---------- Tap → paste → choose → download ----------

    private var reading: Job? = null

    private fun tapped() {
        if (busy()) return
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val link = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.let { Plan.findLink(it.coerceToText(this)) }
        if (link == null) Engine.state.value = State.Failed(R.string.no_link) else read(link)
    }

    private fun busy() = Engine.state.value.let { it is State.Reading || it is State.Downloading || it is State.Saving }

    /** Links sent with the Share button of another app work the same way. */
    private fun takeShared(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND && !busy()) Plan.findLink(i.getStringExtra(Intent.EXTRA_TEXT))?.let(::read)
    }

    private fun read(link: String) {
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        Engine.state.value = State.Reading(Engine.isFirstTime(this))
        reading = ui.launch {
            try {
                val media = withContext(Dispatchers.IO) { Engine.inspect(applicationContext, link) }
                Engine.state.value = State.Idle
                choose(media)
            } catch (e: CancellationException) { throw e }
            catch (e: YoutubeDL.CanceledException) { Engine.state.value = State.Idle }
            catch (e: Exception) { Engine.state.value = State.Failed(Engine.explain(e)) }
        }
        reading!!.invokeOnCompletion { if (it is CancellationException) Engine.state.value = State.Idle }
    }

    private fun stopReading() { reading?.cancel(); Engine.cancel(); Engine.state.value = State.Idle }

    fun choose(m: Media) {
        val sheet = column().apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(getColor(R.color.cream)); val r = dp(28).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        val dialog = Dialog(this)
        val go = { k: Kind, w: Int, h: Int -> dialog.dismiss(); DownloadService.start(this, m, k, w, h) }
        sheet.addView(label(m.title, 16f, R.color.ground).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(4), 0, dp(4), dp(16)) })
        var first = true
        for (q in m.qualities) {
            val name = q.label.ifEmpty { getString(R.string.original) }
            sheet.add(option(Kind.VIDEO, name, if (q.available) q.detail else getString(R.string.not_available), q.available, first && q.available) { go(Kind.VIDEO, q.width, q.height) })
            if (q.available) first = false
        }
        if (m.hasAudio) sheet.add(option(Kind.MUSIC, getString(R.string.music), getString(R.string.music_sub), true, false) { go(Kind.MUSIC, 0, 0) })
        if (m.images.isNotEmpty()) sheet.add(option(Kind.IMAGE, getString(R.string.image), getString(R.string.image_sub), true, first) { go(Kind.IMAGE, 0, 0) })

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(ScrollView(this).apply { addView(sheet) })
        dialog.window!!.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); setLayout(MATCH_PARENT, WRAP_CONTENT); setGravity(Gravity.BOTTOM)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
        popup = dialog
        dialog.show()
    }

    private fun LinearLayout.add(v: View) = addView(v, LinearLayout.LayoutParams(MATCH_PARENT, dp(56)).apply { topMargin = dp(8) })

    private fun option(k: Kind, name: String, detail: String, on: Boolean, best: Boolean, run: () -> Unit) = row().apply {
        background = if (on) box(if (best) R.color.coral else R.color.ground, 16) else null
        setPadding(dp(18), 0, dp(18), 0)
        val ink = if (!on || best) R.color.ground else R.color.cream
        addView(icon(k.icon(), ink), dp(22), dp(22))
        addView(label(name, 18f, ink, true).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        addView(label(detail, 13f, ink).apply { gravity = Gravity.END; maxLines = 2 }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.3f))
        isEnabled = on; alpha = if (on) 1f else .55f
        if (on) setOnClickListener { run() }
    }

    // ---------- Language, splash ----------

    private fun pickLanguage() {
        AlertDialog.Builder(this).setTitle(R.string.language)
            .setSingleChoiceItems(Lang.all.map { it.second }.toTypedArray(), Lang.all.indexOfFirst { it.first == Lang.current(this) }) { d, i ->
                d.dismiss(); Lang.set(this, Lang.all[i].first); recreate()
            }.show()
    }

    /** Shown only the very first time the app is opened. */
    private fun showSplashOnce(root: FrameLayout) {
        val prefs = getSharedPreferences("tapgrab", MODE_PRIVATE)
        if (prefs.getBoolean("welcomed", false)) return
        prefs.edit().putBoolean("welcomed", true).apply()
        val splash = column().apply { gravity = Gravity.CENTER; setBackgroundColor(getColor(R.color.coral)); isClickable = true }
        val mark = android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_mark) }
        val name = label("TapGrab", 48f, R.color.ground, true).apply { gravity = Gravity.CENTER }
        val tag = label(getString(R.string.tagline), 17f, R.color.ground).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(6), dp(32), 0) }
        splash.addView(mark, dp(200), dp(200)); splash.addView(name); splash.addView(tag)
        root.addView(splash, MATCH_PARENT, MATCH_PARENT)
        mark.translationY = -dp(90).toFloat()
        mark.animate().translationY(0f).setDuration(700).setInterpolator(android.view.animation.BounceInterpolator()).start()
        for (v in listOf(name, tag)) { v.alpha = 0f; v.animate().alpha(1f).setStartDelay(450).setDuration(350).start() }
        splash.postDelayed({ splash.animate().alpha(0f).setDuration(300).withEndAction { root.removeView(splash) }.start() }, 2300)
    }
}
