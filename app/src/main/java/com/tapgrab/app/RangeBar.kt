package com.tapgrab.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** A bar with two handles that marks a part of a video or song, in seconds. */
class RangeBar(c: Context, private val total: Int, private val line: Int, private val changed: () -> Unit) : View(c) {
    var start = 0; private set
    var end = total; private set
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var first = true

    /** Keeps the part inside the length and at least one second long. */
    fun set(a: Int, b: Int) {
        start = a.coerceIn(0, maxOf(0, total - 1)); end = b.coerceIn(start + 1, maxOf(start + 1, total))
        invalidate(); changed()
    }

    private val edge get() = 14 * d
    private fun x(s: Int) = edge + (width - 2 * edge) * s / total

    override fun onDraw(c: Canvas) {
        val y = height / 2f
        paint.strokeWidth = 6 * d
        paint.color = context.getColor(line); c.drawLine(edge, y, width - edge, y, paint)
        paint.color = context.getColor(R.color.coral); c.drawLine(x(start), y, x(end), y, paint)
        for (s in listOf(start, end)) c.drawCircle(x(s), y, 12 * d, paint)
    }

    @SuppressLint("ClickableViewAccessibility") // the time buttons below do the same without dragging
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val s = ((e.x - edge) / (width - 2 * edge) * total).toInt().coerceIn(0, total)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); first = abs(s - start) < abs(s - end) || (s < start); pull(s) }
            MotionEvent.ACTION_MOVE -> pull(s)
        }
        return true
    }
    private fun pull(s: Int) = if (first) set(minOf(s, end - 1), end) else set(start, maxOf(s, start + 1))
}

/** The bar with its start and end times; tapping a time lets the person type it. */
fun Activity.rangePicker(total: Int, ink: Int, back: Int, line: Int, changed: (RangeBar) -> Unit): Pair<View, RangeBar> {
    val box = column()
    val times = row()
    fun time(title: Int): TextView {
        val cell = row().apply { background = box(back, 14); setPadding(dp(14), 0, dp(14), 0) }
        cell.addView(label(getString(title), 13f, ink).atStart(), size(0, WRAP_CONTENT, 1f))
        val value = label("", 17f, ink, true)
        cell.addView(value)
        times.addView(cell, size(0, dp(48), 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        return value
    }
    val from = time(R.string.start); val to = time(R.string.end)
    lateinit var bar: RangeBar
    bar = RangeBar(this, total, line) { from.text = Plan.clock(bar.start); to.text = Plan.clock(bar.end); changed(bar) }
    fun type(title: Int, now: Int, use: (Int) -> Unit) {
        val field = EditText(this).apply { setText(Plan.clock(now)); selectAll(); inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME; gravity = Gravity.CENTER; textSize = 24f }
        val pad = FrameLayout(this).apply { setPadding(dp(24), dp(12), dp(24), 0); addView(field) }
        AlertDialog.Builder(this).setTitle(title).setView(pad).setNegativeButton(R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> Plan.seconds(field.text.toString())?.let(use) }.show()
        field.requestFocus()
    }
    (from.parent as View).setOnClickListener { type(R.string.start, bar.start) { bar.set(it, maxOf(bar.end, it + 1)) } }
    (to.parent as View).setOnClickListener { type(R.string.end, bar.end) { bar.set(minOf(bar.start, maxOf(0, it - 1)), it) } }
    box.addView(bar, LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
    box.addView(times)
    return box to bar
}
