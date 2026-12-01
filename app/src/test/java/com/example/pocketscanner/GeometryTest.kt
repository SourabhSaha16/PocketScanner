package com.example.pocketscanner

import com.example.pocketscanner.export.ShareHelper
import com.example.pocketscanner.scan.Geometry
import com.example.pocketscanner.scan.Pt
import com.example.pocketscanner.scan.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {

    private val tl = Pt(0.1, 0.1)
    private val tr = Pt(0.9, 0.12)
    private val br = Pt(0.88, 0.9)
    private val bl = Pt(0.12, 0.85)

    private fun assertQuad(expected: Quad, actual: Quad) {
        expected.points.zip(actual.points).forEach { (e, a) ->
            assertEquals(e.x, a.x, 1e-9); assertEquals(e.y, a.y, 1e-9)
        }
    }

    @Test fun ordersAnyPermutationOfCorners() {
        val expected = Quad(tl, tr, br, bl)
        val perms = listOf(
            listOf(tl, tr, br, bl), listOf(br, bl, tl, tr), listOf(tr, tl, bl, br),
            listOf(bl, br, tr, tl), listOf(tr, br, bl, tl),
        )
        perms.forEach { assertQuad(expected, Geometry.orderCorners(it)) }
    }

    @Test fun ordersSkewedAndRotatedQuads() {
        // A page rotated ~30 degrees: TL is still the point with the smallest x + y.
        val a = Pt(0.30, 0.05); val b = Pt(0.95, 0.40); val c = Pt(0.70, 0.95); val d = Pt(0.05, 0.60)
        val q = Geometry.orderCorners(listOf(c, a, d, b))
        assertEquals(a, q.tl); assertEquals(b, q.tr); assertEquals(c, q.br); assertEquals(d, q.bl)
    }

    @Test fun outputSizeUsesLongestOppositeEdges() {
        val q = Quad(Pt(0.0, 0.0), Pt(1000.0, 0.0), Pt(980.0, 1400.0), Pt(20.0, 1500.0))
        val s = Geometry.outputSize(q, maxSide = 10_000)
        assertEquals(1000, s.width)
        assertEquals(1500, s.height)
    }

    @Test fun outputSizeIsCappedToMaxSideKeepingAspect() {
        val q = Quad(Pt(0.0, 0.0), Pt(4000.0, 0.0), Pt(4000.0, 2000.0), Pt(0.0, 2000.0))
        val s = Geometry.outputSize(q, maxSide = 2400)
        assertEquals(2400, s.width)
        assertEquals(1200, s.height)
    }

    @Test fun areaOfUnitSquare() {
        assertEquals(1.0, Quad.full().area(), 1e-12)
        assertEquals(0.8 * 0.8, Quad.inset(0.1).area(), 1e-12)
    }

    @Test fun convexity() {
        assertTrue(Geometry.isConvex(listOf(tl, tr, br, bl)))
        // A dart (concave) shape.
        assertFalse(Geometry.isConvex(listOf(Pt(0.0, 0.0), Pt(1.0, 0.0), Pt(0.5, 0.3), Pt(1.0, 1.0), Pt(0.0, 1.0)).take(5)))
    }

    @Test fun maxAreaQuadPicksOuterCorners() {
        // Square with extra points along the edges and corner bevels.
        val hull = listOf(
            Pt(0.0, 0.0), Pt(0.5, 0.0), Pt(1.0, 0.0), Pt(1.0, 0.5), Pt(1.0, 1.0), Pt(0.5, 1.0), Pt(0.0, 1.0), Pt(0.0, 0.5),
        )
        val q = Geometry.maxAreaQuad(hull)
        assertNotNull(q)
        assertEquals(1.0, Geometry.polygonArea(q!!), 1e-12)
        assertNull(Geometry.maxAreaQuad(hull.take(3)))
    }

    @Test fun serializationRoundTrips() {
        val q = Quad(tl, tr, br, bl)
        assertQuad(q, Quad.parse(q.serialize())!!)
        assertNull(Quad.parse("1,2,3"))
        assertNull(Quad.parse("a,b,c,d,e,f,g,h"))
    }

    @Test fun rotatesNormalizedPointsLikeTheCameraDoes() {
        val p = Pt(0.2, 0.7)
        assertEquals(p, Geometry.rotateNormalized(p, 0))
        // Four quarter turns bring a point back to where it started.
        var r = p
        repeat(4) { r = Geometry.rotateNormalized(r, 90) }
        assertEquals(p.x, r.x, 1e-12); assertEquals(p.y, r.y, 1e-12)
        val half = Geometry.rotateNormalized(p, 180)
        assertEquals(0.8, half.x, 1e-12); assertEquals(0.3, half.y, 1e-12)
        val q90 = Geometry.rotateNormalized(p, 90)
        assertEquals(0.3, q90.x, 1e-12); assertEquals(0.2, q90.y, 1e-12)
        // 270 undoes 90.
        val back = Geometry.rotateNormalized(q90, 270)
        assertEquals(p.x, back.x, 1e-12); assertEquals(p.y, back.y, 1e-12)
    }

    @Test fun sanitizesFileNames() {
        assertEquals("Scan 2026-12-01 10.24", ShareHelper.sanitize("Scan 2026-12-01 10.24"))
        assertEquals("a_b_c", ShareHelper.sanitize("a/b:c"))
        assertEquals("Scan", ShareHelper.sanitize("   ...  "))
        assertEquals("Invoice.pdf", ShareHelper.pdfName("Invoice"))
        assertEquals("Trip - p3.jpg", ShareHelper.jpgName("Trip", 3))
        assertTrue(ShareHelper.sanitize("x".repeat(300)).length <= 80)
    }
}
