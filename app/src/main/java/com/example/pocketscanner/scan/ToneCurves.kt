package com.example.pocketscanner.scan

import kotlin.math.pow

enum class PageFilter {
    MAGIC, GRAY, BW, ORIGINAL;

    companion object {
        fun parse(s: String?): PageFilter = entries.firstOrNull { it.name == s } ?: MAGIC
    }
}

/**
 * Pure-Kotlin tone curves (design doc section 4.5). Everything works on interleaved 8-bit RGB so it
 * can be unit-tested on the JVM and re-run cheaply while the Enhance slider moves.
 *
 * For MAGIC and GRAY the strength is an *amount*: 0 is the flattened photo untouched, 100 is the
 * strongest clean-up. Two things ramp up with it:
 *  - background normalization (shadow and colour-cast removal) blends in over the first half;
 *  - a gentle levels + gamma curve on brightness only, so contrast rises without boosting colour.
 * For BW the strength is the ink threshold.
 */
object ToneCurves {
    const val DEFAULT_STRENGTH = 50

    private fun clamp01(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v

    /** How much of the normalized image to use: full by strength 50. */
    fun normalizeMix(strength: Int): Float = clamp01(strength.coerceIn(0, 100) / 50f)

    /**
     * Levels + gamma on brightness: v = clamp((n - lo) / (hi - lo), 0, 1) ^ gamma, as a 256-entry LUT.
     * Identity at strength 0.
     */
    fun magicLut(strength: Int): IntArray {
        val a = strength.coerceIn(0, 100) / 100f
        val lo = 0.16f * a
        val hi = 1f - 0.04f * a
        val gamma = 1f + 0.4f * a
        return IntArray(256) { i ->
            val n = i / 255f
            val v = clamp01((n - lo) / (hi - lo)).toDouble().pow(gamma.toDouble()).toFloat()
            (v * 255f + 0.5f).toInt().coerceIn(0, 255)
        }
    }

    fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = clamp01((x - e0) / (e1 - e0))
        return t * t * (3f - 2f * t)
    }

    /** Convenience for callers that only have one image (tests, or raw == normalized). */
    fun apply(rgb: ByteArray, pixels: Int, filter: PageFilter, strength: Int, out: IntArray) =
        apply(rgb, rgb, pixels, filter, strength, out)

    /**
     * Applies [filter] and writes ARGB ints. [raw] is the flattened photo, [norm] its
     * illumination-normalized copy. ORIGINAL needs only [raw], BW only [norm], MAGIC/GRAY both
     * (unless strength >= 50, when only [norm] is read).
     */
    fun apply(raw: ByteArray?, norm: ByteArray?, pixels: Int, filter: PageFilter, strength: Int, out: IntArray) {
        when (filter) {
            PageFilter.ORIGINAL -> {
                val src = raw ?: error("ORIGINAL needs the raw image")
                for (i in 0 until pixels) {
                    val r = src[i * 3].toInt() and 0xFF
                    val g = src[i * 3 + 1].toInt() and 0xFF
                    val b = src[i * 3 + 2].toInt() and 0xFF
                    out[i] = 0xFF shl 24 or (r shl 16) or (g shl 8) or b
                }
            }

            PageFilter.MAGIC, PageFilter.GRAY -> {
                val mix = normalizeMix(strength)
                val n = norm ?: error("$filter needs the normalized image")
                val r0 = if (mix >= 1f) n else raw ?: error("$filter below full strength needs the raw image")
                val lut = magicLut(strength)
                val gray = filter == PageFilter.GRAY
                for (i in 0 until pixels) {
                    val r = blend(r0[i * 3], n[i * 3], mix)
                    val g = blend(r0[i * 3 + 1], n[i * 3 + 1], mix)
                    val b = blend(r0[i * 3 + 2], n[i * 3 + 2], mix)
                    val y = 0.299f * r + 0.587f * g + 0.114f * b
                    var y2 = lut[(y + 0.5f).toInt().coerceIn(0, 255)].toFloat()
                    if (gray) {
                        val v = y2.toInt()
                        out[i] = 0xFF shl 24 or (v shl 16) or (v shl 8) or v
                    } else {
                        // Coloured marks (stamps, highlighter, blue ink) are mid-bright, so the text-darkening
                        // curve would turn them muddy. Hold their brightness back in proportion to how colourful they are.
                        val chroma = maxOf(r, g, b) - minOf(r, g, b)
                        val protect = 0.6f * clamp01(chroma / 140f)
                        y2 += (y - y2) * protect
                        // Keep each pixel's colour offset from its brightness: contrast without extra saturation.
                        val rr = (y2 + (r - y) + 0.5f).toInt().coerceIn(0, 255)
                        val gg = (y2 + (g - y) + 0.5f).toInt().coerceIn(0, 255)
                        val bb = (y2 + (b - y) + 0.5f).toInt().coerceIn(0, 255)
                        out[i] = 0xFF shl 24 or (rr shl 16) or (gg shl 8) or bb
                    }
                }
            }

            PageFilter.BW -> {
                val src = norm ?: error("BW needs the normalized image")
                val s = strength.coerceIn(0, 100) / 100f
                val th = 0.58f + 0.3f * s
                val e0 = th - 0.07f
                val e1 = th + 0.02f
                val lut = IntArray(256) { (smoothstep(e0, e1, it / 255f) * 255f + 0.5f).toInt() }
                for (i in 0 until pixels) {
                    val v = lut[luma(src, i).coerceIn(0, 255)]
                    out[i] = 0xFF shl 24 or (v shl 16) or (v shl 8) or v
                }
            }
        }
    }

    private fun blend(a: Byte, b: Byte, t: Float): Float {
        val x = (a.toInt() and 0xFF).toFloat()
        val y = (b.toInt() and 0xFF).toFloat()
        return x + (y - x) * t
    }

    private fun luma(rgb: ByteArray, i: Int): Int {
        val r = rgb[i * 3].toInt() and 0xFF
        val g = rgb[i * 3 + 1].toInt() and 0xFF
        val b = rgb[i * 3 + 2].toInt() and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b + 0.5f).toInt()
    }
}
