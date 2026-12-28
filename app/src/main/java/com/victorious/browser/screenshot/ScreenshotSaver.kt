package com.victorious.browser.screenshot

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

/** Saves screenshots to the gallery and prepares them for sharing. */
object ScreenshotSaver {

    const val ALBUM = "Victorious Browser"
    private const val JPEG_QUALITY = 90
    private const val SHARE_DIR = "screenshots"

    /** Encode [bitmap] in [format]. */
    fun encode(bitmap: Bitmap, format: ScreenshotLogic.Format): ByteArray {
        val out = ByteArrayOutputStream()
        val compress = if (format == ScreenshotLogic.Format.PNG) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (format == ScreenshotLogic.Format.PNG) 100 else JPEG_QUALITY
        bitmap.compress(compress, quality, out)
        return out.toByteArray()
    }

    /** True when saving to the gallery needs the legacy storage permission (Android 8–9). */
    fun needsLegacyPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    /**
     * Save to Pictures/Victorious Browser. Returns a readable location, or null on failure.
     * Android 10+: MediaStore, no permission. Android 8–9: public Pictures folder
     * (WRITE_EXTERNAL_STORAGE, declared up to API 28, granted at runtime).
     */
    fun saveToGallery(context: Context, bytes: ByteArray, fileName: String, mimeType: String): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, bytes, fileName, mimeType)
        } else {
            saveLegacy(context, bytes, fileName, mimeType)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveViaMediaStore(context: Context, bytes: ByteArray, fileName: String, mimeType: String): String? {
        val resolver = context.contentResolver
        val relPath = Environment.DIRECTORY_PICTURES + "/" + ALBUM
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri: Uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: run {
                runCatching { resolver.delete(uri, null, null) }
                return null
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "$relPath/$fileName"
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, bytes: ByteArray, fileName: String, mimeType: String): String? {
        return try {
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val dir = File(base, ALBUM)
            if (!dir.exists() && !dir.mkdirs()) return null
            val file = File(dir, fileName)
            file.writeBytes(bytes)
            runCatching { MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mimeType), null) }
            file.absolutePath
        } catch (t: Throwable) {
            null
        }
    }

    /** Write to the app cache and open the share sheet through the FileProvider. */
    fun share(context: Context, bytes: ByteArray, fileName: String, mimeType: String): Boolean {
        return try {
            val dir = File(context.cacheDir, SHARE_DIR)
            if (!dir.exists()) dir.mkdirs()
            // Keep only the newest few shared files.
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
            val file = File(dir, fileName)
            file.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".screenshots", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "Share screenshot").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        } catch (t: Throwable) {
            false
        }
    }

    /** Delete shared screenshot files (used when private tabs are cleared, and on demand). */
    fun clearShared(context: Context) {
        runCatching { File(context.cacheDir, SHARE_DIR).listFiles()?.forEach { it.delete() } }
    }
}
