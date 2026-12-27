package com.tapgrab.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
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

fun Activity.openFile(uri: Uri, mime: String) {
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { startActivity(i) }.onFailure { Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show() }
}

class LibraryActivity : Activity() {
    private val ui = MainScope()
    private var kind = Kind.VIDEO
    private var items = emptyList<Saved>()
    private val tabs = mutableMapOf<Kind, TextView>()
    private lateinit var empty: TextView

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onDestroy() { ui.cancel(); super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        kind = Kind.valueOf(intent.getStringExtra("kind") ?: "VIDEO")
        val page = column().apply { padForBars() }
        val top = row()
        top.addView(icon(R.drawable.ic_back).apply {
            background = box(R.color.ground, 24); scaleX = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
            contentDescription = getString(R.string.cancel); setOnClickListener { finish() }
        }, dp(48), dp(48))
        top.addView(label(getString(R.string.library), 24f, heavy = true).apply { setPadding(dp(8), 0, dp(8), 0) })
        page.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(8), dp(12), dp(16), dp(12)) })

        val bar = row()
        for (k in Kind.entries) {
            val t = label(getString(k.title()), 15f).apply { gravity = Gravity.CENTER; setOnClickListener { kind = k; load() } }
            tabs[k] = t
            bar.addView(t, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        page.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(12), 0, dp(12), dp(8)) })

        val body = FrameLayout(this)
        val list = ListView(this).apply { divider = null; adapter = this@LibraryActivity.adapter }
        empty = label(getString(R.string.empty), 16f, R.color.muted).apply { gravity = Gravity.CENTER }
        body.addView(list, MATCH_PARENT, MATCH_PARENT)
        body.addView(empty, MATCH_PARENT, MATCH_PARENT)
        page.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(page)
        load()
    }

    private fun load() {
        for ((k, t) in tabs) {
            t.background = box(if (k == kind) R.color.coral else R.color.raised, 16)
            t.setTextColor(getColor(if (k == kind) R.color.ground else R.color.cream))
        }
        ui.launch {
            items = withContext(Dispatchers.IO) { Store.list(this@LibraryActivity, kind) }
            empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            adapter.notifyDataSetChanged()
        }
    }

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
            words.addView(label(s.name, 15f).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
            words.addView(label(Formatter.formatShortFileSize(this@LibraryActivity, s.size) + " · " +
                DateUtils.formatDateTime(this@LibraryActivity, s.seconds * 1000, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH), 13f, R.color.muted))
            r.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14); marginEnd = dp(4) })
            r.addView(icon(R.drawable.ic_share, R.color.muted).apply {
                contentDescription = getString(R.string.share)
                setOnClickListener {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(s.mime).putExtra(Intent.EXTRA_STREAM, s.uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
                }
            }, dp(48), dp(48))
            r.setOnClickListener { openFile(s.uri, s.mime) }
            r.setOnLongClickListener {
                AlertDialog.Builder(this@LibraryActivity).setMessage(R.string.delete_ask).setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.delete) { _, _ -> runCatching { contentResolver.delete(s.uri, null, null) }; load() }.show(); true
            }
            if (kind != Kind.MUSIC) ui.launch {
                val bmp = withContext(Dispatchers.IO) { runCatching { contentResolver.loadThumbnail(s.uri, Size(336, 240), null) }.getOrNull() }
                if (bmp != null) { thumb.imageTintList = null; thumb.scaleType = ImageView.ScaleType.CENTER_CROP; thumb.setImageBitmap(bmp) }
            }
            return r
        }
    }
}
