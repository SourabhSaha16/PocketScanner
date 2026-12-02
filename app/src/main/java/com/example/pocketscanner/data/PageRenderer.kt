package com.example.pocketscanner.data

import android.graphics.Bitmap
import com.example.pocketscanner.scan.Enhancer
import com.example.pocketscanner.scan.PageFilter
import com.example.pocketscanner.scan.Quad
import com.example.pocketscanner.scan.QuadDetector
import com.example.pocketscanner.scan.Rgb8
import com.example.pocketscanner.scan.Warper
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/** Glue between Android bitmaps and the pure OpenCV pipeline in `scan/`. */
object PageRenderer {

    fun toMat(bitmap: Bitmap): Mat = Mat().also { Utils.bitmapToMat(bitmap, it) }

    fun argbBitmap(width: Int, height: Int, argb: IntArray): Bitmap =
        Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888)

    /** Runs [QuadDetector] on a bitmap. Null when no page is found. */
    fun detect(bitmap: Bitmap): Quad? {
        val rgba = toMat(bitmap)
        val gray = Mat()
        try {
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            return QuadDetector.detectQuad(gray, rgba)
        } finally {
            rgba.release(); gray.release()
        }
    }

    /** Full-resolution render: warp, rotate, then the chosen filter. */
    fun renderFull(orig: Bitmap, quad: Quad, rotation: Int, filter: PageFilter, strength: Int): Bitmap {
        val src = toMat(orig)
        val warped = Warper.warp(src, quad, Warper.FULL_RES_MAX_SIDE, rotation)
        src.release()
        try {
            val (needRaw, needNorm) = Enhancer.needs(filter, strength)
            val raw = if (needRaw) Enhancer.rgbOf(warped) else null
            val norm = if (needNorm) Enhancer.normalize(warped) else null
            val size = (norm ?: raw)!!
            val argb = IntArray(size.pixels)
            Enhancer.render(raw, norm, filter, strength, argb)
            return argbBitmap(size.width, size.height, argb)
        } finally {
            warped.release()
        }
    }
}

/**
 * Screen-resolution preview used by the editor. Caches the warped pixels (and the normalized
 * copy) for the current quad + rotation, so moving the Enhance slider only re-runs the cheap
 * tone curve (design doc 4.5 / 4.6).
 */
class PreviewPipeline(private val source: Bitmap, private val maxSide: Int = 1200) {
    private var raw: Rgb8? = null
    private var norm: Rgb8? = null
    private var warpedMat: Mat? = null
    private var key: Pair<String, Int>? = null
    private var argb: IntArray = IntArray(0)

    @Synchronized
    fun prepare(quad: Quad, rotation: Int) {
        val k = quad.serialize() to rotation
        if (k == key && warpedMat != null) return
        warpedMat?.release()
        raw = null; norm = null
        val src = PageRenderer.toMat(source)
        warpedMat = Warper.warp(src, quad, maxSide, rotation)
        src.release()
        key = k
    }

    @Synchronized
    fun render(filter: PageFilter, strength: Int): Bitmap {
        val warped = warpedMat ?: error("prepare() first")
        val (needRaw, needNorm) = Enhancer.needs(filter, strength)
        if (needRaw && raw == null) raw = Enhancer.rgbOf(warped)
        if (needNorm && norm == null) norm = Enhancer.normalize(warped)
        val size = (if (needNorm) norm else raw)!!
        if (argb.size != size.pixels) argb = IntArray(size.pixels)
        Enhancer.render(if (needRaw) raw else null, if (needNorm) norm else null, filter, strength, argb)
        return PageRenderer.argbBitmap(size.width, size.height, argb)
    }

    @Synchronized
    fun release() {
        warpedMat?.release(); warpedMat = null
        raw = null; norm = null; key = null
    }
}
