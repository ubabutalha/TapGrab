package com.tapgrab.app

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RemoteViews
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.*
import java.security.MessageDigest
import java.util.Calendar

private val shades = mapOf(Kind.VIDEO to R.color.coral, Kind.MUSIC to R.color.gold, Kind.IMAGE to R.color.mint)

private fun Context.dot(color: Int) = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(getColor(color)) } }

/** One line that shows how the kinds share the whole. */
private fun Context.shareBar(parts: Map<Kind, Long>) = LinearLayout(this).apply {
    background = box(R.color.line, 9); clipToOutline = true
    if (parts.values.sum() > 0) for ((k, n) in parts) if (n > 0) addView(View(context).apply { setBackgroundColor(getColor(shades[k]!!)) }, size(0, MATCH_PARENT, n.toFloat()))
}

private fun Context.kindLine(k: Kind, value: String) = row().apply {
    addView(dot(shades[k]!!), dp(12), dp(12))
    addView(label(getString(k.title()), 16f).atStart(), size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
    addView(label(value, 16f, heavy = true))
}

/** How many files came from where this month, and how much data that took. */
class ReportActivity : Activity() {
    private val ui = MainScope()
    private lateinit var body: LinearLayout
    private var month = Log.month()

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onDestroy() { ui.cancel(); super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        edgeToEdge()
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(R.string.stats)))
        body = column().apply { setPadding(dp(20), 0, dp(20), dp(24)) }
        page.addView(ScrollView(this).apply { addView(body) }, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
        load()
    }

    private fun load() { ui.launch { val m = month; show(m, withContext(Dispatchers.IO) { Log.report(this@ReportActivity, m) }) } }

    fun show(m: Int, r: Log.Month) {
        body.removeAllViews()
        val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        fun arrow(by: Int) = icon(R.drawable.ic_back).apply {
            background = bare(); scaleX = if ((by < 0) != rtl) 1f else -1f
            contentDescription = title(Log.shift(m, by)); setOnClickListener { month = Log.shift(m, by); load() }
            if (by > 0 && m >= Log.month()) visibility = View.INVISIBLE
        }
        val head = row()
        head.addView(arrow(-1), dp(48), dp(48))
        head.addView(label(title(m), 18f, heavy = true).apply { gravity = Gravity.CENTER }, size(0, WRAP_CONTENT, 1f))
        head.addView(arrow(1), dp(48), dp(48))
        body.addView(head, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) })

        val big = row()
        fun number(value: String, name: Int) = big.addView(column().apply {
            background = box(R.color.raised, 20); setPadding(dp(18), dp(16), dp(18), dp(16))
            addView(label(value, 28f, heavy = true).atStart().apply { maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(16, 28, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }, MATCH_PARENT, dp(38))
            addView(label(getString(name), 14f, R.color.muted).atStart())
        }, size(0, WRAP_CONTENT, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        number(r.total.toString(), R.string.files)
        number(Formatter.formatShortFileSize(this, r.bytes), R.string.data_used)
        body.addView(big)

        if (r.total == 0) { body.addView(label(getString(R.string.empty), 16f, R.color.muted).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, dp(160))); return }
        body.addView(shareBar(r.files.mapValues { it.value.toLong() }), size(MATCH_PARENT, dp(18)).apply { setMargins(dp(4), dp(24), dp(4), dp(8)) })
        for (k in Kind.entries) body.addView(kindLine(k, "${r.files[k]}"), size(MATCH_PARENT, dp(36)).apply { setMargins(dp(4), 0, dp(4), 0) })

        body.addView(label(getString(R.string.by_site), 14f, R.color.muted, true).atStart(), size(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(4), dp(22), dp(4), dp(6)) })
        val most = r.sites.maxOf { it.second }
        for ((site, n) in r.sites) {
            val line = column().apply { setPadding(dp(4), dp(8), dp(4), dp(8)) }
            val words = row()
            words.addView(label(site.ifEmpty { getString(R.string.other) }, 16f).atStart().apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, size(0, WRAP_CONTENT, 1f))
            words.addView(label("$n", 16f, heavy = true))
            line.addView(words)
            line.addView(LinearLayout(this).apply {
                background = box(R.color.raised, 4); clipToOutline = true
                addView(View(context).apply { setBackgroundColor(getColor(R.color.coral)) }, size(0, MATCH_PARENT, n.toFloat())); addView(View(context), size(0, MATCH_PARENT, (most - n).toFloat()))
            }, size(MATCH_PARENT, dp(8)).apply { topMargin = dp(6) })
            body.addView(line)
        }
    }

    private fun title(m: Int) = Calendar.getInstance().apply { clear(); set(m / 100, m % 100 - 1, 1) }.timeInMillis
        .let { DateUtils.formatDateTime(this, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_SHOW_YEAR) }
}

