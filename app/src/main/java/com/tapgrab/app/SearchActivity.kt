package com.tapgrab.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/** Search the web, narrow pictures down with filters, and send what is found to the downloader. */
class SearchActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var box: EditText
    private lateinit var tools: LinearLayout
    private lateinit var grab: TextView
    private lateinit var past: LinearLayout
    private lateinit var pastPage: ScrollView
    private lateinit var progress: ProgressBar
    private var mode = Mode.IMAGES
    private var query = ""
    private val chosen = linkedMapOf<String, String>()

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        edgeToEdge()
        val page = column().apply { padForBars() }
        val top = row().apply { setPadding(dp(8), dp(10), dp(16), dp(6)) }
        top.addView(backButton(), dp(48), dp(48))
        val field = row().apply { background = box(R.color.raised, 26); setPadding(dp(18), 0, dp(4), 0) }
        box = EditText(this).apply {
            background = null; setTextColor(getColor(R.color.cream)); setHintTextColor(getColor(R.color.muted)); textSize = 16f
            hint = getString(R.string.search_hint); setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH
            inputType = InputType.TYPE_CLASS_TEXT; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setOnEditorActionListener { _, _, _ -> go(); true }
            setOnFocusChangeListener { _, on -> if (on) showPast() }
            setOnClickListener { showPast() }
        }
        field.addView(box, size(0, MATCH_PARENT, 1f))
        field.addView(icon(R.drawable.ic_search).apply { background = bare(); contentDescription = getString(R.string.search); setOnClickListener { go() } }, dp(48), dp(48))
        top.addView(field, size(0, dp(52), 1f))
        page.addView(top)

        tools = row().apply { setPadding(dp(16), dp(4), dp(16), dp(8)) }
        page.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tools) })
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; visibility = View.INVISIBLE; progressTintList = ColorStateList.valueOf(getColor(R.color.coral)) }
        page.addView(progress, MATCH_PARENT, dp(3))

        val stage = FrameLayout(this)
        web = WebView(this).apply {
            setBackgroundColor(getColor(R.color.ground)); visibility = View.INVISIBLE
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.builtInZoomControls = true; settings.displayZoomControls = false
            settings.allowFileAccess = false; settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                // Stay in the browser: ignore links that try to open other apps.
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme !in listOf("http", "https")
                override fun doUpdateVisitedHistory(v: WebView, url: String, reload: Boolean) { if (pastPage.visibility != View.VISIBLE) grab.visibility = View.VISIBLE }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(v: WebView, p: Int) { val bar = this@SearchActivity.progress; bar.progress = p; bar.visibility = if (p < 100) View.VISIBLE else View.INVISIBLE }
            }
            setOnLongClickListener { held() }
        }
        stage.addView(web, MATCH_PARENT, MATCH_PARENT)
        past = column().apply { setPadding(dp(8), dp(4), dp(8), dp(24)) }
        pastPage = ScrollView(this).apply { setBackgroundColor(getColor(R.color.ground)); isFillViewport = true; addView(past) }
        stage.addView(pastPage, MATCH_PARENT, MATCH_PARENT)
        grab = label(getString(R.string.grab), 16f, R.color.ink, true).apply {
            background = box(R.color.coral, 26); elevation = dp(6).toFloat(); gravity = Gravity.CENTER; setPadding(dp(24), 0, dp(24), 0)
            visibility = View.GONE; setOnClickListener { grabPage() }
        }
        stage.addView(grab, FrameLayout.LayoutParams(WRAP_CONTENT, dp(52), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(16) })
        page.addView(stage, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
        drawTools()
        showPast()
        val url = intent.getStringExtra("url")
        if (url != null) open(url) else box.requestFocus()
    }

    override fun onDestroy() { web.destroy(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (pastPage.visibility == View.VISIBLE && web.url != null) hidePast() else if (web.canGoBack()) web.goBack() else @Suppress("DEPRECATION") super.onBackPressed() }

    private fun chip(text: String, on: Boolean, tap: () -> Unit) = label(text, 14f, if (on) R.color.ink else R.color.cream).apply {
        gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0); background = box(if (on) R.color.coral else R.color.raised, 20); setOnClickListener { tap() }
    }

    private fun drawTools() {
        tools.removeAllViews()
        fun add(v: View) = tools.addView(v, size(WRAP_CONTENT, dp(40)).apply { marginEnd = dp(8) })
        for (m in Mode.entries) add(chip(getString(m.title), m == mode) { mode = m; drawTools(); search() })
        val engine = Prefs.engine(this)
        if (mode == Mode.IMAGES && engine.available().isNotEmpty()) {
            val n = chosen.count { (f, o) -> engine.supports(f, o) }
            add(chip(getString(R.string.filters) + if (n > 0) " ($n)" else "", n > 0) { pickFilters() })
        }
        add(chip(engine.title + "  ▾", false) { pickEngine { drawTools(); search() } })
    }

    private fun go() {
        val text = box.text.toString().trim()
        if (text.isEmpty()) return
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(box.windowToken, 0)
        val link = Plan.findLink(text) ?: text.takeIf { Regex("""^[\w-]+(\.[\w-]+)+(/\S*)?$""").matches(it) }?.let { "https://$it" }
        SearchHistory.add(this, text, if (link != null) Mode.WEB else mode)
        if (link != null) open(link) else { query = text; search() }
    }

    // ---------- Search history ----------

    fun showPast() {
        past.removeAllViews()
        val list = SearchHistory.all(this)
        if (list.isEmpty()) past.addView(label(getString(R.string.hold_hint), 16f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(48), dp(32), 0) }, size(MATCH_PARENT, WRAP_CONTENT))
        else {
            val head = row().apply { setPadding(dp(16), 0, dp(4), 0) }
            head.addView(label(getString(R.string.history), 14f, R.color.muted, true).atStart(), size(0, WRAP_CONTENT, 1f))
            head.addView(label(getString(R.string.clear), 15f, R.color.link, true).apply {
                gravity = Gravity.CENTER; background = bare(); setPadding(dp(16), 0, dp(16), 0); setOnClickListener { SearchHistory.clear(this@SearchActivity); showPast() }
            }, WRAP_CONTENT, dp(48))
            past.addView(head)
        }
        for (e in list) {
            val line = row().apply {
                background = bare(); setPadding(dp(16), 0, 0, 0)
                setOnClickListener { mode = e.mode; box.setText(e.text); box.setSelection(box.length()); drawTools(); go() }
            }
            line.addView(icon(when (e.mode) { Mode.IMAGES -> R.drawable.ic_image; Mode.VIDEOS -> R.drawable.ic_video; Mode.WEB -> R.drawable.ic_globe }, R.color.muted), dp(22), dp(22))
            line.addView(label(e.text, 16f).atStart().apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
            line.addView(icon(R.drawable.ic_close, R.color.muted).apply { background = bare(); contentDescription = getString(R.string.remove); setOnClickListener { SearchHistory.remove(this@SearchActivity, e); showPast() } }, dp(48), dp(48))
            past.addView(line, size(MATCH_PARENT, dp(52)))
        }
        pastPage.visibility = View.VISIBLE
        grab.visibility = View.GONE
    }

    private fun hidePast() { pastPage.visibility = View.GONE; box.clearFocus(); grab.visibility = View.VISIBLE }

    private fun search() { if (query.isNotEmpty()) open(Prefs.engine(this).address(query, mode, chosen)) }

    private fun open(url: String) {
        val problem = Net.problem(this)
        if (problem != null) { toast(problem); return }
        pastPage.visibility = View.GONE; box.clearFocus(); web.visibility = View.VISIBLE; web.setBackgroundColor(-1)
        web.loadUrl(url)
    }

    // ---------- Filters ----------

    fun pickFilters() {
        val body = column().apply { setPadding(dp(20), dp(20), dp(20), dp(20)) }
        val dialog = sheet(body)
        fun fill() {
            body.removeAllViews()
            val head = row()
            head.addView(label(getString(R.string.filters), 22f, R.color.ink, true).atStart(), size(0, WRAP_CONTENT, 1f))
            head.addView(label(getString(R.string.reset), 15f, R.color.ink, true).apply {
                gravity = Gravity.CENTER; background = box(R.color.sand, 20); setPadding(dp(16), 0, dp(16), 0); setOnClickListener { chosen.clear(); fill() }
            }, WRAP_CONTENT, dp(40))
            body.addView(head)
            for (f in Prefs.engine(this).available()) {
                body.addView(label(getString(f.title), 14f, R.color.ink, true).atStart(), size(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14); bottomMargin = dp(6) })
                val line = row()
                fun add(v: View, w: Int = WRAP_CONTENT) = line.addView(v, size(w, dp(40)).apply { marginEnd = dp(8) })
                add(pill(getString(R.string.any), f.id !in chosen) { chosen.remove(f.id); fill() })
                for ((id, look) in f.options) {
                    val on = chosen[f.id] == id
                    val tap = { chosen[f.id] = id; fill() }
                    if (look is Long) add(dot(id, look, on, tap), dp(40))
                    else add(pill(if (look is Int) getString(look) else look.toString(), on, tap))
                }
                body.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(line) })
            }
            body.addView(label(getString(R.string.rights_note), 13f, R.color.ink).atStart(), size(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
            body.addView(label(getString(R.string.apply), 17f, R.color.ink, true).apply {
                gravity = Gravity.CENTER; background = box(R.color.coral, 16); setOnClickListener { dialog.dismiss() }
            }, size(MATCH_PARENT, dp(52)).apply { topMargin = dp(14) })
        }
        fill()
        val before = chosen.toMap()
        dialog.setOnDismissListener { drawTools(); if (before != chosen) search() }
        dialog.show()
    }

    private fun dot(name: String, color: Long, on: Boolean, tap: () -> Unit) = View(this).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color.toInt()); setStroke(dp(if (on) 4 else 1), getColor(if (on) R.color.coral else R.color.muted)) }
        contentDescription = name; isSelected = on; setOnClickListener { tap() }
    }

    // ---------- Sending finds to the downloader ----------

    private fun held(): Boolean {
        val hit = web.hitTestResult
        if (hit.type != WebView.HitTestResult.IMAGE_TYPE && hit.type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) return false
        val shown = hit.extra
        // The link around a search result often names the full-size picture.
        val answer = Handler(Looper.getMainLooper()) { m -> picture(Plan.original(m.data.getString("url")) ?: m.data.getString("src") ?: shown); true }
        if (hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) web.requestFocusNodeHref(answer.obtainMessage()) else picture(shown)
        return true
    }

    private fun grabPage() {
        val url = web.url ?: return
        if (!SearchEngine.isResults(url)) { hand(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, url)); return }
        web.evaluateJavascript(BIGGEST) { r -> // a JSON string holding [link, picture]
            val found = runCatching { JSONArray(JSONArray("[$r]").getString(0)) }.getOrNull()
            val pic = found?.let { Plan.original(it.optString(0)) ?: it.optString(1) }
            if (pic.isNullOrEmpty()) toast(R.string.hold_hint) else picture(pic)
        }
    }

    private fun picture(url: String?) {
        if (url == null || !(url.startsWith("http") || url.startsWith("data:image/"))) { toast(R.string.err_unsupported); return }
        // Intents have a size limit; longer inline pictures are only tiny previews in practice.
        if (url.length > 300_000) { toast(R.string.err_unsupported); return }
        hand(Intent(this, MainActivity::class.java).putExtra("picture", url).putExtra("referer", web.url))
    }

    private fun hand(i: Intent) { startActivity(i) }

    private companion object {
        /** Finds the largest picture on screen, which is the one the person has opened. */
        const val BIGGEST = """(function(){var b=null,s=0;[].forEach.call(document.images,function(i){var r=i.getBoundingClientRect(),
            w=Math.min(r.right,innerWidth)-Math.max(r.left,0),h=Math.min(r.bottom,innerHeight)-Math.max(r.top,0);
            if(w>80&&h>80&&w*h>s){s=w*h;b=i}});if(!b)return '[]';var a=b.closest('a');return JSON.stringify([a?a.href:'',b.currentSrc||b.src])})()"""
    }
}

