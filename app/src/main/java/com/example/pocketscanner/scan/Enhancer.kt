package com.example.pocketscanner.scan

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc
import kotlin.math.max

/** Interleaved 8-bit RGB pixels. */
class Rgb8(val width: Int, val height: Int, val data: ByteArray) {
    val pixels: Int get() = width * height
}

/** Illumination normalization plus the filter pipeline (design doc 4.5). */
object Enhancer {

    /** Copies a 3- or 4-channel Mat (RGB/RGBA) into plain RGB bytes. */
    fun rgbOf(mat: Mat): Rgb8 {
        val rgb = toRgb(mat)
        try {
            val bytes = ByteArray(rgb.rows() * rgb.cols() * 3)
            rgb.get(0, 0, bytes)
            return Rgb8(rgb.cols(), rgb.rows(), bytes)
        } finally {
            if (rgb !== mat) rgb.release()
        }
    }

    /**
     * Removes shadows and colour casts: per channel, estimate the paper background
     * (downscale 1/16 -> dilate 7x7 to drop the text -> blur 9x9 -> upscale) and divide by it.
     */
    fun normalize(mat: Mat): Rgb8 {
        val rgb = toRgb(mat)
        val channels = ArrayList<Mat>()
        val outs = ArrayList<Mat>()
        val merged = Mat()
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, org.opencv.core.Size(7.0, 7.0))
        try {
            Core.split(rgb, channels)
            val smallW = max(1, rgb.cols() / 16)
            val smallH = max(1, rgb.rows() / 16)
            for (c in channels) {
                val small = Mat()
                val bg = Mat()
                val n = Mat()
                try {
                    Imgproc.resize(c, small, org.opencv.core.Size(smallW.toDouble(), smallH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
                    Imgproc.dilate(small, small, kernel)
                    Imgproc.GaussianBlur(small, small, org.opencv.core.Size(9.0, 9.0), 0.0)
                    Imgproc.resize(small, bg, c.size(), 0.0, 0.0, Imgproc.INTER_LINEAR)
                    Core.max(bg, Scalar(24.0), bg)
                    Core.divide(c, bg, n, 255.0, CvType.CV_8U)
                } finally {
                    small.release(); bg.release()
                }
                outs.add(n)
            }
            Core.merge(outs, merged)
            val bytes = ByteArray(merged.rows() * merged.cols() * 3)
            merged.get(0, 0, bytes)
            return Rgb8(merged.cols(), merged.rows(), bytes)
        } finally {
            kernel.release(); merged.release()
            channels.forEach { it.release() }
            outs.forEach { it.release() }
            if (rgb !== mat) rgb.release()
        }
    }

    /** Which source images [filter] needs at [strength]: (raw, normalized). */
    fun needs(filter: PageFilter, strength: Int): Pair<Boolean, Boolean> = when (filter) {
        PageFilter.ORIGINAL -> true to false
        PageFilter.BW -> false to true
        PageFilter.MAGIC, PageFilter.GRAY -> (ToneCurves.normalizeMix(strength) < 1f) to true
    }

    /** Writes ARGB pixels for [filter]; pass the sources [needs] asks for (the others may be null). */
    fun render(raw: Rgb8?, normalized: Rgb8?, filter: PageFilter, strength: Int, out: IntArray) {
        val size = normalized ?: raw ?: error("missing source for $filter")
        ToneCurves.apply(raw?.data, normalized?.data, size.pixels, filter, strength, out)
    }

    private fun toRgb(mat: Mat): Mat = when (mat.channels()) {
        3 -> mat
        4 -> Mat().also { Imgproc.cvtColor(mat, it, Imgproc.COLOR_RGBA2RGB) }
        1 -> Mat().also { Imgproc.cvtColor(mat, it, Imgproc.COLOR_GRAY2RGB) }
        else -> error("unsupported channel count ${mat.channels()}")
    }
}
