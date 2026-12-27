package com.tapgrab.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Context.label(s: CharSequence, sp: Float, color: Int = R.color.cream, heavy: Boolean = false) = TextView(this).apply {
    text = s; textSize = sp; setTextColor(getColor(color)); textAlignment = View.TEXT_ALIGNMENT_GRAVITY
    typeface = Typeface.create(if (heavy) "sans-serif-black" else "sans-serif-medium", Typeface.NORMAL)
}

/** Text that hugs the reading side, also when Latin text sits in a right-to-left screen. */
fun TextView.atStart() = apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }

fun Context.icon(res: Int, tint: Int = R.color.cream) = ImageView(this).apply {
    setImageResource(res); imageTintList = ColorStateList.valueOf(getColor(tint)); scaleType = ImageView.ScaleType.CENTER_INSIDE
}

fun Context.box(color: Int, radius: Int): RippleDrawable {
    val shape = GradientDrawable().apply { setColor(getColor(color)); cornerRadius = dp(radius).toFloat() }
    return RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, shape)
}

/** A see-through button background that still shows the touch. */
fun Context.bare() = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(24).toFloat() })

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
fun size(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

fun Kind.icon() = when (this) { Kind.VIDEO -> R.drawable.ic_video; Kind.MUSIC -> R.drawable.ic_music; Kind.IMAGE -> R.drawable.ic_image }
fun Kind.title() = when (this) { Kind.VIDEO -> R.string.video; Kind.MUSIC -> R.string.music; Kind.IMAGE -> R.string.image }

/** Keeps content clear of the status bar, navigation bar and keyboard. */
fun View.padForBars() = setOnApplyWindowInsetsListener { v, i ->
    @Suppress("DEPRECATION") v.setPadding(0, i.systemWindowInsetTop, 0, i.systemWindowInsetBottom); i
}

fun Activity.edgeToEdge() {
    @Suppress("DEPRECATION")
    window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
}

fun Activity.backButton() = icon(R.drawable.ic_back).apply {
    background = bare(); contentDescription = getString(android.R.string.cancel)
    scaleX = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
    setOnClickListener { finish() }
}

/** Every inner page starts with a back arrow and its title. */
fun Activity.titleBar(title: String) = row().apply {
    setPadding(dp(8), dp(12), dp(16), dp(12))
    addView(backButton(), dp(48), dp(48))
    addView(label(title, 24f, heavy = true).atStart().apply { setPadding(dp(8), 0, dp(8), 0) }, size(0, WRAP_CONTENT, 1f))
}

/** A cream sheet that slides up from the bottom. */
fun Activity.sheet(content: View): Dialog {
    val r = dp(28).toFloat()
    val frame = ScrollView(this).apply {
        background = GradientDrawable().apply { setColor(getColor(R.color.cream)); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        clipToOutline = true
        addView(content)
    }
    return Dialog(this).apply {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(frame)
        window!!.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); setLayout(MATCH_PARENT, WRAP_CONTENT); setGravity(Gravity.BOTTOM)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
    }
}

/** Small selectable pill used for tabs and filters on the cream sheet. */
fun Context.pill(text: String, on: Boolean, tap: () -> Unit) = label(text, 14f, if (on) R.color.cream else R.color.ground).apply {
    gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    background = box(if (on) R.color.ground else R.color.sand, 20); isSelected = on
    setOnClickListener { tap() }
}

fun Context.toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

fun Activity.openLink(url: String) {
    val action = if (url.startsWith("mailto:")) Intent.ACTION_SENDTO else Intent.ACTION_VIEW
    runCatching { startActivity(Intent(action, Uri.parse(url))) }.onFailure { toast(R.string.no_app) }
}

fun Activity.openFile(uri: Uri, mime: String) {
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { startActivity(i) }.onFailure { toast(R.string.no_app) }
}
