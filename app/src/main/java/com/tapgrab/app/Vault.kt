package com.tapgrab.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.text.format.Formatter
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.ScrollView
import android.widget.VideoView
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Files behind a password. They live in this app's private storage, where the gallery,
 * file managers and other apps cannot reach them. The password itself is never stored.
 */
object Vault {
    private fun prefs(c: Context) = c.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private fun dir(c: Context, k: Kind) = File(c.filesDir, "vault/${k.folder}").apply { mkdirs() }
    private fun hash(password: String, salt: ByteArray) =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, 120_000, 256)).encoded

    fun isSet(c: Context) = prefs(c).contains("hash")

    fun setPassword(c: Context, password: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(c).edit().putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP)).putString("hash", Base64.encodeToString(hash(password, salt), Base64.NO_WRAP)).putInt("misses", 0).commit()
    }

    /** Seconds to wait after five wrong tries in a row; each further miss doubles it, up to an hour. */
    fun wait(c: Context, now: Long = System.currentTimeMillis()): Int {
        val misses = prefs(c).getInt("misses", 0)
        if (misses < 5) return 0
        val pause = minOf(3600L, 30L shl minOf(misses - 5, 7)) * 1000
        // A clock that was turned back must not shorten or skip the pause.
        val passed = (now - prefs(c).getLong("missedAt", 0)).coerceAtLeast(0)
        return ((pause - passed + 999) / 1000).toInt().coerceAtLeast(0)
    }

    fun check(c: Context, password: String): Boolean {
        val p = prefs(c)
        val ok = MessageDigest.isEqual(hash(password, Base64.decode(p.getString("salt", ""), Base64.NO_WRAP)), Base64.decode(p.getString("hash", ""), Base64.NO_WRAP))
        if (ok) p.edit().putInt("misses", 0).commit() else p.edit().putInt("misses", p.getInt("misses", 0) + 1).putLong("missedAt", System.currentTimeMillis()).commit()
        return ok
    }

    private fun free(dir: File, name: String): File {
        val safe = name.replace('/', '_').ifEmpty { "file" }
        var f = File(dir, safe); var n = 1
        while (f.exists()) f = File(dir, "${safe.substringBeforeLast('.')} (${n++}).${safe.substringAfterLast('.', "")}".trimEnd('.'))
        return f
    }

    /** The original is only deleted after a complete copy exists. */
    fun moveIn(c: Context, s: Saved, k: Kind) {
        val out = free(dir(c, k), s.name)
        try {
            val copied = c.contentResolver.openInputStream(s.uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o).also { _ -> o.fd.sync() } } }
            if (copied == 0L || copied != out.length() || (s.size > 0 && copied < s.size)) throw GrabError(R.string.err_storage)
        } catch (e: Exception) { out.delete(); throw GrabError(R.string.err_storage) }
        Store.delete(c, s)
    }

    fun moveOut(c: Context, f: File, k: Kind) { Store.save(c, f, k); f.delete() }

    fun list(c: Context): List<Pair<File, Kind>> = Kind.entries.flatMap { k -> dir(c, k).listFiles().orEmpty().map { it to k } }.sortedByDescending { it.first.lastModified() }
}

