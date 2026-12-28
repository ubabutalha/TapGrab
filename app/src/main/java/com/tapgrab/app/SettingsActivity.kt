package com.tapgrab.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import kotlinx.coroutines.*

object About {
    const val AUTHOR = "Muhammad Abu Talha"
    const val EMAIL = "ubabutalha@gmail.com"
    const val PAGE = "https://github.com/ubabutalha/TapGrab"
    fun version(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).versionName.orEmpty()
}

/** Everything behind the three-line button. */
class SettingsActivity : Activity() {
    private val ui = MainScope()
    private lateinit var list: LinearLayout
    private var look = ""

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onDestroy() { ui.cancel(); super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        look = Prefs.look(this)
        edgeToEdge()
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(R.string.settings)))
        list = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
        page.addView(ScrollView(this).apply { addView(list) }, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
    }

    override fun onResume() { super.onResume(); if (look != Prefs.look(this)) recreate() else draw() }

    private fun draw() {
        list.removeAllViews()
        group(
            Item(R.drawable.ic_queue, R.string.queue, Queue.jobs.value.count { it.step == Job.Step.WAITING }.let { if (it > 0) getString(R.string.n_waiting, it) else "" }) { go(QueueActivity::class.java) },
            Item(R.drawable.ic_lock, R.string.vault) { go(VaultActivity::class.java) },
            Item(R.drawable.ic_stats, R.string.stats) { go(ReportActivity::class.java) },
            Item(R.drawable.ic_storage, R.string.storage) { go(StorageActivity::class.java) },
        )
        group(
            Item(R.drawable.ic_globe, R.string.language, Lang.all.first { it.code == Lang.current(this) }.name) { go(LanguageActivity::class.java) },
            Item(R.drawable.ic_theme, R.string.theme, getString(themes.first { it.first == Prefs.theme(this) }.second)) { pick(R.string.theme, themes.map { it.first to getString(it.second) }, Prefs.theme(this)) { Prefs.put(this, "theme", it); recreate() } },
            Item(R.drawable.ic_folder, R.string.folder, Store.folderName(this)) { pickFolder() },
            Item(R.drawable.ic_network, R.string.network, getString(Net.choices.first { it.first == Prefs.network(this) }.second)) { pick(R.string.network, Net.choices.map { it.first to getString(it.second) }, Prefs.network(this)) { Prefs.put(this, "network", it); draw() } },
            Item(R.drawable.ic_layers, R.string.parallel, "${Prefs.parallel(this)}") { pickParallel() },
            Item(R.drawable.ic_battery, R.string.battery, limitName(Prefs.battery(this))) { pick(R.string.battery, Guard.limits.map { "$it" to limitName(it) }, "${Prefs.battery(this)}") { Prefs.of(this).edit().putInt("battery", it.toInt()).apply(); draw(); if (Queue.ready().isNotEmpty()) DownloadService.start(this) } },
            Item(R.drawable.ic_search, R.string.search_engine, Prefs.engine(this).title) { pickEngine { draw() } },
            Item(R.drawable.ic_clip, R.string.clip_setting, getString(if (Prefs.suggestsCopied(this)) R.string.on else R.string.off)) { Prefs.of(this).edit().putBoolean("clipboard", !Prefs.suggestsCopied(this)).apply(); draw() },
            Item(R.drawable.ic_widget, R.string.widget) { if (!PasteWidget.pin(this)) toast(R.string.no_app) },
            Item(R.drawable.ic_trash, R.string.clear_cache, Formatter.formatShortFileSize(this, Store.cacheSize(this))) { clearCache() },
        )
        group(
            Item(R.drawable.ic_backup, R.string.backup, getString(R.string.backup_note)) { file(Intent.ACTION_CREATE_DOCUMENT, "application/json", 8) },
            Item(R.drawable.ic_restore, R.string.restore) { file(Intent.ACTION_OPEN_DOCUMENT, "*/*", 9) },
        )
        group(
            Item(R.drawable.ic_guide, R.string.guide) { info("guide") },
            Item(R.drawable.ic_help, R.string.faq) { info("faq") },
            Item(R.drawable.ic_update, R.string.update_check, "${getString(R.string.version)} ${About.version(this)}") { Update.checkNow(this, ui) },
            Item(R.drawable.ic_info, R.string.about, About.AUTHOR) { info("about") },
        )
    }

    private val themes = listOf("dark" to R.string.dark, "light" to R.string.light, "system" to R.string.system)

    private class Item(val icon: Int, val title: Int, val detail: String = "", val tap: () -> Unit)

    private fun group(vararg items: Item) {
        val card = column().apply { background = box(R.color.raised, 20); clipToOutline = true }
        for (i in items) {
            val line = row().apply { background = bare(); setPadding(dp(18), dp(12), dp(18), dp(12)); minimumHeight = dp(64); setOnClickListener { i.tap() } }
            line.addView(icon(i.icon, R.color.coral), dp(24), dp(24))
            val words = column()
            words.addView(label(getString(i.title), 16f).atStart())
            if (i.detail.isNotEmpty()) words.addView(label(i.detail, 13f, R.color.muted).atStart())
            line.addView(words, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(18) })
            card.addView(line)
        }
        list.addView(card, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(14) })
    }

    private fun go(a: Class<*>) = startActivity(Intent(this, a))
    private fun info(page: String) = startActivity(Intent(this, InfoActivity::class.java).putExtra("page", page))

    private fun pick(title: Int, choices: List<Pair<String, String>>, now: String, use: (String) -> Unit) {
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(choices.map { it.second }.toTypedArray(), choices.indexOfFirst { it.first == now }) { d, i -> d.dismiss(); use(choices[i].first) }.show()
    }

    private fun limitName(n: Int) = if (n == 0) getString(R.string.off) else "$n%"

    private fun pickParallel() = pick(R.string.parallel, (1..5).map { "$it" to "$it" }, "${Prefs.parallel(this)}") { n ->
        Prefs.of(this).edit().putInt("parallel", n.toInt()).apply()
        draw()
        if (n.toInt() >= 4) toast(R.string.parallel_note)
        if (Queue.ready().isNotEmpty()) DownloadService.start(this)
    }

    // ---------- Backup ----------

    @Suppress("DEPRECATION")
    private fun file(action: String, type: String, code: Int) {
        val i = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType(type)
        if (action == Intent.ACTION_CREATE_DOCUMENT) i.putExtra(Intent.EXTRA_TITLE, "TapGrab-backup.json")
        runCatching { startActivityForResult(i, code) }.onFailure { toast(R.string.no_app) }
    }

    private fun backup(to: Uri) = ui.launch {
        val ok = withContext(Dispatchers.IO) { runCatching { val text = Backup.write(this@SettingsActivity); contentResolver.openOutputStream(to, "wt")!!.use { it.write(text.toByteArray()) } }.isSuccess }
        toast(if (ok) R.string.backup_done else R.string.err_storage)
    }

    private fun restore(from: Uri) = ui.launch {
        val problem = withContext(Dispatchers.IO) { runCatching {
            // A backup is small; anything huge is another kind of file.
            val b = java.io.ByteArrayOutputStream(); val part = ByteArray(1 shl 16)
            contentResolver.openInputStream(from)!!.use { i -> while (b.size() < 50_000_000) { val n = i.read(part); if (n < 0) break; b.write(part, 0, n) } }
            Backup.read(this@SettingsActivity, b.toString("UTF-8"))
        }.exceptionOrNull() }
        toast(if (problem == null) R.string.restore_done else R.string.err_backup)
        if (problem == null) if (look != Prefs.look(this@SettingsActivity)) recreate() else draw()
    }

    // ---------- Folder ----------

    private fun pickFolder() {
        if (Prefs.of(this).getString("folder", null) == null) { chooseFolder(); return }
        AlertDialog.Builder(this).setTitle(R.string.folder).setItems(arrayOf(getString(R.string.folder) + "…", getString(R.string.folder_default))) { _, i ->
            if (i == 0) chooseFolder() else { Prefs.put(this, "folder", null); draw() }
        }.show()
    }

    private fun chooseFolder() {
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(KEEP), 7) }.onFailure { toast(R.string.no_app) }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val tree: Uri = data?.data ?: return
        if (result != RESULT_OK) return
        when (request) { 8 -> { backup(tree); return }; 9 -> { restore(tree); return } }
        runCatching { contentResolver.takePersistableUriPermission(tree, KEEP) }.onSuccess { Prefs.put(this, "folder", tree.toString()); draw() }.onFailure { toast(R.string.err_storage) }
    }

    private fun clearCache() {
        if (Engine.busy) { toast(R.string.downloading); return }
        runCatching { WebView(this).run { clearCache(true); destroy() } }
        ui.launch { withContext(Dispatchers.IO) { Store.clearCache(this@SettingsActivity) }; toast(R.string.cache_done); draw() }
    }

    private companion object { const val KEEP = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION }
}

