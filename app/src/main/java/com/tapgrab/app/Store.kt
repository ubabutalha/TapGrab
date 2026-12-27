package com.tapgrab.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore.Downloads
import android.webkit.MimeTypeMap
import java.io.File

data class Saved(val uri: Uri, val name: String, val mime: String, val size: Long, val seconds: Long)

/** Files live in Download/TapGrab/Video, Download/TapGrab/Music and Download/TapGrab/Image. */
object Store {
    fun path(kind: Kind) = "Download/TapGrab/${kind.folder}"

    fun save(c: Context, file: File, kind: Kind): Uri {
        val ext = file.extension.lowercase()
        val mime = when (ext) {
            "mkv" -> "video/x-matroska"; "m4a" -> "audio/mp4"; "opus" -> "audio/ogg"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
        val r = c.contentResolver
        val v = ContentValues().apply {
            put(Downloads.DISPLAY_NAME, file.name); put(Downloads.MIME_TYPE, mime)
            put(Downloads.RELATIVE_PATH, path(kind)); put(Downloads.IS_PENDING, 1)
        }
        val uri = r.insert(Downloads.EXTERNAL_CONTENT_URI, v) ?: throw GrabError(R.string.err_storage)
        try {
            r.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 20) } }
        } catch (e: Exception) { r.delete(uri, null, null); throw GrabError(R.string.err_storage) }
        r.update(uri, ContentValues().apply { put(Downloads.IS_PENDING, 0) }, null, null)
        return uri
    }

    fun list(c: Context, kind: Kind): List<Saved> = runCatching {
        c.contentResolver.query(
            Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(Downloads._ID, Downloads.DISPLAY_NAME, Downloads.MIME_TYPE, Downloads.SIZE, Downloads.DATE_ADDED),
            "${Downloads.RELATIVE_PATH} = ?", arrayOf(path(kind) + "/"), "${Downloads.DATE_ADDED} DESC"
        )?.use { q ->
            buildList {
                while (q.moveToNext()) add(Saved(ContentUris.withAppendedId(Downloads.EXTERNAL_CONTENT_URI, q.getLong(0)),
                    q.getString(1).orEmpty(), q.getString(2) ?: "*/*", q.getLong(3), q.getLong(4)))
            }
        }
    }.getOrNull().orEmpty()
}