class VaultActivity : Activity() {
    private val ui = MainScope()
    private lateinit var body: LinearLayout
    private var open = false
    private var viewing = false

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onDestroy() { ui.cancel(); if (!open) moving = null; super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        left = false
        // Keeps the contents out of screenshots and the recent apps list.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        edgeToEdge()
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(R.string.vault)))
        body = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
        page.addView(ScrollView(this).apply { addView(body) }, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
        door()
    }

    /** Leaving the screen locks it again. */
    override fun onStop() { super.onStop(); if (open && !viewing) { open = false; finish() } }
    override fun onResume() { super.onResume(); viewing = false; if (left) { left = false; open = false; finish() } }

    private fun door(first: String? = null) {
        body.removeAllViews()
        val new = !Vault.isSet(this)
        body.addView(icon(R.drawable.ic_lock, R.color.ink).apply { background = box(R.color.coral, 48); setPadding(dp(26), dp(26), dp(26), dp(26)); scaleType = ImageView.ScaleType.FIT_CENTER }, size(dp(96), dp(96)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(32) })
        body.addView(label(getString(if (!new) R.string.vault_enter else if (first == null) R.string.vault_set else R.string.vault_repeat), 20f, heavy = true).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(20) })
        if (new) body.addView(label(getString(R.string.vault_warn), 14f, R.color.muted).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(16), dp(8), dp(16), 0) })
        val field = EditText(this).apply {
            background = box(R.color.raised, 18); gravity = Gravity.CENTER; textSize = 20f; setTextColor(getColor(R.color.cream)); setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; imeOptions = EditorInfo.IME_ACTION_DONE
        }
        fun enter() {
            val text = field.text.toString()
            if (new) when {
                text.length < 4 -> toast(R.string.vault_short)
                first == null -> door(text)
                first != text -> { toast(R.string.vault_mismatch); door() }
                else -> { Vault.setPassword(this, text); enterRoom() }
            } else {
                val wait = Vault.wait(this)
                if (wait > 0) { android.widget.Toast.makeText(this, getString(R.string.vault_wait, wait), android.widget.Toast.LENGTH_LONG).show(); return }
                if (Vault.check(this, text)) enterRoom() else { field.setText(""); toast(R.string.vault_wrong) }
            }
        }
        field.setOnEditorActionListener { _, _, _ -> enter(); true }
        body.addView(field, size(MATCH_PARENT, dp(56)).apply { setMargins(dp(8), dp(24), dp(8), 0) })
        body.addView(label(getString(R.string.open), 17f, R.color.ink, true).apply { gravity = Gravity.CENTER; background = box(R.color.coral, 18); setOnClickListener { enter() } },
            size(MATCH_PARENT, dp(56)).apply { setMargins(dp(8), dp(12), dp(8), 0) })
        field.requestFocus()
    }

    private fun enterRoom() {
        open = true
        val add = moving
        moving = null
        if (add == null) { room(); return }
        work { Vault.moveIn(this, add.first, add.second) }
    }

    private fun work(run: () -> Unit) {
        body.removeAllViews()
        body.addView(label(getString(R.string.saving), 16f, R.color.muted).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, dp(200)))
        // Finishes even if the screen closes, so a file is never left half moved.
        Engine.scope.launch {
            val problem = runCatching(run).exceptionOrNull()
            withContext(Dispatchers.Main) { if (problem != null) toast(R.string.err_storage); if (!isDestroyed) room() }
        }
    }

    fun room() {
        body.removeAllViews()
        val files = Vault.list(this)
        if (files.isEmpty()) body.addView(label(getString(R.string.empty), 16f, R.color.muted).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, dp(200)))
        for ((f, k) in files) {
            val line = row().apply { background = box(R.color.raised, 20); setPadding(dp(16), dp(10), dp(4), dp(10)); setOnClickListener { view(f, k) } }
            line.addView(icon(k.icon(), R.color.coral), dp(24), dp(24))
            val words = column()
            words.addView(label(f.name, 15f).atStart().apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            words.addView(label(Formatter.formatShortFileSize(this, f.length()), 13f, R.color.muted).atStart())
            line.addView(words, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
            line.addView(icon(R.drawable.ic_more, R.color.muted).apply { background = bare(); contentDescription = getString(R.string.settings); setOnClickListener { menu(f, k) } }, dp(48), dp(48))
            body.addView(line, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
        }
    }

    private fun view(f: File, k: Kind) { viewing = true; startActivity(Intent(this, ViewerActivity::class.java).putExtra("path", f.path).putExtra("kind", k.name)) }

    private fun menu(f: File, k: Kind) {
        AlertDialog.Builder(this).setTitle(f.name).setItems(arrayOf(getString(R.string.open), getString(R.string.vault_out), getString(R.string.delete))) { _, i ->
            when (i) {
                0 -> view(f, k)
                1 -> work { Vault.moveOut(this, f, k) }
                2 -> AlertDialog.Builder(this).setMessage(R.string.delete_ask).setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.delete) { _, _ -> f.delete(); room() }.show()
            }
        }.show()
    }

    companion object {
        var moving: Pair<Saved, Kind>? = null
        /** Set when the app was left while a locked file was open. */
        var left = false
    }
}

/** Shows a locked file inside the app, so no other app gets to see it. */
class ViewerActivity : Activity() {
    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onStop() { super.onStop(); if (!isFinishing) VaultActivity.left = true; finish() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val file = File(intent.getStringExtra("path").orEmpty())
        val stage = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK); padForBars() }
        if (intent.getStringExtra("kind") == Kind.IMAGE.name) {
            stage.addView(ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setImageURI(Uri.fromFile(file)); setOnClickListener { finish() } }, MATCH_PARENT, MATCH_PARENT)
        } else {
            val video = VideoView(this)
            video.setMediaController(MediaController(this).apply { setAnchorView(video) })
            video.setOnErrorListener { _, _, _ -> toast(R.string.err_generic); finish(); true }
            video.setOnPreparedListener { it.start() }
            video.setVideoPath(file.path)
            stage.addView(video, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        }
        setContentView(stage)
    }
}
