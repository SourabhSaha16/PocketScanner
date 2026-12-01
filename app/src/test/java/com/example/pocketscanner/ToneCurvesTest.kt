package com.example.pocketscanner

import com.example.pocketscanner.scan.PageFilter
import com.example.pocketscanner.scan.ToneCurves
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToneCurvesTest {

    private fun rgb(vararg px: Int): ByteArray = ByteArray(px.size) { px[it].toByte() }
    private fun red(argb: Int) = (argb shr 16) and 0xFF
    private fun green(argb: Int) = (argb shr 8) and 0xFF
    private fun blue(argb: Int) = argb and 0xFF

    @Test fun magicLutIsMonotonicAndClamped() {
        for (s in listOf(0, 25, 50, 100)) {
            val lut = ToneCurves.magicLut(s)
            assertEquals(256, lut.size)
            assertEquals(0, lut[0])
            assertEquals(255, lut[255])
            for (i in 1..255) assertTrue("s=$s i=$i", lut[i] >= lut[i - 1])
        }
    }

    @Test fun strengthDarkensMidtones() {
        val soft = ToneCurves.magicLut(0)[120]
        val hard = ToneCurves.magicLut(100)[120]
        assertTrue("$hard should be darker than $soft", hard < soft)
    }

    @Test fun magicKeepsWhitePaperWhiteAndTextDark() {
        val out = IntArray(2)
        // paper (n = 1.0) and dark ink (n ~ 0.2)
        ToneCurves.apply(rgb(255, 255, 255, 50, 50, 50), 2, PageFilter.MAGIC, 50, out)
        assertEquals(255, red(out[0])); assertEquals(255, green(out[0])); assertEquals(255, blue(out[0]))
        assertTrue(red(out[1]) < 30)
        assertEquals(0xFF, out[0] ushr 24)
    }

    @Test fun grayOutputHasEqualChannels() {
        val out = IntArray(1)
        ToneCurves.apply(rgb(200, 120, 40), 1, PageFilter.GRAY, 50, out)
        assertEquals(red(out[0]), green(out[0])); assertEquals(green(out[0]), blue(out[0]))
    }

    @Test fun blackAndWhiteIsBinaryAtTheExtremes() {
        val out = IntArray(3)
        ToneCurves.apply(rgb(255, 255, 255, 0, 0, 0, 128, 128, 128), 3, PageFilter.BW, 50, out)
        assertEquals(255, red(out[0]))
        assertEquals(0, red(out[1]))
        // Mid-grey (0.5) is below the 0.73 threshold at strength 50 -> ink.
        assertTrue(red(out[2]) < 10)
    }

    @Test fun originalPassesPixelsThrough() {
        val out = IntArray(1)
        ToneCurves.apply(rgb(10, 20, 30), 1, PageFilter.ORIGINAL, 100, out)
        assertEquals(10, red(out[0])); assertEquals(20, green(out[0])); assertEquals(30, blue(out[0]))
    }

    @Test fun smoothstepEdges() {
        assertEquals(0f, ToneCurves.smoothstep(0.2f, 0.8f, 0.1f), 1e-6f)
        assertEquals(1f, ToneCurves.smoothstep(0.2f, 0.8f, 0.9f), 1e-6f)
        assertEquals(0.5f, ToneCurves.smoothstep(0.2f, 0.8f, 0.5f), 1e-6f)
    }

    @Test fun parsesFilterNamesWithMagicFallback() {
        assertEquals(PageFilter.BW, PageFilter.parse("BW"))
        assertEquals(PageFilter.MAGIC, PageFilter.parse("nonsense"))
        assertEquals(PageFilter.MAGIC, PageFilter.parse(null))
    }
}
