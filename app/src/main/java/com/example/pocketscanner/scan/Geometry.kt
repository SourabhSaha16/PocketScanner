package com.example.pocketscanner.scan

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A point. Coordinates are normalized to 0..1 unless a function says otherwise. */
data class Pt(val x: Double, val y: Double) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(k: Double) = Pt(x * k, y * k)
    fun dist(o: Pt) = hypot(x - o.x, y - o.y)
}

/** Four corners ordered top-left, top-right, bottom-right, bottom-left. */
data class Quad(val tl: Pt, val tr: Pt, val br: Pt, val bl: Pt) {
    val points: List<Pt> get() = listOf(tl, tr, br, bl)

    fun area(): Double = Geometry.polygonArea(points)

    fun map(f: (Pt) -> Pt) = Quad(f(tl), f(tr), f(br), f(bl))

    fun serialize(): String =
        points.joinToString(",") { "${it.x},${it.y}" }

    companion object {
        /** Whole frame, inset by [inset] on every side (a fraction of the frame). */
        fun inset(inset: Double = 0.04) = Quad(
            Pt(inset, inset), Pt(1 - inset, inset), Pt(1 - inset, 1 - inset), Pt(inset, 1 - inset)
        )

        fun full() = inset(0.0)

        fun parse(s: String): Quad? {
            val v = s.split(",").mapNotNull { it.trim().toDoubleOrNull() }
            if (v.size != 8) return null
            return Quad(Pt(v[0], v[1]), Pt(v[2], v[3]), Pt(v[4], v[5]), Pt(v[6], v[7]))
        }
    }
}

data class Size(val width: Int, val height: Int)

object Geometry {

    fun polygonArea(p: List<Pt>): Double {
        var a = 0.0
        for (i in p.indices) {
            val j = (i + 1) % p.size
            a += p[i].x * p[j].y - p[j].x * p[i].y
        }
        return abs(a) / 2.0
    }

    /**
     * Orders four arbitrary corners as TL, TR, BR, BL: sort by angle around the
     * centroid, then rotate the list so the first point has the smallest x + y.
     */
    fun orderCorners(pts: List<Pt>): Quad {
        require(pts.size == 4) { "need exactly 4 points" }
        val cx = pts.sumOf { it.x } / 4.0
        val cy = pts.sumOf { it.y } / 4.0
        // Screen coordinates (y down): increasing atan2 goes clockwise on screen.
        val sorted = pts.sortedBy { atan2(it.y - cy, it.x - cx) }
        val start = sorted.indices.minBy { sorted[it].x + sorted[it].y }
        val r = List(4) { sorted[(start + it) % 4] }
        return Quad(r[0], r[1], r[2], r[3])
    }

    /**
     * Pixel size of the flattened page for a quad given in pixel coordinates:
     * W = max(|TL-TR|, |BL-BR|), H = max(|TL-BL|, |TR-BR|), scaled down so the long side <= [maxSide].
     */
    fun outputSize(q: Quad, maxSide: Int): Size {
        val w = max(q.tl.dist(q.tr), q.bl.dist(q.br))
        val h = max(q.tl.dist(q.bl), q.tr.dist(q.br))
        if (w < 1.0 || h < 1.0) return Size(1, 1)
        val k = min(1.0, maxSide / max(w, h))
        return Size(max(1, (w * k).roundToInt()), max(1, (h * k).roundToInt()))
    }

    fun isConvex(p: List<Pt>): Boolean {
        var sign = 0
        for (i in p.indices) {
            val a = p[i]
            val b = p[(i + 1) % p.size]
            val c = p[(i + 2) % p.size]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            val s = if (cross > 1e-12) 1 else if (cross < -1e-12) -1 else 0
            if (s != 0) {
                if (sign == 0) sign = s else if (sign != s) return false
            }
        }
        return true
    }

    /**
     * Maximum-area quadrilateral whose vertices are chosen (in order) from a convex
     * polygon's vertices. O(n^4) over n <= ~30 points, which is trivial.
     */
    fun maxAreaQuad(hull: List<Pt>): List<Pt>? {
        val n = hull.size
        if (n < 4) return null
        var best = -1.0
        var bi = 0; var bj = 0; var bk = 0; var bl = 0
        for (i in 0 until n - 3) for (j in i + 1 until n - 2) for (k in j + 1 until n - 1) for (l in k + 1 until n) {
            val a = quadArea(hull[i], hull[j], hull[k], hull[l])
            if (a > best) { best = a; bi = i; bj = j; bk = k; bl = l }
        }
        return listOf(hull[bi], hull[bj], hull[bk], hull[bl])
    }

    private fun quadArea(a: Pt, b: Pt, c: Pt, d: Pt): Double =
        abs((a.x * b.y - b.x * a.y) + (b.x * c.y - c.x * b.y) + (c.x * d.y - d.x * c.y) + (d.x * a.y - a.x * d.y)) / 2.0

    /**
     * Rotates a point in normalized upright-sensor coordinates by the clockwise [degrees]
     * that CameraX reports (rotationDegrees) to land in upright display coordinates.
     */
    fun rotateNormalized(p: Pt, degrees: Int): Pt = when (((degrees % 360) + 360) % 360) {
        90 -> Pt(1 - p.y, p.x)
        180 -> Pt(1 - p.x, 1 - p.y)
        270 -> Pt(p.y, 1 - p.x)
        else -> p
    }

    fun clamp01(p: Pt) = Pt(p.x.coerceIn(0.0, 1.0), p.y.coerceIn(0.0, 1.0))
}
