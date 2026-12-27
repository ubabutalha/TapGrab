package com.tapgrab.app

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.TimePickerDialog
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import java.util.Calendar

fun Kind.chooserTitle() = when (this) { Kind.VIDEO -> R.string.video; Kind.MUSIC -> R.string.audio; Kind.IMAGE -> R.string.thumbnail }

/**
 * The pop-up after a link was read. A picture or sound link goes straight to its formats;
 * a video first asks whether the video, its sound or its thumbnail is wanted.
 */
class Chooser(private val a: Activity, private val m: Media, private val done: (Choice, Long) -> Unit) {
    private val body = a.column().apply { setPadding(a.dp(20), a.dp(22), a.dp(20), a.dp(24)) }
    private val dialog: Dialog = a.sheet(body)
    private var cut = false
    private var start = 0
    private var end = m.seconds
    private var sub: Sub? = null
    private var at = 0L

    fun show(): Dialog {
        when { m.isVideo -> ask(); m.hasAudio -> formats(Kind.MUSIC); else -> formats(Kind.IMAGE) }
        dialog.show()
        return dialog
    }

    private fun head(back: Boolean) {
        body.removeAllViews()
        val line = a.row()
        if (back) line.addView(a.icon(R.drawable.ic_back, R.color.ink).apply {
            background = a.bare(); contentDescription = a.getString(R.string.cancel)
            scaleX = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f; setOnClickListener { ask() }
        }, a.dp(48), a.dp(48))
        line.addView(a.label(m.title, 16f, R.color.ink).atStart().apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(a.dp(4), 0, a.dp(4), 0) }, size(0, WRAP_CONTENT, 1f))
        body.addView(line)
    }

    private fun ask() {
        head(false)
        body.addView(a.label(a.getString(R.string.choose), 22f, R.color.ink, true).atStart().apply { setPadding(a.dp(4), a.dp(14), a.dp(4), a.dp(6)) })
        val kinds = listOfNotNull(Kind.VIDEO, if (m.hasAudio) Kind.MUSIC else null, if (m.images.isNotEmpty()) Kind.IMAGE else null)
        val line = a.row()
        for (k in kinds) {
            val first = k == Kind.VIDEO
            line.addView(a.column().apply {
                gravity = Gravity.CENTER; background = a.box(if (first) R.color.coral else R.color.ink, 22); setOnClickListener { formats(k) }
                val tone = if (first) R.color.ink else R.color.paper
                addView(a.icon(k.icon(), tone), a.dp(34), a.dp(34))
                addView(a.label(a.getString(k.chooserTitle()), 15f, tone, true).apply { gravity = Gravity.CENTER; maxLines = 2; setPadding(a.dp(6), a.dp(12), a.dp(6), 0) })
            }, size(0, a.dp(132), 1f).apply { setMargins(a.dp(4), 0, a.dp(4), 0) })
        }
        body.addView(line, size(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = a.dp(8) })
    }

    private fun formats(kind: Kind) {
        head(m.isVideo)
        val canCut = kind != Kind.IMAGE && m.seconds > 1
        val chips = a.row()
        fun chip(text: String, on: Boolean, tap: () -> Unit) = chips.addView(a.pill(text, on, tap), size(WRAP_CONTENT, a.dp(40)).apply { marginEnd = a.dp(8) })
        if (canCut) chip(a.getString(R.string.cut) + if (cut) "  ✓" else "", cut) { cut = !cut; formats(kind) }
        if (kind == Kind.VIDEO && m.subs.isNotEmpty() && !cut) chip("${a.getString(R.string.subs)}: ${sub?.name ?: a.getString(R.string.none)}", sub != null) { pickSub { formats(kind) } }
        chip("${a.getString(R.string.`when`)}: ${if (at == 0L) a.getString(R.string.now) else a.clockTime(at)}", at != 0L) { pickTime { formats(kind) } }
        body.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, size(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = a.dp(12); bottomMargin = a.dp(4) })
        if (canCut && cut) {
            val (view, bar) = a.rangePicker(m.seconds, R.color.ink, R.color.sand, R.color.sand) { start = it.start; end = it.end }
            bar.set(start, end)
            body.addView(view, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = a.dp(6) })
        }
        rows(kind).forEachIndexed { i, (name, detail, choice) ->
            body.addOption(a.option(kind.icon(), name, detail, i == 0) {
                dialog.dismiss()
                val part = canCut && cut && (start > 0 || end < m.seconds)
                done(choice.copy(start = if (part) start else 0, end = if (part) end else 0, sub = if (kind == Kind.VIDEO && !part) sub?.code.orEmpty() else ""), at)
            })
        }
    }

    /** Name, detail and result of each line; the first line is always the best one. */
    private fun rows(kind: Kind): List<Triple<String, String, Choice>> = when (kind) {
        Kind.VIDEO -> m.qualities.map { q ->
            // A cut is smaller than the whole file, so the full size would mislead.
            val detail = listOfNotNull(if (q.width > 0) "${q.width} × ${q.height}" else null, if (q.fast) "60 fps" else null, if (q.bytes > 0 && !cut) "≈ " + Formatter.formatShortFileSize(a, q.bytes) else null)
            Triple(q.label.ifEmpty { a.getString(R.string.original) }, detail.joinToString(" · "), Choice(kind, q.width, q.height))
        }
        Kind.MUSIC -> soundRows(a, m.audioDetail)
        Kind.IMAGE -> {
            val copies = m.images.first()
            val sizes = if (m.images.size > 1) emptyList() else copies.withIndex().filter { it.value.w > 0 }.distinctBy { it.value.w to it.value.h }.sortedByDescending { it.value.w }
            val detail = if (m.images.size > 1) "× ${m.images.size}" else sizes.firstOrNull()?.value?.let { "${it.w} × ${it.h}" }.orEmpty()
            listOf(Triple(a.getString(R.string.original), detail, Choice(kind))) +
                listOf("jpg", "png", "webp").map { Triple(it.uppercase(), detail, Choice(kind, format = it)) } +
                sizes.drop(1).take(4).map { (i, p) -> Triple("${p.w} × ${p.h}", "", Choice(kind, from = i)) }
        }
    }

    private fun pickSub(then: () -> Unit) {
        val names = listOf(a.getString(R.string.none)) + m.subs.map { it.name + if (it.auto) " (${a.getString(R.string.auto_made)})" else "" }
        AlertDialog.Builder(a).setTitle(R.string.subs).setSingleChoiceItems(names.toTypedArray(), m.subs.indexOf(sub) + 1) { d, i -> d.dismiss(); sub = m.subs.getOrNull(i - 1); then() }.show()
    }

    private fun pickTime(then: () -> Unit) = a.pickStart(at) { at = it; then() }
}