/** What the downloads take up, with two ways to make room. */
class StorageActivity : Activity() {
    private val ui = MainScope()
    private lateinit var body: LinearLayout

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onDestroy() { ui.cancel(); super.onDestroy() }
    override fun onResume() {
        super.onResume()
        ui.launch { show(withContext(Dispatchers.IO) { Kind.entries.associateWith { k -> Store.list(this@StorageActivity, k).filter { it.here }.sumOf { it.size } } }, StatFs(Environment.getExternalStorageDirectory().path).availableBytes) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        edgeToEdge()
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(R.string.storage)))
        body = column().apply { setPadding(dp(20), dp(4), dp(20), dp(24)) }
        page.addView(ScrollView(this).apply { addView(body) }, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
    }

    fun show(used: Map<Kind, Long>, free: Long) {
        body.removeAllViews()
        body.addView(label(Formatter.formatShortFileSize(this, used.values.sum()), 40f, heavy = true).atStart())
        body.addView(label(getString(R.string.free, Formatter.formatShortFileSize(this, free)), 15f, R.color.muted).atStart())
        body.addView(shareBar(used), size(MATCH_PARENT, dp(18)).apply { topMargin = dp(20); bottomMargin = dp(12) })
        for (k in Kind.entries) body.addView(kindLine(k, Formatter.formatShortFileSize(this, used[k] ?: 0)), size(MATCH_PARENT, dp(40)))
        for ((text, same) in listOf(R.string.old_files to false, R.string.same_files to true))
            body.addView(row().apply {
                background = box(R.color.raised, 20); setPadding(dp(18), 0, dp(18), 0)
                addView(icon(if (same) R.drawable.ic_copy else R.drawable.ic_clock, R.color.coral), dp(24), dp(24))
                addView(label(getString(text), 16f).atStart(), size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(16) })
                setOnClickListener { startActivity(Intent(this@StorageActivity, CleanActivity::class.java).putExtra("same", same)) }
            }, size(MATCH_PARENT, dp(64)).apply { topMargin = if (same) dp(10) else dp(24) })
    }
}

