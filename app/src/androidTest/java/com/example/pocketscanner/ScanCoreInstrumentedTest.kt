package com.example.pocketscanner

import android.graphics.Bitmap
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.pocketscanner.data.PageRenderer
import com.example.pocketscanner.scan.PageFilter
import com.example.pocketscanner.scan.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import kotlin.math.hypot

@RunWith(AndroidJUnit4::class)
class ScanCoreInstrumentedTest {

    companion object {
        @JvmStatic @BeforeClass fun loadOpenCv() {
            assertTrue("OpenCV must load", OpenCVLoader.initLocal())
        }
    }

    /** Largest corner error as a fraction of the image diagonal (normalized coords, scaled to pixels). */
    private fun cornerError(found: Quad, truth: Quad, w: Int, h: Int): Double {
        val diag = hypot(w.toDouble(), h.toDouble())
        return found.points.zip(truth.points).maxOf { (a, b) -> hypot((a.x - b.x) * w, (a.y - b.y) * h) } / diag
    }

    @Test fun detectsTheCornersOnAtLeastTwelveOfFifteenScenes() {
        val scenes = SyntheticScenes.all()
        assertEquals(15, scenes.size)
        var good = 0
        for (s in scenes) {
            val q = PageRenderer.detect(s.bitmap)
            val err = q?.let { cornerError(it, s.corners, s.bitmap.width, s.bitmap.height) }
            Log.i("ScanCoreTest", "${s.name}: " + (err?.let { "%.2f%%".format(it * 100) } ?: "NOT FOUND"))
            if (err != null && err <= 0.02) good++
        }
        Log.i("ScanCoreTest", "detected within 2%: $good / 15")
        assertTrue("only $good of 15 scenes within 2% of the diagonal", good >= 12)
    }

    @Test fun findsAColouredPanelThatMatchesTheBackgroundsBrightness() {
        val s = SyntheticScenes.boxOnWood()
        val q = PageRenderer.detect(s.bitmap)
        assertNotNull("box panel not found", q)
        val err = cornerError(q!!, s.corners, s.bitmap.width, s.bitmap.height)
        Log.i("ScanCoreTest", "box on wood: %.2f%%".format(err * 100))
        assertTrue("box panel corners off by %.2f%% of the diagonal".format(err * 100), err <= 0.02)
    }

    @Test fun magicFilterWhitensPaperAndKeepsTextDark() {
        // A shadowed page: the left side is much darker than the right.
        val scene = SyntheticScenes.scene("shadow", SyntheticScenes.Desk.GRAY, Quad.parse("0.2,0.1,0.8,0.1,0.8,0.9,0.2,0.9")!!, shadow = true)
        val quad = PageRenderer.detect(scene.bitmap) ?: scene.corners
        val out: Bitmap = PageRenderer.renderFull(scene.bitmap, quad, 0, PageFilter.MAGIC, 50)
        assertNotNull(out)

        val lum = IntArray(out.width * out.height)
        val px = IntArray(out.width * out.height)
        out.getPixels(px, 0, out.width, 0, 0, out.width, out.height)
        for (i in px.indices) {
            val c = px[i]
            lum[i] = (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)).toInt()
        }
        val sorted = lum.sortedArray()
        val median = sorted[sorted.size / 2]
        val p5 = sorted[sorted.size / 20]
        Log.i("ScanCoreTest", "median=$median p5=$p5")
        assertTrue("median paper luminance $median", median >= 240)
        assertTrue("text p5 $p5", p5 <= 60)
    }

    @Test fun everyFilterProducesAFullSizeImage() {
        val scene = SyntheticScenes.all().first()
        for (f in PageFilter.entries) {
            val out = PageRenderer.renderFull(scene.bitmap, scene.corners, 90, f, 70)
            assertTrue("$f produced an empty image", out.width > 100 && out.height > 100)
            // 90 degree rotation turns a portrait page into landscape.
            assertTrue("$f should be landscape after rotating", out.width > out.height)
        }
    }
}