fun soundRows(a: Activity, detail: String) = listOf(Triple(a.getString(R.string.original), detail, Choice(Kind.MUSIC))) +
    Plan.MP3.map { Triple("MP3", "$it kbps", Choice(Kind.MUSIC, format = "mp3", kbps = it)) } +
    Triple("M4A", "", Choice(Kind.MUSIC, format = "m4a")) + Triple("WAV", "", Choice(Kind.MUSIC, format = "wav")) +
    Triple(a.getString(R.string.smallest), "", Choice(Kind.MUSIC, smallest = true))

fun Activity.clockTime(at: Long): String = DateUtils.formatDateTime(this, at, DateUtils.FORMAT_SHOW_TIME)

/** Asks for a start time; 0 means now. A time that already passed today means tomorrow. */
fun Activity.pickStart(current: Long, use: (Long) -> Unit) {
    val now = Calendar.getInstance()
    val shown = Calendar.getInstance().apply { if (current > 0) timeInMillis = current }
    TimePickerDialog(this, { _, h, min ->
        val t = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (t <= now) t.add(Calendar.DAY_OF_YEAR, 1)
        use(t.timeInMillis)
    }, shown.get(Calendar.HOUR_OF_DAY), shown.get(Calendar.MINUTE), DateFormat.is24HourFormat(this)).apply {
        setButton(TimePickerDialog.BUTTON_NEUTRAL, getString(R.string.now)) { _, _ -> use(0) }
    }.show()
}