/** All languages with a search box on top. */
class LanguageActivity : Activity() {
    private var found = Lang.all
    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        edgeToEdge()
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(R.string.language)))
        val field = row().apply { background = box(R.color.raised, 26); setPadding(dp(18), 0, dp(18), 0) }
        field.addView(icon(R.drawable.ic_search, R.color.muted), dp(22), dp(22))
        val adapter = object : BaseAdapter() {
            override fun getCount() = found.size
            override fun getItem(p: Int) = found[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, old: View?, parent: ViewGroup): View {
                val l = found[p]; val on = l.code == Lang.current(this@LanguageActivity)
                return row().apply {
                    setPadding(dp(24), dp(10), dp(24), dp(10)); minimumHeight = dp(60)
                    val words = column()
                    words.addView(label(l.name, 17f, if (on) R.color.link else R.color.cream).atStart())
                    if (l.name != l.english) words.addView(label(l.english, 13f, R.color.muted).atStart())
                    addView(words, size(0, WRAP_CONTENT, 1f))
                    if (on) addView(icon(R.drawable.ic_check, R.color.coral), dp(24), dp(24))
                }
            }
        }
        field.addView(EditText(this).apply {
            background = null; setTextColor(getColor(R.color.cream)); setHintTextColor(getColor(R.color.muted)); textSize = 16f
            hint = getString(R.string.search); setSingleLine(); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(e: Editable) { found = Lang.find(e.toString()); adapter.notifyDataSetChanged() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            })
        }, size(0, MATCH_PARENT, 1f).apply { marginStart = dp(10) })
        page.addView(field, size(MATCH_PARENT, dp(52)).apply { setMargins(dp(20), 0, dp(20), dp(8)) })
        page.addView(ListView(this).apply {
            divider = null; this.adapter = adapter
            setOnItemClickListener { _, _, p, _ -> Lang.set(this@LanguageActivity, found[p].code); finish() }
        }, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
    }
}

