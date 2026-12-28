package com.tapgrab.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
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
    return RippleDrawable(ColorStateList.valueOf(0x33808080), shape, shape)
}

/** A see-through button background that still shows the touch. */
fun Context.bare() = RippleDrawable(ColorStateList.valueOf(0x33808080), null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(24).toFloat() })

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false }
fun size(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

fun Kind.icon() = when (this) { Kind.VIDEO -> R.drawable.ic_video; Kind.MUSIC -> R.drawable.ic_music; Kind.IMAGE -> R.drawable.ic_image }
fun Kind.title() = when (this) { Kind.VIDEO -> R.string.video; Kind.MUSIC -> R.string.music; Kind.IMAGE -> R.string.image }

/** Keeps content clear of the status bar, navigation bar and keyboard. */
fun View.padForBars() = setOnApplyWindowInsetsListener { v, i ->
    @Suppress("DEPRECATION") v.setPadding(0, i.systemWindowInsetTop, 0, i.systemWindowInsetBottom); i
}

fun Activity.edgeToEdge() {
    val light = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
    @Suppress("DEPRECATION")
    window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
        (if (light) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
}

fun Activity.backButton() = icon(R.drawable.ic_back).apply {
    background = bare(); contentDescription = getString(android.R.string.cancel)
    scaleX = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
    setOnClickListener { finish() }
}

/** A tick box for lists. */
fun Context.tick(on: Boolean) = icon(R.drawable.ic_check, if (on) R.color.ink else R.color.raised).apply { background = box(if (on) R.color.coral else R.color.raised, 8); setPadding(dp(4), dp(4), dp(4), dp(4)) }

/** Every inner page starts with a back arrow and its title. */
fun Activity.titleBar(title: String, extra: View? = null) = row().apply {
    setPadding(dp(8), dp(12), dp(16), dp(12))
    addView(backButton(), dp(48), dp(48))
    addView(label(title, 24f, heavy = true).atStart().apply { setPadding(dp(8), 0, dp(8), 0) }, size(0, WRAP_CONTENT, 1f))
    if (extra != null) addView(extra, dp(48), dp(48))
}

/** A cream sheet that slides up from the bottom. */
fun Activity.sheet(content: View): Dialog {
    val r = dp(28).toFloat()
    val frame = ScrollView(this).apply {
        background = GradientDrawable().apply { setColor(getColor(R.color.paper)); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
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
fun Context.pill(text: String, on: Boolean, tap: () -> Unit) = label(text, 14f, if (on) R.color.paper else R.color.ink).apply {
    gravity = Gravity.CENTER; setPadding(dp(16), 0, dp(16), 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    background = box(if (on) R.color.ink else R.color.sand, 20); isSelected = on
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

/** A line of the cream sheet that starts something. */
fun Context.option(icon: Int, name: String, detail: String, best: Boolean, run: () -> Unit) = row().apply {
    background = box(if (best) R.color.coral else R.color.ink, 16)
    setPadding(dp(18), 0, dp(18), 0)
    val tone = if (best) R.color.ink else R.color.paper
    addView(icon(icon, tone), dp(22), dp(22))
    addView(label(name, 17f, tone, true).atStart().apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
    addView(label(detail, 13f, tone).apply { maxLines = 1 })
    setOnClickListener { run() }
}

fun LinearLayout.addOption(v: View) = addView(v, size(MATCH_PARENT, context.dp(52)).apply { topMargin = context.dp(8) })
