package com.tapgrab.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Context.label(s: CharSequence, sp: Float, color: Int = R.color.cream, heavy: Boolean = false) = TextView(this).apply {
    text = s; textSize = sp; setTextColor(getColor(color))
    typeface = Typeface.create(if (heavy) "sans-serif-black" else "sans-serif-medium", Typeface.NORMAL)
}

fun Context.icon(res: Int, tint: Int = R.color.cream) = ImageView(this).apply {
    setImageResource(res); imageTintList = ColorStateList.valueOf(getColor(tint)); scaleType = ImageView.ScaleType.CENTER_INSIDE
}

fun Context.box(color: Int, radius: Int): RippleDrawable {
    val shape = GradientDrawable().apply { setColor(getColor(color)); cornerRadius = dp(radius).toFloat() }
    return RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, shape)
}

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

fun Kind.icon() = when (this) { Kind.VIDEO -> R.drawable.ic_video; Kind.MUSIC -> R.drawable.ic_music; Kind.IMAGE -> R.drawable.ic_image }
fun Kind.title() = when (this) { Kind.VIDEO -> R.string.video; Kind.MUSIC -> R.string.music; Kind.IMAGE -> R.string.image }

/** Keeps content clear of the status and navigation bars. */
fun View.padForBars() = setOnApplyWindowInsetsListener { v, i ->
    @Suppress("DEPRECATION") v.setPadding(0, i.systemWindowInsetTop, 0, i.systemWindowInsetBottom); i
}
