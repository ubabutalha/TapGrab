package com.tapgrab.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.min

/** The big round button. Its face shows an arrow, a percentage, or a tick; the cup around it fills with progress. */
class Orb(c: Context) : View(c) {
    enum class Face { ARROW, BUSY, PERCENT, TICK }

    var face = Face.ARROW; private set
    private var percent = 0
    private var spin = 0f
    private val d = resources.displayMetrics.density
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.coral) }
    private val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c.getColor(R.color.ground); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val ring = Paint(dark)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = c.getColor(R.color.ground); textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
    }
    private val oval = RectF(); private val path = Path()
    private val turner = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1100; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { spin = it.animatedValue as Float; invalidate() }
    }

    init { isClickable = true; isFocusable = true; contentDescription = c.getString(R.string.paste) }

    fun show(f: Face, p: Int = 0) {
        face = f; percent = p
        if (f == Face.BUSY) { if (!turner.isStarted) turner.start() } else turner.cancel()
        invalidate()
    }

    override fun onDetachedFromWindow() { turner.cancel(); super.onDetachedFromWindow() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> animate().scaleX(.93f).scaleY(.93f).setDuration(90).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(OvershootInterpolator(3f)).start()
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(cx, cy) - 8 * d
        val inner = r * .8f
        // Resting state is an open cup; while working it closes into a full progress ring.
        ring.strokeWidth = 9 * d
        oval.set(cx - r, cy - r, cx + r, cy + r)
        ring.color = context.getColor(R.color.line)
        when (face) {
            Face.ARROW -> { ring.color = context.getColor(R.color.cream); c.drawArc(oval, 20f, 140f, false, ring) }
            Face.BUSY -> { c.drawArc(oval, 0f, 360f, false, ring); ring.color = context.getColor(R.color.cream); c.drawArc(oval, spin, 90f, false, ring) }
            Face.PERCENT -> { c.drawArc(oval, 0f, 360f, false, ring); ring.color = context.getColor(R.color.cream); c.drawArc(oval, -90f, percent * 3.6f, false, ring) }
            Face.TICK -> { ring.color = context.getColor(R.color.cream); c.drawArc(oval, 0f, 360f, false, ring) }
        }
        c.drawCircle(cx, cy, inner, disc)
        dark.strokeWidth = r * .11f
        path.reset()
        when (face) {
            Face.PERCENT -> { text.textSize = r * .5f; c.drawText("$percent%", cx, cy - (text.ascent() + text.descent()) / 2, text) }
            Face.TICK -> { path.moveTo(cx - r * .27f, cy + r * .02f); path.lineTo(cx - r * .07f, cy + r * .22f); path.lineTo(cx + r * .29f, cy - r * .2f); c.drawPath(path, dark) }
            else -> {
                path.moveTo(cx, cy - r * .32f); path.lineTo(cx, cy + r * .3f)
                path.moveTo(cx - r * .27f, cy + r * .05f); path.lineTo(cx, cy + r * .32f); path.lineTo(cx + r * .27f, cy + r * .05f)
                c.drawPath(path, dark)
            }
        }
    }
}
