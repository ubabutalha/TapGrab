package com.tapgrab.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.text.InputType
import android.text.TextUtils
import android.text.format.Formatter
import android.util.Base64
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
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
import android.widget.Toast
import kotlinx.coroutines.*
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Encrypted files behind a password or fingerprint. They live in this app's private storage and
 * are unreadable without the key, which is only in memory while the folder is open.
 * The password itself is never stored; see [VaultCrypto].
 */
object Vault {
    data class Item(val file: File, val kind: Kind, val name: String, val size: Long)

    private const val END = ".tgv"
    private var master: ByteArray? = null
    val isOpen get() = master != null
    fun lock() { master?.fill(0); master = null }

    private fun prefs(c: Context) = c.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private fun dir(c: Context, k: Kind) = File(c.filesDir, "vault/${k.folder}").apply { mkdirs() }
    private fun text(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun bytes(c: Context, key: String) = prefs(c).getString(key, null)?.let { Base64.decode(it, Base64.NO_WRAP) }

    fun isSet(c: Context) = prefs(c).contains("wrapped") || prefs(c).contains("hash")

    fun setPassword(c: Context, password: String) {
        val salt = VaultCrypto.random(16)
        val key = master ?: VaultCrypto.random(32)
        // One write: the folder is never left without a way in.
        prefs(c).edit().putString("keySalt", text(salt)).putString("wrapped", text(VaultCrypto.wrap(VaultCrypto.passwordKey(password, salt), key)))
            .remove("hash").remove("salt").putInt("misses", 0).commit()
        master = key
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

    /** Opens the folder. Takes a moment, so not for the main thread. */
    fun open(c: Context, password: String): Boolean {
        val p = prefs(c)
        val ok = if (p.contains("wrapped")) runCatching { master = VaultCrypto.unwrap(VaultCrypto.passwordKey(password, bytes(c, "keySalt")!!), bytes(c, "wrapped")!!) }.isSuccess
        else oldCheck(c, password).also { if (it) setPassword(c, password) }
        if (ok) p.edit().putInt("misses", 0).commit() else p.edit().putInt("misses", p.getInt("misses", 0) + 1).putLong("missedAt", System.currentTimeMillis()).commit()
        return ok
    }

    /** Version 1.2 only kept a fingerprint of the password and did not encrypt. */
    private fun oldCheck(c: Context, password: String): Boolean {
        val salt = bytes(c, "salt") ?: return false
        val hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, 120_000, 256)).encoded
        return MessageDigest.isEqual(hash, bytes(c, "hash"))
    }

    /** Encrypts files that version 1.2 left open, and clears pieces of an interrupted move. */
    fun tidy(c: Context) {
        for (k in Kind.entries) for (f in dir(c, k).listFiles().orEmpty()) when {
            f.name.endsWith(".new") -> f.delete()
            !f.name.endsWith(END) -> { f.inputStream().use { put(c, k, f.name, it, f.length()) }; f.delete() }
        }
    }

    /** Seals, then reads everything back before the result counts. */
    private fun put(c: Context, k: Kind, name: String, from: java.io.InputStream, expected: Long) {
        val key = master?.copyOf() ?: throw GrabError(R.string.err_storage)
        val id = UUID.randomUUID().toString()
        val new = File(dir(c, k), "$id.new")
        try {
            val sealed = VaultCrypto.seal(key, name, from, new)
            if (sealed == 0L || (expected > 0 && sealed < expected)) throw GrabError(R.string.err_storage)
            VaultCrypto.Reader(new, key).use { r -> var seen = 0L; r.each { _, n -> seen += n }; if (seen != sealed || r.name != name) throw GrabError(R.string.err_storage) }
            if (!new.renameTo(File(dir(c, k), id + END))) throw GrabError(R.string.err_storage)
        } catch (e: Exception) { new.delete(); throw GrabError(R.string.err_storage) }
    }

    /** The original is only deleted after a complete, checked copy exists. */
    fun moveIn(c: Context, s: Saved, k: Kind) {
        c.contentResolver.openInputStream(s.uri)!!.use { put(c, k, s.name, it, s.size) }
        Store.delete(c, s)
    }

