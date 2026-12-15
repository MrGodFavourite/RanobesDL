package app.ranobesdl.core.epub

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import app.ranobesdl.core.network.StorageFullException
import java.io.IOException
import java.io.OutputStream

data class SavedEpubResult(
    val uri: String,
    val displayName: String,
    val sizeBytes: Long,
)

/**
 * Handles atomic EPUB saving to either MediaStore Downloads (default) or a user-selected SAF folder,
 * plus opening, sharing, and deleting saved EPUB files.
 */
class EpubStorage(private val context: Context) {

    private companion object {
        const val MIME_EPUB = "application/epub+zip"
        const val MIN_FREE_BYTES = 10L * 1024L * 1024L // 10 MB safety floor
    }

    fun checkStorageSpace() {
        val stat = StatFs(context.filesDir.absolutePath)
        if (stat.availableBytes < MIN_FREE_BYTES) {
            throw StorageFullException()
        }
    }

    fun saveEpub(
        suggestedFileName: String,
        customFolderTreeUri: String?,
        writer: (OutputStream) -> Unit,
    ): SavedEpubResult {
        checkStorageSpace()
        return if (!customFolderTreeUri.isNullOrBlank()) {
            saveToSafFolder(suggestedFileName, Uri.parse(customFolderTreeUri), writer)
        } else {
            saveToMediaStoreDownloads(suggestedFileName, writer)
        }
    }

    private fun saveToMediaStoreDownloads(
        suggestedFileName: String,
        writer: (OutputStream) -> Unit,
    ): SavedEpubResult {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, suggestedFileName)
            put(MediaStore.Downloads.MIME_TYPE, MIME_EPUB)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create the EPUB file in Downloads")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                writer(out)
                out.flush()
            } ?: throw IOException("Could not open output stream for Downloads")
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null,
            )
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            if (isNoSpaceError(e)) throw StorageFullException(e)
            throw e
        }

        var actualName = suggestedFileName
        var actualSize = 0L
        resolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                actualName = cursor.getString(0) ?: suggestedFileName
                actualSize = cursor.getLong(1)
            }
        }
        return SavedEpubResult(uri = uri.toString(), displayName = actualName, sizeBytes = actualSize)
    }

    private fun saveToSafFolder(
        suggestedFileName: String,
        treeUri: Uri,
        writer: (OutputStream) -> Unit,
    ): SavedEpubResult {
        val dir = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("Selected save folder is no longer accessible. Reset it in Settings.")
        if (!dir.canWrite()) {
            throw IOException("No write permission for the selected save folder.")
        }

        // Remove existing file with same name or let SAF pick a unique name
        val doc = dir.createFile(MIME_EPUB, suggestedFileName.removeSuffix(".epub"))
            ?: throw IOException("Could not create EPUB in selected folder")

        try {
            context.contentResolver.openOutputStream(doc.uri, "wt")?.use { out ->
                writer(out)
                out.flush()
            } ?: throw IOException("Could not open selected folder file for writing")
        } catch (e: Throwable) {
            runCatching { doc.delete() }
            if (isNoSpaceError(e)) throw StorageFullException(e)
            throw e
        }

        return SavedEpubResult(
            uri = doc.uri.toString(),
            displayName = doc.name ?: suggestedFileName,
            sizeBytes = doc.length(),
        )
    }

    fun exists(uriString: String): Boolean {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    fun deleteFile(uriString: String): Boolean {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        return runCatching {
            val doc = DocumentFile.fromSingleUri(context, uri)
            if (doc != null && doc.exists()) {
                doc.delete()
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)
    }

    fun createOpenIntent(uriString: String): Intent {
        val uri = Uri.parse(uriString)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, MIME_EPUB)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createShareIntent(uriString: String, title: String): Intent {
        val uri = Uri.parse(uriString)
        return Intent(Intent.ACTION_SEND).apply {
            type = MIME_EPUB
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun isNoSpaceError(e: Throwable): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            val msg = cur.message.orEmpty().lowercase()
            if (msg.contains("enospc") || msg.contains("no space left")) return true
            cur = cur.cause
        }
        return false
    }
}