/** How to use, questions and answers, and about. */
class InfoActivity : Activity() {
    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        edgeToEdge()
        val which = intent.getStringExtra("page")
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(when (which) { "guide" -> R.string.guide; "faq" -> R.string.faq; else -> R.string.about })))
        val body = column().apply { setPadding(dp(24), dp(4), dp(24), dp(32)) }
        page.addView(ScrollView(this).apply { addView(body) }, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
        when (which) { "guide" -> guide(body); "faq" -> faq(body); else -> about(body) }
    }

    private fun guide(body: LinearLayout) = resources.getStringArray(R.array.guide_steps).forEachIndexed { i, step ->
        val line = row().apply { gravity = Gravity.TOP; isBaselineAligned = false }
        line.addView(label("${i + 1}", 26f, R.color.link, true).atStart(), dp(36), WRAP_CONTENT)
        line.addView(label(step, 16f).atStart().apply { setLineSpacing(0f, 1.2f) }, size(0, WRAP_CONTENT, 1f).apply { topMargin = dp(5) })
        body.addView(line, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(20) })
    }

    private fun faq(body: LinearLayout) {
        val answers = resources.getStringArray(R.array.faq_answers)
        resources.getStringArray(R.array.faq_questions).forEachIndexed { i, q ->
            body.addView(label(q, 17f, heavy = true).atStart())
            body.addView(label(answers[i], 15f, R.color.muted).atStart().apply { setLineSpacing(0f, 1.2f) }, size(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4); bottomMargin = dp(22) })
        }
    }

    private fun about(body: LinearLayout) {
        body.addView(android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_mark); background = box(R.color.coral, 24) }, size(dp(96), dp(96)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) })
        body.addView(label("TapGrab", 30f, heavy = true).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        body.addView(label("${getString(R.string.version)} ${About.version(this)}", 15f, R.color.muted).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(24) })
        fact(body, R.string.made_by, About.AUTHOR, null)
        fact(body, R.string.contact, About.EMAIL, "mailto:${About.EMAIL}")
        fact(body, R.string.official, About.PAGE.removePrefix("https://"), About.PAGE)
        fact(body, R.string.report, "GitHub Issues", "${About.PAGE}/issues")
        fact(body, R.string.license, "GNU GPL v3.0", "${About.PAGE}/blob/main/LICENSE")
        body.addView(label("youtubedl-android · yt-dlp · FFmpeg", 13f, R.color.muted).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
    }

    private fun fact(body: LinearLayout, title: Int, value: String, link: String?) {
        body.addView(column().apply {
            background = box(R.color.raised, 16); setPadding(dp(18), dp(12), dp(18), dp(12))
            addView(label(getString(title), 13f, R.color.muted).atStart())
            addView(label(value, 16f, if (link != null) R.color.link else R.color.cream).atStart())
            if (link != null) setOnClickListener { openLink(link) }
        }, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) })
    }
}
