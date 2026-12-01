package com.example.pocketscanner.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.OutputStream
import kotlin.math.max

enum class PdfQuality(val label: String, val longSide: Int, val jpegQuality: Int) {
    STANDARD("Standard", 2000, 80),
    HIGH("High", Int.MAX_VALUE, 90),
}

/** Builds PDFs with the built-in [PdfDocument]. Decodes one page at a time to keep memory flat. */
object PdfExporter {
    private const val PAGE_WIDTH_PT = 595

    fun write(pageFiles: List<File>, quality: PdfQuality, out: OutputStream) {
        val pdf = PdfDocument()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        try {
            pageFiles.forEachIndexed { i, file ->
                val bmp = decode(file, quality) ?: return@forEachIndexed
                val h = (PAGE_WIDTH_PT * bmp.height.toFloat() / bmp.width).toInt().coerceAtLeast(1)
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH_PT, h, i + 1).create())
                page.canvas.drawBitmap(bmp, null, RectF(0f, 0f, PAGE_WIDTH_PT.toFloat(), h.toFloat()), paint)
                pdf.finishPage(page)
                bmp.recycle()
            }
            pdf.writeTo(out)
        } finally {
            pdf.close()
        }
    }

    /** Rough PDF size so the share sheet can show an estimate. */
    fun estimateBytes(pageFiles: List<File>, quality: PdfQuality): Long {
        var total = 0L
        for (f in pageFiles) {
            if (!f.exists()) continue
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, b)
            val side = max(b.outWidth, b.outHeight).coerceAtLeast(1)
            val k = if (quality == PdfQuality.HIGH) 1.0 else minOf(1.0, quality.longSide.toDouble() / side)
            val q = if (quality == PdfQuality.HIGH) 1.0 else 0.85
            total += (f.length() * k * k * q).toLong()
        }
        return total
    }

    private fun decode(file: File, quality: PdfQuality): Bitmap? {
        val full = BitmapFactory.decodeFile(file.path) ?: return null
        val side = max(full.width, full.height)
        if (side <= quality.longSide) return full
        val k = quality.longSide.toFloat() / side
        val scaled = Bitmap.createScaledBitmap(full, (full.width * k).toInt(), (full.height * k).toInt(), true)
        if (scaled !== full) full.recycle()
        return scaled
    }
}
