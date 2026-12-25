package com.forge.nightforgefast.audio

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.forge.nightforgefast.data.model.Book
import java.io.File

/**
 * Copies rendered chapters somewhere other players can reach them, and can
 * write the single-file `.m4b` bundle to the same chosen folder.
 *  - Default: public music collection via MediaStore
 *    (Music/Audiobook NightForge/<Book Title>/NNN - <Chapter>.m4a|.ogg)
 *  - Optional: a user-chosen folder (SAF document tree) picked in Settings;
 *    chapters and the single-file `.m4b` then go to <folder>/<Book Title>/.
 * No storage permission needed on API 29+ for either path.
 */
object BookExporter {

    /** Folder under the shared music library used when no custom folder is set. */
    fun defaultMusicFolder(bookTitle: String): String =
        "Music/Audiobook NightForge/${sanitize(bookTitle)}"

    /**
     * Human-readable destination for a book's exports: the custom folder's
     * display name plus the per-book sub-folder, or the default music folder.
     */
    fun destinationLabel(bookTitle: String, treeRootName: String?): String =
        if (treeRootName != null) "$treeRootName/${sanitize(bookTitle)}"
        else defaultMusicFolder(bookTitle)

    /** Display name of a SAF tree's root folder (e.g. "Documents"), or "chosen folder". */
    fun treeRootName(context: Context, treeUriString: String): String {
        return try {
            val treeUri = Uri.parse(treeUriString)
            val root = DocumentsContract.buildDocumentUriUsingTree(
                treeUri, DocumentsContract.getTreeDocumentId(treeUri),
            )
            context.contentResolver.query(
                root,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }?.takeIf { it.isNotBlank() } ?: "chosen folder"
        } catch (t: Throwable) {
            "chosen folder"
        }
    }

    /** Display name of a document URI (used to report the file saved via the picker). */
    fun documentDisplayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(
            uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null,
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.takeIf { it.isNotBlank() }
    } catch (t: Throwable) {
        null
    }