fun Activity.pickEngine(done: () -> Unit) = SearchEngine.entries.let { all ->
    AlertDialog.Builder(this).setTitle(R.string.search_engine)
        .setSingleChoiceItems(all.map { it.title }.toTypedArray(), all.indexOf(Prefs.engine(this))) { d, i -> d.dismiss(); Prefs.put(this, "engine", all[i].name); done() }.show()
}

/** Every search, newest first, until the person clears it. */
object SearchHistory {
    data class Entry(val text: String, val mode: Mode)
    private const val KEY = "searches"
    fun all(c: Context): List<Entry> = runCatching {
        JSONArray(Prefs.of(c).getString(KEY, "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Entry(it.getString("q"), Mode.valueOf(it.getString("m"))) } }
    }.getOrDefault(emptyList())
    private fun save(c: Context, list: List<Entry>) = Prefs.put(c, KEY, JSONArray(list.map { JSONObject().put("q", it.text).put("m", it.mode.name) }).toString())
    fun add(c: Context, text: String, mode: Mode) = Entry(text, mode).let { e -> save(c, (listOf(e) + (all(c) - e)).take(300)) }
    /** Adds restored searches after the ones already here. */
    fun merge(c: Context, old: List<Entry>) = save(c, (all(c) + old).distinct().take(300))
    fun remove(c: Context, e: Entry) = save(c, all(c) - e)
    fun clear(c: Context) = Prefs.put(c, KEY, null)
}
