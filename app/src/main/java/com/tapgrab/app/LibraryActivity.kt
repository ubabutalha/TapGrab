package com.tapgrab.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import kotlinx.coroutines.*

class LibraryActivity : Activity() {
    private val ui = MainScope()
    private var kind = Kind.VIDEO
    private var items = emptyList<Saved>()
    private val tabs = mutableMapOf<Kind, TextView>()
    private lateinit var empty: TextView
    private lateinit var chips: LinearLayout
    private var everything = emptyList<Saved>()
    private var site: String? = null

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onDestroy() { ui.cancel(); super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        edgeToEdge()
        kind = Kind.valueOf(intent.getStringExtra("kind") ?: "VIDEO")
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(R.string.library), icon(R.drawable.ic_lock).apply {
            background = bare(); contentDescription = getString(R.string.vault); setOnClickListener { startActivity(Intent(this@LibraryActivity, VaultActivity::class.java)) }
        }))
        val bar = row()
        for (k in Kind.entries) {
            val t = label(getString(k.title()), 15f).apply { gravity = Gravity.CENTER; setOnClickListener { kind = k; site = null; load() } }
            tabs[k] = t
            bar.addView(t, size(0, dp(48), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        page.addView(bar, size(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(12), 0, dp(12), dp(8)) })
        chips = row().apply { setPadding(dp(16), dp(4), dp(16), dp(8)) }
        page.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        val body = FrameLayout(this)
        val list = ListView(this).apply { divider = null; adapter = this@LibraryActivity.adapter }
        empty = label(getString(R.string.empty), 16f, R.color.muted).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        body.addView(list, MATCH_PARENT, MATCH_PARENT)
        body.addView(empty, MATCH_PARENT, MATCH_PARENT)
        page.addView(body, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
    }

    private fun load() {
        for ((k, t) in tabs) {
            t.background = box(if (k == kind) R.color.coral else R.color.raised, 16)
            t.setTextColor(getColor(if (k == kind) R.color.ink else R.color.cream))
        }
        ui.launch { show(withContext(Dispatchers.IO) { Store.list(this@LibraryActivity, kind) }) }
    }

    fun show(found: List<Saved>) {
        everything = found
        // Sites with the most files first; files from before version 1.3 have no site.
        val sites = found.groupingBy { it.site }.eachCount().toList().sortedWith(compareBy({ it.first.isEmpty() }, { -it.second })).map { it.first }
        if (site !in sites) site = null
        chips.removeAllViews()
        if (sites.any { it.isNotEmpty() }) for (s in listOf<String?>(null) + sites) {
            val on = s == site
            chips.addView(label(if (s == null) getString(R.string.all) else s.ifEmpty { getString(R.string.other) }, 14f, if (on) R.color.ink else R.color.cream).apply {
                gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0); background = box(if (on) R.color.coral else R.color.raised, 20); isSelected = on
                setOnClickListener { site = s; show(everything) }
            }, size(WRAP_CONTENT, dp(40)).apply { marginEnd = dp(8) })
        }
        items = found.filter { site == null || it.site == site }
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    override fun onResume() { super.onResume(); load() }

    private fun menu(s: Saved) {
        if (!s.here) {
            val again = if (s.link.isEmpty()) emptyList() else listOf(R.string.again to { again(s) })
            val lines = again + (R.string.remove to { Store.delete(this, s); load() })
            AlertDialog.Builder(this).setTitle(s.name).setItems(lines.map { getString(it.first) }.toTypedArray()) { _, i -> lines[i].second() }.show()
            return
        }
        val lines = buildList<Pair<Int, () -> Unit>> {
            add(R.string.open to { openFile(s.uri, s.mime) })
            add(R.string.share to { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(s.mime).putExtra(Intent.EXTRA_STREAM, s.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) })
            if (kind != Kind.IMAGE) add(R.string.ringtone to { startActivity(Intent(this@LibraryActivity, RingtoneActivity::class.java).setData(s.uri).putExtra("name", s.name)) })
            add(R.string.vault_move to { VaultActivity.moving = s to kind; startActivity(Intent(this@LibraryActivity, VaultActivity::class.java)) })
            add(R.string.delete to {
                AlertDialog.Builder(this@LibraryActivity).setMessage(R.string.delete_ask).setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.delete) { _, _ -> Store.delete(this@LibraryActivity, s); load() }.show()
            })
        }
        AlertDialog.Builder(this).setTitle(s.name).setItems(lines.map { getString(it.first) }.toTypedArray()) { _, i -> lines[i].second() }.show()
    }

    /** A restored entry: its file is not on this phone, but its link is known. */
    private fun again(s: Saved) = startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, s.link))

    /** Size, then the day and the exact time the file was downloaded. */
    private fun facts(s: Saved) = Formatter.formatShortFileSize(this, s.size) + " · " +
        DateUtils.formatDateTime(this, s.seconds * 1000, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH) + " · " +
        DateUtils.formatDateTime(this, s.seconds * 1000, DateUtils.FORMAT_SHOW_TIME)

    private val adapter = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(p: Int) = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, old: View?, parent: ViewGroup): View {
            val s = items[p]
            val r = row().apply { setPadding(dp(16), dp(8), dp(8), dp(8)) }
            val thumb = icon(kind.icon()).apply { background = box(R.color.raised, 12); clipToOutline = true }
            r.addView(thumb, dp(84), dp(60))
            val words = column()
            words.addView(label(s.name, 15f).atStart().apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            words.addView(label(facts(s), 13f, R.color.muted).atStart())
            r.addView(words, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14); marginEnd = dp(4) })
            r.addView(icon(R.drawable.ic_more, R.color.muted).apply { background = bare(); contentDescription = getString(R.string.settings); setOnClickListener { menu(s) } }, dp(48), dp(48))
            if (!s.here) { r.alpha = .6f; if (s.link.isNotEmpty()) words.addView(label(getString(R.string.again), 14f, R.color.link, true).atStart()) }
            r.setOnClickListener { if (s.here) openFile(s.uri, s.mime) else menu(s) }
            r.setOnLongClickListener { menu(s); true }
            if (kind != Kind.MUSIC && s.here) ui.launch {
                val bmp = withContext(Dispatchers.IO) { runCatching { contentResolver.loadThumbnail(s.uri, Size(336, 240), null) }.getOrNull() }
                if (bmp != null) { thumb.imageTintList = null; thumb.scaleType = ImageView.ScaleType.CENTER_CROP; thumb.setImageBitmap(bmp) }
            }
            return r
        }
    }
}