    /**
     * Writes the single-file `.m4b` [source] into the default music folder
     * (Music/Audiobook NightForge/<Book Title>/), next to the chapter exports.
     * Returns true on success; the caller falls back to the save picker on
     * false (e.g. a provider that refuses `.m4b` in the audio collection).
     */
    fun exportSingleFileToMediaStore(
        bookTitle: String,
        source: File,
        context: Context,
        fileName: String,
    ): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, defaultMusicFolder(bookTitle))
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        deleteExistingMediaRow(context, defaultMusicFolder(bookTitle), fileName)
        val uri = runCatching {
            resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
        }.onFailure {
            android.util.Log.w(TAG_BOOK_EXPORTER, "m4b MediaStore insert failed", it)
        }.getOrNull() ?: return false
        return try {
            val copied = runCatching {
                resolver.openOutputStream(uri)?.use { out ->
                    source.inputStream().use { it.copyTo(out) }
                } != null
            }.getOrDefault(false)
            if (!copied) {
                runCatching { resolver.delete(uri, null, null) }
                return false
            }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (t: Throwable) {
            android.util.Log.w(TAG_BOOK_EXPORTER, "m4b MediaStore write failed", t)
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    /**
     * Writes the single-file `.m4b` [source] into the chosen SAF folder, in the
     * same per-book sub-folder the chapters use (<tree>/<Book Title>/[fileName]),
     * replacing an earlier copy. Returns true on success.
     */
    fun exportSingleFileToTree(
        bookTitle: String,
        source: File,
        context: Context,
        treeUriString: String,
        fileName: String,
    ): Boolean {
        var stage = "check source"
        return try {
            if (!source.isFile || fileName.isBlank()) return false
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val root = DocumentsContract.buildDocumentUriUsingTree(
                treeUri, DocumentsContract.getTreeDocumentId(treeUri),
            )
            val folder = sanitize(bookTitle)
            stage = "find/create book folder"
            val bookDir = childByName(context, root, folder)
                ?: DocumentsContract.createDocument(
                    resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, folder,
                )
                ?: run {
                    android.util.Log.w(TAG_BOOK_EXPORTER, "saf: could not create folder $folder")
                    return false
                }
            stage = "write $fileName"
            val ok = writeDocument(context, bookDir, fileName, "audio/mp4", source)
            if (!ok) android.util.Log.w(TAG_BOOK_EXPORTER, "saf: export failed at $stage")
            ok
        } catch (t: Throwable) {
            android.util.Log.w(TAG_BOOK_EXPORTER, "saf: failed at stage=$stage", t)
            false
        }
    }

    /**
     * Writes [source] as [displayName] in [parentUri], replacing an earlier copy.
     *
     * An existing file is overwritten in place ("wt"): some document providers
     * (seen on an Onn tablet, Android 14) reject delete() inside Documents with
     * "Delete not supported", which made every re-export fall back or write
     * nothing. Delete + create is only the fallback when in-place overwrite
     * fails.
     */
    private fun writeDocument(
        context: Context,
        parentUri: Uri,
        displayName: String,
        mimeType: String,
        source: File,
    ): Boolean {
        val resolver = context.contentResolver
        val existing = childByName(context, parentUri, displayName)
        if (existing != null) {
            val overwritten = runCatching {
                resolver.openOutputStream(existing, "wt")?.use { out ->
                    source.inputStream().use { it.copyTo(out) }
                } != null
            }.getOrDefault(false)
            if (overwritten) return true
            android.util.Log.i(TAG_BOOK_EXPORTER, "saf: in-place overwrite failed for $displayName, trying delete+create")
            runCatching { resolver.delete(existing, null, null) }
        }
        val doc = DocumentsContract.createDocument(resolver, parentUri, mimeType, displayName) ?: run {
            android.util.Log.w(TAG_BOOK_EXPORTER, "saf: createDocument returned null for $displayName")
            return false
        }
        val copied = runCatching {
            resolver.openOutputStream(doc)?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            } != null
        }.getOrDefault(false)
        if (!copied) {
            android.util.Log.w(TAG_BOOK_EXPORTER, "saf: copy failed for $displayName doc=$doc")
            runCatching { resolver.delete(doc, null, null) }
        }
        return copied
    }

    private const val TAG_BOOK_EXPORTER = "BookExporter"

    fun export(book: Book, audioDir: File, context: Context, treeUriString: String? = null): Int =
        if (treeUriString != null) {
            runCatching { exportToTree(book, audioDir, context, Uri.parse(treeUriString)) }
                .getOrDefault(0)
        } else {
            exportToMediaStore(book, audioDir, context)
        }

    // ---------- default MediaStore path ----------

    private fun exportToMediaStore(book: Book, audioDir: File, context: Context): Int {
        val resolver = context.contentResolver
        val relDir = defaultMusicFolder(book.title)
        var exported = 0
        for (chapter in book.chapters) {
            val src = chapter.audioFile?.let { File(audioDir, it) } ?: continue
            if (!src.isFile) continue
            val name = docName(chapter.index, chapter.title, src)
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeFor(src.name))
                put(MediaStore.Audio.Media.RELATIVE_PATH, relDir)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            // Replace an earlier export of the same chapter instead of letting
            // MediaStore create "name (1).m4a" copies.
            deleteExistingMediaRow(context, relDir, name)
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: continue
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    src.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                exported++
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
            }
        }
        return exported
    }

    // ---------- user-chosen SAF folder ----------

    private fun exportToTree(book: Book, audioDir: File, context: Context, treeUri: Uri): Int {
        val resolver = context.contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(
            treeUri, DocumentsContract.getTreeDocumentId(treeUri),
        )
        val bookTitle = sanitize(book.title)
        val bookDir = childByName(context, root, bookTitle)
            ?: DocumentsContract.createDocument(resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, bookTitle)
            ?: return 0

        var exported = 0
        for (chapter in book.chapters) {
            val src = chapter.audioFile?.let { File(audioDir, it) } ?: continue
            if (!src.isFile) continue
            // Replace an earlier copy in place instead of duplicating (and
            // without relying on delete, which some providers reject).
            if (writeDocument(context, bookDir, docName(chapter.index, chapter.title, src), mimeFor(src.name), src)) {
                exported++
            }
        }
        return exported
    }

    private fun childByName(context: Context, parentDocUri: Uri, displayName: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            parentDocUri, DocumentsContract.getDocumentId(parentDocUri),
        )
        context.contentResolver.query(
            childrenUri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == displayName) {
                    return DocumentsContract.buildDocumentUriUsingTree(parentDocUri, c.getString(0))
                }
            }
        }
        return null
    }

    /**
     * Deletes an earlier MediaStore audio row for [displayName] in [relDir]
     * (the same book/chapter exported before), so repeated exports replace the
     * file instead of piling up "name (1).m4a" duplicates. Only rows the app
     * owns can be removed; failure is harmless and means a duplicate may appear.
     */
    private fun deleteExistingMediaRow(context: Context, relDir: String, displayName: String) {
        val dir = if (relDir.endsWith("/")) relDir else "$relDir/"
        runCatching {
            context.contentResolver.delete(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                "${MediaStore.Audio.Media.RELATIVE_PATH}=? AND ${MediaStore.Audio.Media.DISPLAY_NAME}=?",
                arrayOf(dir, displayName),
            )
        }.onFailure {
            android.util.Log.w(TAG_BOOK_EXPORTER, "MediaStore replace failed for $displayName", it)
        }
    }

    // ---------- helpers ----------

    private fun docName(index: Int, title: String, src: File): String =
        "%03d - %s.%s".format(index + 1, sanitize(title), src.extension)

    private fun mimeFor(fileName: String): String =
        when { fileName.endsWith(".ogg", true) -> "audio/ogg"; fileName.endsWith(".wav", true) -> "audio/wav"; else -> "audio/mp4" }

    private fun sanitize(name: String): String =
        name.replace(Regex("[^A-Za-z0-9 ()'._-]"), "_").trim().take(64).ifEmpty { "book" }
}