/** Tick files to delete: old ones, or copies of the same file. */
class CleanActivity : Activity() {
    private val ui = MainScope()
    private var items = emptyList<Pair<Saved, Kind>>()
    private val chosen = mutableSetOf<Int>()
    private lateinit var go: TextView
    private lateinit var note: TextView

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onDestroy() { ui.cancel(); super.onDestroy() }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(p: Int) = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, old: View?, parent: ViewGroup): View = row().apply {
            val (s, k) = items[p]; val on = p in chosen
            setPadding(dp(24), dp(10), dp(24), dp(10)); minimumHeight = dp(64)
            addView(tick(on), dp(28), dp(28))
            val words = column()
            words.addView(label(s.name, 15f).atStart().apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE })
            words.addView(label(Formatter.formatShortFileSize(context, s.size) + " · " + DateUtils.formatDateTime(context, s.seconds * 1000, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH), 13f, R.color.muted).atStart())
            addView(words, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(16); marginEnd = dp(12) })
            addView(icon(k.icon(), R.color.muted), dp(20), dp(20))
            isSelected = on
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        edgeToEdge()
        val same = intent.getBooleanExtra("same", false)
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(if (same) R.string.same_files else R.string.old_files)))
        note = label(getString(R.string.checking), 16f, R.color.muted).apply { gravity = Gravity.CENTER }
        page.addView(note, size(MATCH_PARENT, dp(200)))
        page.addView(ListView(this).apply {
            divider = null; adapter = this@CleanActivity.adapter
            setOnItemClickListener { _, _, p, _ -> if (!chosen.remove(p)) chosen.add(p); this@CleanActivity.adapter.notifyDataSetChanged(); count() }
        }, size(MATCH_PARENT, 0, 1f))
        go = label("", 17f, R.color.ink, true).apply { gravity = Gravity.CENTER; background = box(R.color.coral, 18); setOnClickListener { ask() } }
        page.addView(go, size(MATCH_PARENT, dp(56)).apply { setMargins(dp(20), dp(10), dp(20), dp(16)) })
        setContentView(page)
        count()
        ui.launch {
            val all = withContext(Dispatchers.IO) { Kind.entries.flatMap { k -> Store.list(this@CleanActivity, k).filter { it.here }.map { it to k } } }
            if (same) withContext(Dispatchers.IO) { copies(all) { contentResolver.openInputStream(it.uri) } }.let { groups ->
                // The first of each group stays; its copies are ticked.
                show(groups.flatten(), groups.flatMap { g -> List(g.size) { it > 0 } }.withIndex().filter { it.value }.map { it.index }.toSet())
            } else show(old(all, System.currentTimeMillis() / 1000), emptySet())
        }
    }

    fun show(found: List<Pair<Saved, Kind>>, ticked: Set<Int>) {
        items = found; chosen.clear(); chosen.addAll(ticked)
        note.setText(R.string.empty); note.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged(); count()
    }

    private fun count() { go.text = getString(R.string.delete_n, chosen.size); go.alpha = if (chosen.isEmpty()) .5f else 1f }

    private fun ask() {
        if (chosen.isEmpty()) return
        AlertDialog.Builder(this).setMessage(getString(R.string.delete_many, chosen.size)).setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.delete) { _, _ ->
            val picked = chosen.map { items[it].first }
            ui.launch { withContext(Dispatchers.IO) { picked.forEach { Store.delete(this@CleanActivity, it) } }; finish() }
        }.show()
    }

    companion object {
        fun old(all: List<Pair<Saved, Kind>>, now: Long) = all.filter { now - it.first.seconds > 30 * 86_400 }.sortedBy { it.first.seconds }

        /** Groups of files with exactly the same contents, oldest first. */
        fun copies(all: List<Pair<Saved, Kind>>, open: (Saved) -> java.io.InputStream?): List<List<Pair<Saved, Kind>>> =
            all.groupBy { it.first.size }.values.filter { it.size > 1 && it[0].first.size > 0 }.flatMap { alike ->
                alike.groupBy { (s, _) -> runCatching {
                    val d = MessageDigest.getInstance("SHA-256"); val b = ByteArray(1 shl 16)
                    open(s)!!.use { i -> while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
                    d.digest().joinToString("") { "%02x".format(it) }
                    // A file that cannot be read is never called a copy.
                }.getOrElse { _ -> s.uri.toString() } }.values.filter { it.size > 1 }
            }.map { g -> g.sortedBy { it.first.seconds } }
    }
}

/** One tap on the home screen: opens TapGrab, which reads the copied link right away. */
class PasteWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val open = Intent(c, MainActivity::class.java).setAction(PASTE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val v = RemoteViews(c.packageName, R.layout.widget)
        v.setOnClickPendingIntent(R.id.widget, PendingIntent.getActivity(c, 9, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        ids.forEach { m.updateAppWidget(it, v) }
    }

    companion object {
        const val PASTE = "com.tapgrab.app.PASTE"
        /** Asks the home screen to place the widget; false when it cannot. */
        fun pin(c: Context) = AppWidgetManager.getInstance(c).run { isRequestPinAppWidgetSupported && requestPinAppWidget(ComponentName(c, PasteWidget::class.java), null, null) }
    }
}
