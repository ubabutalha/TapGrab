package com.tapgrab.app

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM for the locked folder.
 *
 * One random master key encrypts all files; the password only protects that key. A file is
 * cut into pieces of 256 KB, each sealed on its own, so a long video can be played from any point
 * without ever writing it out unlocked. Every piece is bound to its place and to whether it is the last,
 * so changed, swapped, or cut-off files are refused.
 *
 * Layout: "TGV1", 16 bytes salt, 2 bytes length of the sealed name, sealed name, pieces.
 */
object VaultCrypto {
    const val PIECE = 256 * 1024
    const val TAG = 16
    private const val NAME = -1L
    private val magic = "TGV1".toByteArray()

    fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }

    /** Slow on purpose, so guessing passwords takes long. */
    fun passwordKey(password: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, 210_000, 256)).encoded

    fun wrap(key: ByteArray, secret: ByteArray): ByteArray {
        val iv = random(12)
        return iv + Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)); doFinal(secret) }
    }

    /** Throws when the key is wrong. */
    fun unwrap(key: ByteArray, sealed: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12)); doFinal(sealed, 12, sealed.size - 12) }

    /** Each file gets its own key, so piece numbers can safely serve as nonces. */
    private fun fileKey(master: ByteArray, salt: ByteArray) = SecretKeySpec(Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(master, "HmacSHA256")); doFinal(salt) }, "AES")

    private fun cipher(mode: Int, key: SecretKeySpec, index: Long, last: Boolean) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, key, GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(index).array()))
        updateAAD(byteArrayOf(if (last) 1 else 0))
    }

    /** Encrypts everything from [from] and returns how many bytes that was. */
    fun seal(master: ByteArray, name: String, from: InputStream, to: File): Long {
        val salt = random(16)
        val key = fileKey(master, salt)
        val title = cipher(Cipher.ENCRYPT_MODE, key, NAME, true).doFinal(name.toByteArray())
        var total = 0L
        RandomAccessFile(to, "rw").use { out ->
            out.setLength(0)
            out.write(magic); out.write(salt); out.writeShort(title.size); out.write(title)
            var now = fill(from); var index = 0L
            while (true) {
                val next = if (now.size == PIECE) fill(from) else ByteArray(0)
                out.write(cipher(Cipher.ENCRYPT_MODE, key, index++, next.isEmpty()).doFinal(now))
                total += now.size
                if (next.isEmpty()) break
                now = next
            }
            out.fd.sync()
        }
        return total
    }

    private fun fill(i: InputStream): ByteArray {
        val b = ByteArray(PIECE); var n = 0
        while (n < PIECE) { val r = i.read(b, n, PIECE - n); if (r < 0) break; n += r }
        return if (n == PIECE) b else b.copyOf(n)
    }

    /** Reads a sealed file from any position. */
    class Reader(file: File, master: ByteArray) : Closeable {
        private val raf = RandomAccessFile(file, "r")
        private val key: SecretKeySpec
        private val body: Long
        private val pieces: Long
        val name: String
        val size: Long
        private var held = -1L
        private var piece = ByteArray(0)

        init {
            try {
                val head = ByteArray(20).also { raf.readFully(it) }
                if (!head.copyOf(4).contentEquals(magic)) throw IOException("not a locked file")
                key = fileKey(master, head.copyOfRange(4, 20))
                val title = ByteArray(raf.readUnsignedShort()).also { raf.readFully(it) }
                name = String(cipher(Cipher.DECRYPT_MODE, key, NAME, true).doFinal(title))
                body = 22L + title.size
                val length = raf.length() - body
                pieces = (length + PIECE + TAG - 1) / (PIECE + TAG)
                size = length - pieces * TAG
                if (pieces < 1 || size < 0) throw IOException("damaged")
            } catch (e: Exception) { raf.close(); throw e }
        }

        @Synchronized fun read(position: Long, into: ByteArray, offset: Int, count: Int): Int {
            if (position >= size) return -1
            if (count == 0) return 0
            val index = position / PIECE
            if (index != held) {
                raf.seek(body + index * (PIECE + TAG))
                val sealed = ByteArray(minOf((PIECE + TAG).toLong(), raf.length() - raf.filePointer).toInt()).also { raf.readFully(it) }
                piece = cipher(Cipher.DECRYPT_MODE, key, index, index == pieces - 1).doFinal(sealed); held = index
            }
            val at = (position % PIECE).toInt()
            val n = minOf(count, piece.size - at)
            System.arraycopy(piece, at, into, offset, n)
            return n
        }

        /** Every piece in turn; throws if any was changed or the end is missing. */
        fun each(use: (ByteArray, Int) -> Unit) {
            val b = ByteArray(PIECE); var at = 0L
            // An empty file still has one sealed piece to check.
            if (size == 0L) { raf.seek(body); cipher(Cipher.DECRYPT_MODE, key, 0, true).doFinal(ByteArray(TAG).also { raf.readFully(it) }) }
            while (at < size) { val n = read(at, b, 0, PIECE); use(b, n); at += n }
        }

        @Synchronized override fun close() { raf.close(); piece = ByteArray(0); held = -1 }
    }
}
