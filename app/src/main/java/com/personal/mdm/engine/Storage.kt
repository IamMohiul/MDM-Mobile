package com.personal.mdm.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.personal.mdm.data.Store
import com.personal.mdm.data.DownloadItem
import com.personal.mdm.data.Names
import java.io.IOException

/**
 * Files go to the phone's public Download/MDM/<Category>/ folder through MediaStore,
 * so no storage permission is needed and other apps (gallery, file manager) see them.
 * While downloading, the file is "pending" (hidden) and becomes visible when complete.
 */
object Storage {
    data class Created(val uri: Uri, val name: String, val dir: String)

    /** In the folder the user picked (if any and still allowed), else Download/MDM/<Category>. */
    fun create(ctx: Context, fileName: String, category: String): Created {
        val s = Store.settings.value
        if (s.folderUri != null) {
            runCatching { createInTree(ctx, Uri.parse(s.folderUri), s.folderLabel ?: "Folder", fileName, category) }
                .getOrNull()?.let { return it }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, Names.mimeFor(fileName))
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/MDM/$category/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create the file in Download/MDM")
        return Created(uri, displayName(ctx, uri) ?: fileName, "Download/MDM/$category")
    }

    private fun createInTree(ctx: Context, tree: Uri, label: String, fileName: String, category: String): Created {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: throw IOException("Folder not available")
        val sub = root.findFile(category)?.takeIf { it.isDirectory } ?: root.createDirectory(category)
            ?: throw IOException("Could not create $category folder")
        val f = sub.createFile(Names.mimeFor(fileName), fileName) ?: throw IOException("Could not create the file")
        return Created(f.uri, f.name ?: fileName, "$label/$category")
    }

    private fun isMedia(uri: Uri) = uri.authority == MediaStore.AUTHORITY

    /** "primary:Movies/Downloads" → "Movies/Downloads" for showing a picked folder. */
    fun treeLabel(tree: Uri): String =
        DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifBlank { "Phone storage" }

    fun displayName(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    fun exists(ctx: Context, uri: Uri): Boolean = if (!isMedia(uri)) {
        DocumentFile.fromSingleUri(ctx, uri)?.exists() == true
    } else runCatching {
        ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } ?: false
    }.getOrDefault(false)

    fun finish(ctx: Context, uri: Uri) {
        if (!isMedia(uri)) return
        val v = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        ctx.contentResolver.update(uri, v, null, null)
    }

    fun delete(ctx: Context, uri: String?) {
        if (uri == null) return
        val u = Uri.parse(uri)
        runCatching {
            if (isMedia(u)) ctx.contentResolver.delete(u, null, null)
            else DocumentsContract.deleteDocument(ctx.contentResolver, u)
        }
    }

    fun openIntent(item: DownloadItem): Intent? {
        val uri = item.uri ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uri), Names.mimeFor(item.fileName))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun shareIntent(item: DownloadItem): Intent? {
        val uri = item.uri ?: return null
        val send = Intent(Intent.ACTION_SEND).apply {
            type = Names.mimeFor(item.fileName)
            putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, item.fileName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
