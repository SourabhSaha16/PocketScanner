package com.example.pocketscanner.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import kotlin.math.max

/** File layout, atomic writes and bitmap decoding for app-private page files (design doc section 5). */
class PageStore(private val context: Context) {
    private val docsDir = File(context.filesDir, "docs")
    val exportsDir = File(context.cacheDir, "exports")

    fun docDir(docId: String) = File(docsDir, docId).also { it.mkdirs() }
    fun orig(docId: String, pageId: String) = File(docDir(docId), "${pageId}_orig.jpg")
    fun proc(docId: String, pageId: String) = File(docDir(docId), "${pageId}_proc.jpg")
    fun thumb(docId: String, pageId: String) = File(docDir(docId), "${pageId}_thumb.jpg")

    fun deletePageFiles(docId: String, pageId: String) {
        orig(docId, pageId).delete(); proc(docId, pageId).delete(); thumb(docId, pageId).delete()
    }

    fun deleteDoc(docId: String) {
        File(docsDir, docId).deleteRecursively()
    }

    /** Wipes temporary share copies. Called on every app start. */
    fun clearExports() {
        exportsDir.deleteRecursively()
        exportsDir.mkdirs()
    }

    fun newExportFile(name: String): File {
        exportsDir.mkdirs()
        return File(exportsDir, name)
    }

    /** Writes to `<target>.tmp` and renames, so a crash never leaves a half-written page. */
    fun writeAtomically(target: File, write: (FileOutputStream) -> Unit) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(tmp).use { write(it); it.fd.sync() }
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw java.io.IOException("Could not write ${target.name}")
            }
        }
    }

    fun saveJpeg(bitmap: Bitmap, target: File, quality: Int) {
        writeAtomically(target) { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
    }

    /** Decodes [file] with a power-of-two sample size, then scales so the long side is <= [maxSide]. */
    fun decodeSampled(file: File, maxSide: Int, applyExif: Boolean = false): Bitmap? {
        if (!file.exists()) return null
        val orientation = if (applyExif) exifOrientation { file.inputStream() } else ExifInterface.ORIENTATION_NORMAL
        return decodeStream(maxSide, orientation) { file.inputStream() }
    }

    fun decodeUri(uri: Uri, maxSide: Int): Bitmap? {
        val resolver = context.contentResolver
        val orientation = exifOrientation { resolver.openInputStream(uri) }
        return decodeStream(maxSide, orientation) { resolver.openInputStream(uri) }
    }

    private inline fun exifOrientation(open: () -> InputStream?): Int = try {
        open()?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            ?: ExifInterface.ORIENTATION_NORMAL
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private inline fun decodeStream(maxSide: Int, orientation: Int, open: () -> InputStream?): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // With inJustDecodeBounds the call returns null by design; only the option fields matter.
        val stream = open() ?: return null
        stream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bmp = open()?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val longSide = max(bmp.width, bmp.height)
        if (longSide > maxSide) {
            val k = maxSide.toFloat() / longSide
            val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt().coerceAtLeast(1), (bmp.height * k).toInt().coerceAtLeast(1), true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }
        return applyOrientation(bmp, orientation)
    }

    private fun applyOrientation(bmp: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bmp
        }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (out !== bmp) bmp.recycle()
        return out
    }
}
