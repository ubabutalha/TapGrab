package com.tapgrab.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore.Downloads
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A downloaded file. [here] is false for one that is only known from a restored backup. */
data class Saved(val uri: Uri, val name: String, val mime: String, val size: Long, val seconds: Long, val site: String = "", val link: String = "", val here: Boolean = true)

/**
 * Files go to Download/TapGrab/Video, Music and Image, or to the same three folders
 * inside a folder the person picked.
 */
object Store {
    private fun path(kind: Kind) = "Download/TapGrab/${kind.folder}"
    private fun tree(c: Context): Uri? = Prefs.of(c).getString("folder", null)?.let(Uri::parse)

    /** Readable name of the current main folder. */
    fun folderName(c: Context): String = tree(c)?.let(::treeName) ?: "Download/TapGrab"
    fun treeName(tree: Uri): String = DocumentsContract.getTreeDocumentId(tree).let { it.substringAfter(':').ifEmpty { it } }

    /** Saves the file and returns its address and the folder it went to. */
    fun save(c: Context, file: File, kind: Kind, name: String = file.name): Pair<Uri, String> {
        val ext = file.extension.lowercase()
        val mime = when (ext) {
            "mkv" -> "video/x-matroska"; "m4a" -> "audio/mp4"; "opus", "ogg" -> "audio/ogg"; "flac" -> "audio/flac"; "srt" -> "application/x-subrip"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
        val tree = tree(c)
        // If the chosen folder was deleted or its card removed, the file still lands in the default folder.
        if (tree != null) runCatching { return saveInTree(c, tree, file, name, kind, mime) to "${treeName(tree)}/${kind.folder}" }
        return saveInDownloads(c, file, name, kind, mime) to path(kind)
    }

    private fun saveInDownloads(c: Context, file: File, name: String, kind: Kind, mime: String): Uri {
        val r = c.contentResolver
        val v = ContentValues().apply {
            put(Downloads.DISPLAY_NAME, name); put(Downloads.MIME_TYPE, mime)
            put(Downloads.RELATIVE_PATH, path(kind)); put(Downloads.IS_PENDING, 1)
        }
        val uri = r.insert(Downloads.EXTERNAL_CONTENT_URI, v) ?: throw GrabError(R.string.err_storage)
        try { copy(c, file, uri) } catch (e: Exception) { r.delete(uri, null, null); throw GrabError(R.string.err_storage) }
        r.update(uri, ContentValues().apply { put(Downloads.IS_PENDING, 0) }, null, null)
        return uri
    }

    private fun saveInTree(c: Context, tree: Uri, file: File, name: String, kind: Kind, mime: String): Uri {
        val r = c.contentResolver
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val folder = r.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, rootId),
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null)!!.use { q ->
            var found: Uri? = null
            while (found == null && q.moveToNext())
                if (q.getString(1) == kind.folder && q.getString(2) == Document.MIME_TYPE_DIR) found = DocumentsContract.buildDocumentUriUsingTree(tree, q.getString(0))
            found
        } ?: DocumentsContract.createDocument(r, DocumentsContract.buildDocumentUriUsingTree(tree, rootId), Document.MIME_TYPE_DIR, kind.folder)!!
        val uri = DocumentsContract.createDocument(r, folder, mime, name)!!
        try { copy(c, file, uri) } catch (e: Exception) { runCatching { DocumentsContract.deleteDocument(r, uri) }; throw e }
        remember(c, history(c) + JSONObject().put("uri", uri.toString()).put("name", name).put("mime", mime)
            .put("size", file.length()).put("time", System.currentTimeMillis() / 1000).put("kind", kind.name))
        return uri
    }

    private fun copy(c: Context, from: File, to: Uri) =
        c.contentResolver.openOutputStream(to)!!.use { out -> from.inputStream().use { it.copyTo(out, 1 shl 20) } }

    // Android only lists files in the default folder for us, so files in a chosen folder are noted here.
    private fun history(c: Context): List<JSONObject> = runCatching {
        JSONArray(Prefs.of(c).getString("history", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    }.getOrDefault(emptyList())
    private fun remember(c: Context, list: List<JSONObject>) = Prefs.put(c, "history", JSONArray(list).toString())

    fun list(c: Context, kind: Kind): List<Saved> {
        val standard = runCatching {
            c.contentResolver.query(Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(Downloads._ID, Downloads.DISPLAY_NAME, Downloads.MIME_TYPE, Downloads.SIZE, Downloads.DATE_ADDED),
                "${Downloads.RELATIVE_PATH} = ?", arrayOf(path(kind) + "/"), null)?.use { q ->
                buildList {
                    while (q.moveToNext()) add(Saved(ContentUris.withAppendedId(Downloads.EXTERNAL_CONTENT_URI, q.getLong(0)),
                        q.getString(1).orEmpty(), q.getString(2) ?: "*/*", q.getLong(3), q.getLong(4)))
                }
            }
        }.getOrNull().orEmpty()
        val chosen = history(c).filter { it.optString("kind") == kind.name }
            .map { Saved(Uri.parse(it.getString("uri")), it.getString("name"), it.getString("mime"), it.getLong("size"), it.getLong("time")) }
            .filter { exists(c, it.uri) }
        val known = Log.byUri(c)
        val here = (standard + chosen).filter { !it.name.endsWith(".srt") }.map { s -> known[s.uri.toString()]?.let { s.copy(site = it.site, link = it.url) } ?: s }
        return (here + Log.restored(c, kind)).sortedByDescending { it.seconds }
    }

    private fun exists(c: Context, uri: Uri) = runCatching {
        c.contentResolver.query(uri, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } ?: false
    }.getOrDefault(false)

    fun delete(c: Context, s: Saved) {
        if (!s.here) { Log.remove(c, s); return }
        Log.gone(c, s.uri)
        runCatching {
            if (DocumentsContract.isDocumentUri(c, s.uri)) {
                DocumentsContract.deleteDocument(c.contentResolver, s.uri)
                remember(c, history(c).filter { it.optString("uri") != s.uri.toString() })
            } else c.contentResolver.delete(s.uri, null, null)
        }
    }

    fun cacheSize(c: Context) = c.cacheDir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
    fun clearCache(c: Context) { c.cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
}
