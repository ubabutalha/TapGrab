package com.tapgrab.app

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore.Audio
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.TextView
import kotlinx.coroutines.*
import java.io.File

/** Pick a part of a saved video or song, listen to it, and make it the phone's ringtone. */
class RingtoneActivity : Activity() {
    private val ui = MainScope()
    private var player: MediaPlayer? = null
    private var stopper: kotlinx.coroutines.Job? = null
    private lateinit var play: TextView
    private lateinit var save: TextView
    private lateinit var bar: RangeBar

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onStop() { silence(); super.onStop() }
    override fun onDestroy() { ui.cancel(); super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        edgeToEdge()
        val from = intent.data ?: run { finish(); return }
        val name = intent.getStringExtra("name").orEmpty().substringBeforeLast('.')
        val length = intent.getIntExtra("seconds", 0).takeIf { it > 0 } ?: runCatching {
            MediaMetadataRetriever().run { setDataSource(this@RingtoneActivity, from); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt() / 1000 }
        }.getOrDefault(0)
        if (length < 1) { toast(R.string.err_generic); finish(); return }
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(R.string.ringtone)))
        val body = column().apply { setPadding(dp(24), dp(16), dp(24), dp(24)); gravity = Gravity.CENTER_HORIZONTAL }
        body.addView(icon(R.drawable.ic_bell, R.color.ink).apply { background = box(R.color.coral, 48); setPadding(dp(26), dp(26), dp(26), dp(26)); scaleType = ImageView.ScaleType.FIT_CENTER }, dp(96), dp(96))
        body.addView(label(name, 17f).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, size(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(18); bottomMargin = dp(24) })
        val (view, bar) = rangePicker(length, R.color.cream, R.color.raised, R.color.line) { silence() }
        this.bar = bar
        play = label(getString(R.string.play), 17f, R.color.cream, true).apply { gravity = Gravity.CENTER; background = box(R.color.raised, 18); setOnClickListener { if (player == null) listen(from) else silence() } }
        save = label(getString(R.string.ringtone), 17f, R.color.ink, true).apply { gravity = Gravity.CENTER; background = box(R.color.coral, 18); setOnClickListener { make(from, name) } }
        bar.set(0, minOf(30, length))
        body.addView(view, MATCH_PARENT, WRAP_CONTENT)
        body.addView(play, size(MATCH_PARENT, dp(56)).apply { topMargin = dp(28) })
        body.addView(save, size(MATCH_PARENT, dp(56)).apply { topMargin = dp(12) })
        page.addView(body, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
    }

    private fun listen(from: Uri) {
        val p = runCatching { MediaPlayer().apply { setDataSource(this@RingtoneActivity, from); prepare() } }.getOrNull() ?: return toast(R.string.err_generic)
        player = p
        p.seekTo(bar.start * 1000L, MediaPlayer.SEEK_CLOSEST); p.start()
        play.setText(R.string.stop)
        stopper = ui.launch { delay((bar.end - bar.start) * 1000L); silence() }
    }

    private fun silence() {
        stopper?.cancel(); stopper = null
        player?.release(); player = null
        if (::play.isInitialized) play.setText(R.string.play)
    }

    private fun make(from: Uri, name: String) {
        // Android grants this on its own settings page, not in a pop-up.
        if (!Settings.System.canWrite(this)) {
            toast(R.string.ringtone_ask)
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) }
            return
        }
        silence()
        save.isEnabled = false; save.setText(R.string.saving)
        val start = bar.start; val end = bar.end
        ui.launch {
            val problem = withContext(Dispatchers.IO) { runCatching { create(from, name, start, end) }.exceptionOrNull() }
            save.isEnabled = true; save.setText(R.string.ringtone)
            if (problem == null) { toast(R.string.ringtone_done); finish() } else toast(Engine.explain(problem))
        }
    }

    private suspend fun create(from: Uri, name: String, start: Int, end: Int) {
        val dir = File(cacheDir, "ring").apply { deleteRecursively(); mkdirs() }
        try {
            val whole = File(dir, "in"); val part = File(dir, "out.mp3")
            contentResolver.openInputStream(from)!!.use { i -> whole.outputStream().use { i.copyTo(it) } }
            Engine.ringtone(this, whole, part, start, end)
            val title = name.take(60)
            val v = ContentValues().apply {
                put(Audio.Media.DISPLAY_NAME, "$title.mp3"); put(Audio.Media.TITLE, title); put(Audio.Media.MIME_TYPE, "audio/mpeg")
                put(Audio.Media.RELATIVE_PATH, "Ringtones/TapGrab"); put(Audio.Media.IS_RINGTONE, 1); put(Audio.Media.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(Audio.Media.EXTERNAL_CONTENT_URI, v) ?: throw GrabError(R.string.err_storage)
            contentResolver.openOutputStream(uri)!!.use { o -> part.inputStream().use { it.copyTo(o) } }
            contentResolver.update(uri, ContentValues().apply { put(Audio.Media.IS_PENDING, 0) }, null, null)
            RingtoneManager.setActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE, uri)
        } finally { dir.deleteRecursively() }
    }
}
