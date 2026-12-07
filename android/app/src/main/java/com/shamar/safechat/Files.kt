package com.shamar.safechat

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

/** documents + videos: names, sizes, thumbnails, opening with other apps */
object Files {
    data class Info(val name: String, val size: Long, val mime: String)

    fun info(ctx: Context, uri: Uri): Info {
        var name = "file"; var size = -1L
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.let { name = it }
                    if (!c.isNull(1)) size = c.getLong(1)
                }
            }
        } catch (_: Exception) { }
        val mime = ctx.contentResolver.getType(uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        return Info(name.take(120), size, mime)
    }

    /** safe extension for the local copy */
    fun ext(name: String, mime: String): String {
        val e = name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(8)
        if (e.isNotEmpty()) return e
        return MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
    }

    /** small JPEG thumbnail (base64) + duration in ms */
    fun videoInfo(f: File): Pair<String, Long>? = try {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            val frame = r.getFrameAtTime(0) ?: return null
            val scale = minOf(1f, 320f / maxOf(frame.width, frame.height))
            val small = Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt().coerceAtLeast(1), (frame.height * scale).toInt().coerceAtLeast(1), true)
            val out = ByteArrayOutputStream(); small.compress(Bitmap.CompressFormat.JPEG, 60, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP) to dur
        } finally { r.release() }
    } catch (_: Exception) { null }

    fun size(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
    }

    /** open with the phone's viewer / player; false when no app can */
    fun open(ctx: Context, path: String, mime: String?): Boolean {
        val f = File(path)
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val type = mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { ctx.startActivity(i); true } catch (_: ActivityNotFoundException) { false }
    }

    /** share sheet (save to Files, send to other apps) */
    fun share(ctx: Context, path: String, mime: String?) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(path))
        val i = Intent(Intent.ACTION_SEND).setType(mime?.ifBlank { null } ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
