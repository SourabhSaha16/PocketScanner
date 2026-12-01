package com.example.pocketscanner.scan

import kotlin.math.pow

enum class PageFilter {
    MAGIC, GRAY, BW, ORIGINAL;

    companion object {
        fun parse(s: String?): PageFilter = entries.firstOrNull { it.name == s } ?: MAGIC
    }
}

/**
 * Pure-Kotlin tone curves applied to an illumination-normalized RGB image
 * (design doc section 4.5). Everything works on interleaved 8-bit RGB so it can
 * be unit-tested on the JVM and re-run cheaply while the Strength slider moves.
 */
object ToneCurves {
    const val DEFAULT_STRENGTH = 50

    private fun clamp01(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v

    /** Levels + gamma: v = clamp((n - lo) / (0.94 - lo), 0, 1) ^ gamma, as a 256-entry LUT. */
    fun magicLut(strength: Int): IntArray {
        val s = strength.coerceIn(0, 100) / 100f
        val lo = 0.06f + 0.26f * s
        val gamma = 1f + 0.7f * s
        return IntArray(256) { i ->
            val n = i / 255f
            val v = clamp01((n - lo) / (0.94f - lo)).toDouble().pow(gamma.toDouble()).toFloat()
            (v * 255f + 0.5f).toInt().coerceIn(0, 255)
        }
    }

    fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = clamp01((x - e0) / (e1 - e0))
        return t * t * (3f - 2f * t)
    }

    /**
     * Applies [filter] to [rgb] (interleaved R,G,B bytes, [pixels] pixels) and writes ARGB ints.
     * [rgb] is expected to be the *normalized* image for MAGIC/GRAY/BW and the raw image for ORIGINAL.
     */
    fun apply(rgb: ByteArray, pixels: Int, filter: PageFilter, strength: Int, out: IntArray) {
        val s = strength.coerceIn(0, 100) / 100f
        when (filter) {
            PageFilter.ORIGINAL -> for (i in 0 until pixels) {
                val r = rgb[i * 3].toInt() and 0xFF
                val g = rgb[i * 3 + 1].toInt() and 0xFF
                val b = rgb[i * 3 + 2].toInt() and 0xFF
                out[i] = 0xFF shl 24 or (r shl 16) or (g shl 8) or b
            }

            PageFilter.MAGIC -> {
                val lut = magicLut(strength)
                for (i in 0 until pixels) {
                    val r = lut[rgb[i * 3].toInt() and 0xFF]
                    val g = lut[rgb[i * 3 + 1].toInt() and 0xFF]
                    val b = lut[rgb[i * 3 + 2].toInt() and 0xFF]
                    val m = (r + g + b) / 3f
                    val rr = (m + 1.35f * (r - m)).toInt().coerceIn(0, 255)
                    val gg = (m + 1.35f * (g - m)).toInt().coerceIn(0, 255)
                    val bb = (m + 1.35f * (b - m)).toInt().coerceIn(0, 255)
                    out[i] = 0xFF shl 24 or (rr shl 16) or (gg shl 8) or bb
                }
            }

            PageFilter.GRAY -> {
                val lut = magicLut(strength)
                for (i in 0 until pixels) {
                    val l = luma(rgb, i)
                    val v = lut[l.coerceIn(0, 255)]
                    out[i] = 0xFF shl 24 or (v shl 16) or (v shl 8) or v
                }
            }

            PageFilter.BW -> {
                val th = 0.58f + 0.3f * s
                val e0 = th - 0.07f
                val e1 = th + 0.02f
                val lut = IntArray(256) { (smoothstep(e0, e1, it / 255f) * 255f + 0.5f).toInt() }
                for (i in 0 until pixels) {
                    val v = lut[luma(rgb, i).coerceIn(0, 255)]
                    out[i] = 0xFF shl 24 or (v shl 16) or (v shl 8) or v
                }
            }
        }
    }

    private fun luma(rgb: ByteArray, i: Int): Int {
        val r = rgb[i * 3].toInt() and 0xFF
        val g = rgb[i * 3 + 1].toInt() and 0xFF
        val b = rgb[i * 3 + 2].toInt() and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b + 0.5f).toInt()
    }
}