    fun moveOut(c: Context, i: Item) {
        val dir = File(c.cacheDir, "unlock").apply { deleteRecursively(); mkdirs() }
        try {
            val plain = File(dir, "file.${i.name.substringAfterLast('.', "bin")}")
            plain.outputStream().use { o -> reader(i.file).use { r -> r.each { b, n -> o.write(b, 0, n) } } }
            Store.save(c, plain, i.kind, i.name)
            i.file.delete()
        } finally { dir.deleteRecursively() }
    }

    fun reader(f: File) = VaultCrypto.Reader(f, master ?: throw GrabError(R.string.err_storage))

    fun list(c: Context): List<Item> = Kind.entries.flatMap { k ->
        dir(c, k).listFiles().orEmpty().filter { it.name.endsWith(END) }.map { f -> runCatching { reader(f).use { Item(f, k, it.name, it.size) } }.getOrDefault(Item(f, k, "?", f.length())) }
    }.sortedByDescending { it.file.lastModified() }

    // ---------- Fingerprint ----------

    private const val KEY = "tapgrab-vault"
    fun hasFinger(c: Context) = prefs(c).contains("finger")
    fun forgetFinger(c: Context) { prefs(c).edit().remove("finger").commit(); runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY) } }

    fun fingerWorks(c: Context) = runCatching {
        val m = c.getSystemService(BiometricManager::class.java)
        @Suppress("DEPRECATION")
        (if (Build.VERSION.SDK_INT >= 30) m.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) else m.canAuthenticate()) == BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)

    /**
     * The phone's secure hardware holds a second key that it only uses right after a fingerprint
     * match, and drops for good when fingerprints are added.
     */
    private fun cipher(c: Context, encrypt: Boolean): Cipher {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (encrypt) KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).setUserAuthenticationRequired(true).setInvalidatedByBiometricEnrollment(true).build())
            generateKey()
        }
        val key = store.getKey(KEY, null) as SecretKey
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            if (encrypt) init(Cipher.ENCRYPT_MODE, key) else init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes(c, "finger")!!, 0, 12))
        }
    }

    /** [save] true links the open folder to the fingerprint; false opens the folder with it. */
    fun finger(a: Activity, save: Boolean, done: (Boolean) -> Unit) {
        val cipher = try { cipher(a, save) } catch (e: Exception) {
            if (!save) { forgetFinger(a); a.toast(if (e is KeyPermanentlyInvalidatedException) R.string.finger_changed else R.string.vault_enter) }
            done(false); return
        }
        BiometricPrompt.Builder(a).setTitle(a.getString(R.string.vault)).setNegativeButton(a.getString(R.string.cancel), a.mainExecutor) { _, _ -> done(false) }.build()
            .authenticate(BiometricPrompt.CryptoObject(cipher), CancellationSignal(), a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationError(code: Int, text: CharSequence?) = done(false)
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) {
                    done(runCatching {
                        val c = r.cryptoObject.cipher!!
                        if (save) { val sealed = c.doFinal(master!!); prefs(a).edit().putString("finger", text(c.iv + sealed)).commit() }
                        else { val b = bytes(a, "finger")!!; master = c.doFinal(b, 12, b.size - 12) }
                    }.isSuccess)
                }
            })
    }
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
        if (!working) Vault.lock()
        // Keeps the contents out of screenshots and the recent apps list.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        edgeToEdge()
        val page = column().apply { padForBars() }
        page.addView(titleBar(getString(R.string.vault)))
        body = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
        page.addView(ScrollView(this).apply { addView(body) }, size(MATCH_PARENT, 0, 1f))
        setContentView(page)
        door()
        if (Vault.isSet(this) && Vault.hasFinger(this)) finger()
    }

    /** Leaving the screen locks it again, once a move that is still running has ended. */
    override fun onStop() { super.onStop(); if (open && !viewing) { open = false; if (!working) Vault.lock(); finish() } }
    override fun onResume() { super.onResume(); viewing = false; if (left) { left = false; open = false; Vault.lock(); finish() } }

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
            if (!field.isEnabled) return
            if (new) when {
                text.length < 4 -> toast(R.string.vault_short)
                first == null -> door(text)
                first != text -> { toast(R.string.vault_mismatch); door() }
                else -> { field.isEnabled = false; ui.launch { withContext(Dispatchers.Default) { Vault.setPassword(this@VaultActivity, text) }; enterRoom() } }
            } else {
                val wait = Vault.wait(this)
                if (wait > 0) { Toast.makeText(this, getString(R.string.vault_wait, wait), Toast.LENGTH_LONG).show(); return }
                field.isEnabled = false
                ui.launch {
                    val ok = withContext(Dispatchers.Default) { Vault.open(this@VaultActivity, text) }
                    field.isEnabled = true
                    if (ok) enterRoom() else { field.setText(""); field.requestFocus(); toast(R.string.vault_wrong) }
                }
            }
        }
        field.setOnEditorActionListener { _, _, _ -> enter(); true }
        body.addView(field, size(MATCH_PARENT, dp(56)).apply { setMargins(dp(8), dp(24), dp(8), 0) })
        body.addView(label(getString(R.string.open), 17f, R.color.ink, true).apply { gravity = Gravity.CENTER; background = box(R.color.coral, 18); setOnClickListener { enter() } },
            size(MATCH_PARENT, dp(56)).apply { setMargins(dp(8), dp(12), dp(8), 0) })
        if (!new && Vault.hasFinger(this)) body.addView(label(getString(R.string.fingerprint), 16f, R.color.link, true).apply { gravity = Gravity.CENTER; background = bare(); setOnClickListener { finger() } },
            size(MATCH_PARENT, dp(52)).apply { setMargins(dp(8), dp(8), dp(8), 0) })
        field.requestFocus()
    }

    private fun finger() = Vault.finger(this, false) { ok -> if (ok && !isFinishing) enterRoom() else if (!Vault.hasFinger(this)) door() }

    private fun enterRoom() {
        open = true
        val add = moving
        moving = null
        work { Vault.tidy(this); if (add != null) Vault.moveIn(this, add.first, add.second) }
    }

    private fun work(run: () -> Unit) {
        body.removeAllViews()
        body.addView(label(getString(R.string.saving), 16f, R.color.muted).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, dp(200)))
        working = true
        // Finishes even if the screen closes, so a file is never left half moved.
        Engine.scope.launch {
            val problem = runCatching(run).exceptionOrNull()
            withContext(Dispatchers.Main) {
                working = false
                if (problem != null) toast(R.string.err_storage)
                if (open) room() else Vault.lock()
            }
        }
    }

    private fun room() { ui.launch { show(withContext(Dispatchers.IO) { Vault.list(this@VaultActivity) }) } }

    fun show(files: List<Vault.Item>) {
        body.removeAllViews()
        if (Vault.fingerWorks(this) || Vault.hasFinger(this)) {
            val on = Vault.hasFinger(this)
            val line = row().apply { background = box(R.color.raised, 20); setPadding(dp(16), dp(12), dp(16), dp(12)); minimumHeight = dp(60) }
            line.addView(icon(R.drawable.ic_finger, R.color.coral), dp(24), dp(24))
            line.addView(label(getString(R.string.fingerprint), 16f).atStart(), size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
            line.addView(label(getString(if (on) R.string.on else R.string.off), 15f, if (on) R.color.link else R.color.muted, true))
            line.setOnClickListener { if (on) { Vault.forgetFinger(this); room() } else Vault.finger(this, true) { room() } }
            body.addView(line, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(16) })
        }
        if (files.isEmpty()) body.addView(label(getString(R.string.empty), 16f, R.color.muted).apply { gravity = Gravity.CENTER }, size(MATCH_PARENT, dp(200)))
        for (i in files) {
            val line = row().apply { background = box(R.color.raised, 20); setPadding(dp(16), dp(10), dp(4), dp(10)); setOnClickListener { view(i) } }
            line.addView(icon(i.kind.icon(), R.color.coral), dp(24), dp(24))
            val words = column()
            words.addView(label(i.name, 15f).atStart().apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            words.addView(label(Formatter.formatShortFileSize(this, i.size), 13f, R.color.muted).atStart())
            line.addView(words, size(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
            line.addView(icon(R.drawable.ic_more, R.color.muted).apply { background = bare(); contentDescription = getString(R.string.settings); setOnClickListener { menu(i) } }, dp(48), dp(48))
            body.addView(line, size(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
        }
    }

    private fun view(i: Vault.Item) { viewing = true; startActivity(Intent(this, ViewerActivity::class.java).putExtra("path", i.file.path).putExtra("kind", i.kind.name)) }

    private fun menu(i: Vault.Item) {
        AlertDialog.Builder(this).setTitle(i.name).setItems(arrayOf(getString(R.string.open), getString(R.string.vault_out), getString(R.string.delete))) { _, n ->
            when (n) {
                0 -> view(i)
                1 -> work { Vault.moveOut(this, i) }
                2 -> AlertDialog.Builder(this).setMessage(R.string.delete_ask).setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.delete) { _, _ -> i.file.delete(); room() }.show()
            }
        }.show()
    }

    companion object {
        var moving: Pair<Saved, Kind>? = null
        /** Set when the app was left while a locked file was open. */
        var left = false
        private var working = false
    }
}

/** Shows a locked file inside the app. It is decrypted in memory, piece by piece, and never written out. */
class ViewerActivity : Activity(), SurfaceHolder.Callback, MediaController.MediaPlayerControl {
    private var reader: VaultCrypto.Reader? = null
    private var player: MediaPlayer? = null
    private var ready = false
    private lateinit var stage: FrameLayout
    private lateinit var screen: SurfaceView
    private lateinit var controls: MediaController

    override fun attachBaseContext(b: Context) = super.attachBaseContext(Lang.wrap(b))
    override fun onStop() { super.onStop(); if (!isFinishing) VaultActivity.left = true; finish() }
    override fun onDestroy() { player?.release(); player = null; reader?.close(); super.onDestroy() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        stage = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK); padForBars() }
        setContentView(stage)
        val r = runCatching { Vault.reader(File(intent.getStringExtra("path").orEmpty())) }.getOrNull() ?: run { finish(); return }
        reader = r
        if (intent.getStringExtra("kind") == Kind.IMAGE.name) {
            val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setOnClickListener { finish() } }
            stage.addView(image, MATCH_PARENT, MATCH_PARENT)
            runCatching {
                val all = ByteBuffer.allocate(r.size.toInt()); r.each { p, n -> all.put(p, 0, n) }; all.flip()
                image.setImageDrawable(ImageDecoder.decodeDrawable(ImageDecoder.createSource(all)))
            }.onFailure { toast(R.string.err_generic); finish() }
            return
        }
        screen = SurfaceView(this)
        stage.addView(screen, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        controls = MediaController(this).apply { setMediaPlayer(this@ViewerActivity); setAnchorView(stage) }
        stage.setOnClickListener { if (ready) controls.show() }
        screen.holder.addCallback(this)
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        val r = reader ?: return
        player?.let { it.setDisplay(h); return }
        player = MediaPlayer().apply {
            setOnErrorListener { _, _, _ -> toast(R.string.err_generic); finish(); true }
            setOnVideoSizeChangedListener { _, w, tall -> fit(w, tall) }
            setOnPreparedListener { ready = true; start(); controls.show() }
            setDisplay(h)
            runCatching {
                setDataSource(object : MediaDataSource() {
                    override fun readAt(position: Long, into: ByteArray, offset: Int, count: Int) = try { r.read(position, into, offset, count) } catch (e: Exception) { -1 }
                    override fun getSize() = r.size
                    override fun close() {}
                })
                prepareAsync()
            }.onFailure { toast(R.string.err_generic); finish() }
        }
    }
    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, t: Int) {}
    override fun surfaceDestroyed(h: SurfaceHolder) { player?.setDisplay(null) }

    private fun fit(w: Int, h: Int) {
        if (w == 0 || h == 0 || stage.width == 0) return
        val scale = minOf(stage.width.toFloat() / w, stage.height.toFloat() / h)
        screen.layoutParams = FrameLayout.LayoutParams((w * scale).toInt(), (h * scale).toInt(), Gravity.CENTER)
    }

    override fun start() { player?.start() }
    override fun pause() { player?.pause() }
    override fun getDuration() = if (ready) player?.duration ?: 0 else 0
    override fun getCurrentPosition() = if (ready) player?.currentPosition ?: 0 else 0
    override fun seekTo(p: Int) { player?.seekTo(p) }
    override fun isPlaying() = ready && player?.isPlaying == true
    override fun getBufferPercentage() = 100
    override fun canPause() = true
    override fun canSeekBackward() = true
    override fun canSeekForward() = true
    override fun getAudioSessionId() = player?.audioSessionId ?: 0
}
