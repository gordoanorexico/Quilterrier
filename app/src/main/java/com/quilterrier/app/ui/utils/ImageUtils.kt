package com.quilterrier.app.ui.utils

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream

fun copyImageToInternalStorage(context: Context, uri: Uri): Uri? {
    return try {
        val inputStream = context.contentResolver.openInputStream(uri)
        val fileName = "pet_${System.currentTimeMillis()}.jpg"
        val file = File(context.filesDir, fileName)
        val outputStream = FileOutputStream(file)
        inputStream?.use { input ->
            outputStream.use { output ->
                input.copyTo(output)
            }
        }
        Uri.fromFile(file)
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

fun copyThumbnailToInternalStorage(context: Context, uri: Uri): Uri? {
    return try {
        val inputStream = context.contentResolver.openInputStream(uri)
        val fileName = "pet_thumb_${System.currentTimeMillis()}.jpg"
        val file = File(context.filesDir, fileName)
        val outputStream = FileOutputStream(file)
        inputStream?.use { input ->
            outputStream.use { output ->
                input.copyTo(output)
            }
        }
        Uri.fromFile(file)
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

/**
 * Returns the display name of a content URI (e.g. "report.pdf").
 * Falls back to a timestamp-based name if the column is unavailable.
 */
fun getOriginalFileName(context: Context, uri: Uri): String {
    var name: String? = null
    try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0) name = cursor.getString(col)
                }
            }
    } catch (_: Exception) { }
    return name?.takeIf { it.isNotBlank() } ?: "attach_${System.currentTimeMillis()}"
}

/** Returns the lowercase file extension including the dot, e.g. ".pdf". Empty string if none. */
fun getFileExtension(fileName: String): String {
    val dot = fileName.lastIndexOf('.')
    return if (dot >= 0 && dot < fileName.length - 1) fileName.substring(dot).lowercase() else ""
}

/** Returns the MIME type for a file name using the extension, or "application/octet-stream" if unknown. */
fun getMimeTypeForFile(fileName: String): String {
    val ext = getFileExtension(fileName).trimStart('.')
    return if (ext.isNotEmpty()) {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    } else {
        "application/octet-stream"
    }
}

/**
 * Copies a content URI to app-private internal storage under `filesDir/attachments/`.
 * The file name is `attach_{timestamp}_{sanitizedOriginalName}` to avoid collisions.
 * Returns the `file://` URI of the copied file, or null on error.
 */
fun copyFileToInternalStorage(context: Context, uri: Uri, originalName: String): Uri? {
    return try {
        val attachmentsDir = File(context.filesDir, "attachments").also { it.mkdirs() }
        // Sanitize: remove path separators and null bytes
        val safeName = originalName.replace(Regex("[/\\\\\u0000]"), "_").take(64).ifBlank { "file" }
        val fileName = "attach_${System.currentTimeMillis()}_$safeName"
        val dest = File(attachmentsDir, fileName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        }
        Uri.fromFile(dest)
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}
