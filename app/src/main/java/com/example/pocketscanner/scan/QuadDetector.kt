package com.example.pocketscanner.scan

import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.geometry.Geometry as CvGeometry
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Finds the page in a photo (design doc 4.1, extended with colour edges and a straight-line pass).
 * Returns corners ordered TL, TR, BR, BL in normalized 0..1 coordinates of the input image.
 */
object QuadDetector {
    private const val WORK_LONG_SIDE = 500.0
    private const val MAX_HULL_POINTS = 28
    private const val MAX_CONTOURS = 12
    private const val MAX_LINES = 12
    private const val SIDE_PROBE = 4.0
    private const val SIDE_CHUNKS = 6
    private const val CONTRAST_FULL = 24.0
    private val APPROX_EPS = doubleArrayOf(0.02, 0.035, 0.05)

    /** A possible page outline. Line-pass candidates carry their own score instead of contour areas. */
    private class Candidate(
        val quad: List<Pt>, val contourArea: Double, val hullArea: Double, val lineScore: Double? = null,
    )

    /**
     * [gray] is the 1-channel image. [color] (RGB or RGBA, same size) is optional: when given, edges are also
     * searched per colour channel, which finds a white or coloured box against a similarly bright background.
     */
    fun detectQuad(gray: Mat, color: Mat? = null): Quad? {
        if (gray.empty() || gray.channels() != 1) return null
        val owned = ArrayList<Mat>()
        fun <T : Mat> own(m: T): T = m.also { owned.add(it) }
        try {
            val scale = min(1.0, WORK_LONG_SIDE / max(gray.cols(), gray.rows()))
            val small = own(Mat())
            if (scale < 1.0) {
                Imgproc.resize(gray, small, org.opencv.core.Size(), scale, scale, Imgproc.INTER_AREA)
            } else {
                gray.copyTo(small)
            }
            val w = small.cols()
            val h = small.rows()
            if (w < 16 || h < 16) return null
            val blur = own(Mat())
            Imgproc.GaussianBlur(small, blur, org.opencv.core.Size(5.0, 5.0), 0.0)

            val colorPlanes = if (color != null && color.channels() >= 3 && color.size() == gray.size()) {
                colorPlanes(color, w, h, ::own)
            } else emptyList()

            val candidates = ArrayList<Candidate>()
            val median = medianOf(blur)
            // Every pass always runs and the best-scoring candidate wins: on real photos (a box on a cluttered
            // table) the automatic thresholds often find something plausible but wrong.
            // Pass 1: automatic thresholds from the median brightness (design doc 4.1).
            edgeCandidates(blur, w, h, candidates, max(10.0, 0.66 * median), max(30.0, 1.33 * median), ::own)
            // Pass 2: fixed low thresholds, for a pale page on a bright desk whose faint edge pass 1 misses.
            edgeCandidates(blur, w, h, candidates, 12.0, 36.0, ::own)
            // Pass 3: edges in any colour channel. Orange card or white paper on light wood can have almost
            // the same brightness as the background, but very different blue (or red) values.
            if (colorPlanes.isNotEmpty()) colorEdgeCandidates(colorPlanes, w, h, candidates, ::own)
            // Pass 4: the bright region (design doc 4.1 step 4). Textured desks can split Otsu
            // into three classes, so also try the threshold between the two brightest ones.
            for (t in brightThresholds(blur)) brightRegionCandidate(blur, t, candidates, ::own)

            // Pass 5: straight lines. Tolerates gaps (artwork touching an edge) and outlines merged with clutter.
            candidates.addAll(lineCandidates(listOf(blur) + colorPlanes, w, h, ::own))

            var best: Candidate? = null
            var bestScore = 0.0
            for (c in candidates) {
                val s = score(c, w, h)
                if (s > bestScore) { bestScore = s; best = c }
            }
            val b = best ?: return null
            return Geometry.orderCorners(b.quad.map { Pt(it.x / w, it.y / h) })
        } finally {
            owned.forEach { it.release() }
        }
    }

    /** sqrt(areaFrac) * fill^3 * quadness^8 (less for frame-edge patches), or 0 when the candidate is rejected. */
    private fun score(c: Candidate, w: Int, h: Int): Double {
        c.lineScore?.let { return it }
        val quadArea = Geometry.polygonArea(c.quad)
        if (quadArea <= 0.0) return 0.0
        val areaFrac = quadArea / (w.toDouble() * h)
        if (areaFrac < 0.08 || areaFrac > 0.985) return 0.0
        val fill = min(1.0, c.contourArea / quadArea)
        val quadness = if (c.hullArea > 0) min(1.0, quadArea / c.hullArea) else 0.0
        if (fill < 0.82 || quadness < 0.9) return 0.0
        // A page rarely runs off the frame on two sides; a patch of table or wall cut off by the frame often does.
        return sqrt(areaFrac) * fill.pow(3) * quadness.pow(8) * borderPenalty(c.quad, w, h, areaFrac)
    }

    private fun medianOf(gray: Mat): Int {
        val bytes = ByteArray(gray.rows() * gray.cols())
        gray.get(0, 0, bytes)
        val hist = IntArray(256)
        for (b in bytes) hist[b.toInt() and 0xFF]++
        var acc = 0
        val half = bytes.size / 2
        for (i in 0..255) { acc += hist[i]; if (acc >= half) return i }
        return 128
    }

    private fun edgeCandidates(
        blur: Mat, w: Int, h: Int, out: MutableList<Candidate>, lo: Double, hi: Double, own: (Mat) -> Mat,
    ) {
        val edges = own(Mat())
        Imgproc.Canny(blur, edges, lo, hi)
        contourCandidates(edges, w, h, out, own)
    }

    private fun colorEdgeCandidates(planes: List<Mat>, w: Int, h: Int, out: MutableList<Candidate>, own: (Mat) -> Mat) {
        val edges = own(Mat.zeros(h, w, org.opencv.core.CvType.CV_8UC1))
        for (blur in planes) {
            val median = medianOf(blur)
            val e = own(Mat())
            Imgproc.Canny(blur, e, max(10.0, 0.66 * median), max(30.0, 1.33 * median))
            Core.bitwise_or(edges, e, edges)
        }
        contourCandidates(edges, w, h, out, own)
    }

    /** The R, G and B channels at working size, blurred like the gray image. */
    private fun colorPlanes(color: Mat, w: Int, h: Int, own: (Mat) -> Mat): List<Mat> {
        val small = own(Mat())
        Imgproc.resize(color, small, org.opencv.core.Size(w.toDouble(), h.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        val channels = ArrayList<Mat>()
        Core.split(small, channels)
        channels.drop(3).forEach { it.release() }
        return channels.take(3).map { c ->
            own(c)
            own(Mat()).also { Imgproc.GaussianBlur(c, it, org.opencv.core.Size(5.0, 5.0), 0.0) }
        }
    }

    /** Closes small gaps in an edge map, then turns its large contours into quadrilateral candidates. */
    private fun contourCandidates(edges: Mat, w: Int, h: Int, out: MutableList<Candidate>, own: (Mat) -> Mat) {
        val kernel = own(Imgproc.getStructuringElement(Imgproc.MORPH_RECT, org.opencv.core.Size(3.0, 3.0)))
        Imgproc.dilate(edges, edges, kernel)

        val contours = ArrayList<MatOfPoint>()
        val hierarchy = own(Mat())
        // RETR_LIST, not RETR_EXTERNAL: on a cluttered scene the page's outline is often nested inside
        // (or merged into) a larger outline of background edges.
        Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
        try {
            val top = contours.map { it to CvGeometry.contourArea(it) }
                .filter { it.second >= 0.08 * w * h }
                .sortedByDescending { it.second }.take(MAX_CONTOURS)
            for ((contour, area) in top) {
                val c2f = MatOfPoint2f(*contour.toArray())
                try {
                    val perimeter = CvGeometry.arcLength(c2f, true)
                    // Slightly rounded or dog-eared corners need a looser simplification to come out as 4 points.
                    for (eps in APPROX_EPS) {
                        val approx = MatOfPoint2f()
                        try {
                            CvGeometry.approxPolyDP(c2f, approx, eps * perimeter, true)
                            val pts = approx.toArray()
                            if (pts.size != 4) continue
                            val approxMat = MatOfPoint(*pts)
                            val convex = CvGeometry.isContourConvex(approxMat)
                            approxMat.release()
                            if (!convex) continue
                            val quad = pts.map { Pt(it.x, it.y) }
                            if (Geometry.polygonArea(quad) < 0.15 * w * h) break
                            out.add(Candidate(quad, area, hullArea(contour)))
                            break
                        } finally {
                            approx.release()
                        }
                    }
                } finally {
                    c2f.release()
                }
            }
        } finally {
            contours.forEach { it.release() }
        }
    }

    /** Otsu over the whole histogram, then Otsu again over only the brighter pixels. */
    private fun brightThresholds(gray: Mat): List<Int> {
        val bytes = ByteArray(gray.rows() * gray.cols())
        gray.get(0, 0, bytes)
        val hist = IntArray(256)
        for (b in bytes) hist[b.toInt() and 0xFF]++
        val t1 = otsu(hist, 0)
        val t2 = if (t1 < 250) otsu(hist, t1 + 1) else t1
        return if (t2 > t1) listOf(t1, t2) else listOf(t1)
    }

    /** Otsu's threshold restricted to histogram bins >= [from]. Pixels <= result are the dark class. */
    private fun otsu(hist: IntArray, from: Int): Int {
        var total = 0L
        var sum = 0.0
        for (i in from..255) { total += hist[i]; sum += i.toDouble() * hist[i] }
        if (total == 0L) return from
        var wB = 0L
        var sumB = 0.0
        var best = from
        var bestVar = -1.0
        for (t in from..255) {
            wB += hist[t]
            if (wB == 0L) continue
            val wF = total - wB
            if (wF == 0L) break
            sumB += t.toDouble() * hist[t]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val between = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (between > bestVar) { bestVar = between; best = t }
        }
        return best
    }

    private fun brightRegionCandidate(blur: Mat, threshold: Int, out: MutableList<Candidate>, own: (Mat) -> Mat) {
        val bin = own(Mat())
        Imgproc.threshold(blur, bin, threshold.toDouble(), 255.0, Imgproc.THRESH_BINARY)
        val kernel = own(Imgproc.getStructuringElement(Imgproc.MORPH_RECT, org.opencv.core.Size(5.0, 5.0)))
        Imgproc.morphologyEx(bin, bin, Imgproc.MORPH_OPEN, kernel)

        val contours = ArrayList<MatOfPoint>()
        val hierarchy = own(Mat())
        Imgproc.findContours(bin, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        try {
            val largest = contours.maxByOrNull { CvGeometry.contourArea(it) } ?: return
            val area = CvGeometry.contourArea(largest)
            val hullIdx = MatOfInt()
            CvGeometry.convexHull(largest, hullIdx)
            val src = largest.toArray()
            var hull: List<Point> = hullIdx.toArray().map { src[it] }
            hullIdx.release()
            if (hull.size < 4) return

            // Simplify the hull until it has few enough vertices for the brute-force search.
            var eps = 0.004
            while (hull.size > MAX_HULL_POINTS && eps < 0.2) {
                val m = MatOfPoint2f(*hull.toTypedArray())
                val a = MatOfPoint2f()
                CvGeometry.approxPolyDP(m, a, eps * CvGeometry.arcLength(m, true), true)
                hull = a.toArray().toList()
                m.release(); a.release()
                eps *= 1.6
            }
            val hullPts = hull.map { Pt(it.x, it.y) }
            val quad = Geometry.maxAreaQuad(hullPts) ?: return
            out.add(Candidate(quad, area, Geometry.polygonArea(hullPts)))
        } finally {
            contours.forEach { it.release() }
        }
    }

    /** A straight line: y = m*x + c when [horizontal], else x = m*y + c. */
    private class Line(val horizontal: Boolean, val m: Double, val c: Double, val length: Double) {
        fun at(t: Double) = m * t + c
    }

    /**
     * Splits edge pixels by gradient direction: horizontal edges (brightness changes vertically) and vertical
     * edges. Text strokes mostly fall in the "wrong" map for a line running through them, so rows of text
     * can't pose as page edges.
     */
    private fun orientedEdges(planes: List<Mat>, w: Int, h: Int, own: (Mat) -> Mat): Pair<Mat, Mat> {
        val hb = ByteArray(w * h)
        val vb = ByteArray(w * h)
        val eb = ByteArray(w * h)
        val gx = ShortArray(w * h)
        val gy = ShortArray(w * h)
        for (p in planes) {
            // Fixed, fairly low thresholds: a page that differs from the desk by only ~30 levels in one channel
            // must still register. Texture noise is filtered later by direction, straightness and side support.
            val e = own(Mat())
            Imgproc.Canny(p, e, 20.0, 50.0)
            val dx = own(Mat()); val dy = own(Mat())
            Imgproc.Sobel(p, dx, org.opencv.core.CvType.CV_16S, 1, 0)
            Imgproc.Sobel(p, dy, org.opencv.core.CvType.CV_16S, 0, 1)
            e.get(0, 0, eb); dx.get(0, 0, gx); dy.get(0, 0, gy)
            for (i in eb.indices) {
                if (eb[i].toInt() == 0) continue
                val ax = kotlin.math.abs(gx[i].toInt())
                val ay = kotlin.math.abs(gy[i].toInt())
                if (ax * 10 <= ay * 7) hb[i] = -1     // gradient within ~35 deg of vertical -> horizontal edge
                if (ay * 10 <= ax * 7) vb[i] = -1
            }
        }
        val hm = own(Mat(h, w, org.opencv.core.CvType.CV_8UC1)).also { it.put(0, 0, hb) }
        val vm = own(Mat(h, w, org.opencv.core.CvType.CV_8UC1)).also { it.put(0, 0, vb) }
        return hm to vm
    }

    private fun houghLines(edges: Mat, horizontal: Boolean, minLen: Double, own: (Mat) -> Mat): List<Line> {
        val segs = own(Mat())
        Imgproc.HoughLinesP(edges, segs, 1.0, Math.PI / 180, 30, minLen, 10.0)
        // Segments come back as N x 1 (or 1 x N) 4-channel ints; read the whole buffer either way.
        val raw = IntArray((segs.total() * 4).toInt())
        if (raw.isNotEmpty()) segs.get(0, 0, raw)
        val out = ArrayList<Line>()
        for (i in 0 until raw.size / 4) {
            val x1 = raw[i * 4].toDouble(); val y1 = raw[i * 4 + 1].toDouble()
            val x2 = raw[i * 4 + 2].toDouble(); val y2 = raw[i * 4 + 3].toDouble()
            val dx = x2 - x1; val dy = y2 - y1
            val len = kotlin.math.hypot(dx, dy)
            if (horizontal && kotlin.math.abs(dy) <= kotlin.math.abs(dx) * 0.7) {
                val m = dy / dx; out.add(Line(true, m, y1 - m * x1, len))
            } else if (!horizontal && kotlin.math.abs(dx) <= kotlin.math.abs(dy) * 0.7) {
                val m = dx / dy; out.add(Line(false, m, x1 - m * y1, len))
            }
        }
        return out
    }

    private fun lineCandidates(planes: List<Mat>, w: Int, h: Int, own: (Mat) -> Mat): List<Candidate> {
        val (hEdges, vEdges) = orientedEdges(planes, w, h, own)
        val minLen = 0.15 * min(w, h)
        val hl = mergeLines(houghLines(hEdges, true, minLen, own), w / 2.0).take(MAX_LINES)
        val vl = mergeLines(houghLines(vEdges, false, minLen, own), h / 2.0).take(MAX_LINES)
        if (hl.size < 2 || vl.size < 2) return emptyList()

        // Support is measured against slightly thickened maps, so a side may wander by a pixel or two.
        val k = own(Imgproc.getStructuringElement(Imgproc.MORPH_RECT, org.opencv.core.Size(5.0, 5.0)))
        val hs = own(Mat()); Imgproc.dilate(hEdges, hs, k)
        val vs = own(Mat()); Imgproc.dilate(vEdges, vs, k)
        val hpx = ByteArray(w * h); hs.get(0, 0, hpx)
        val vpx = ByteArray(w * h); vs.get(0, 0, vpx)
        val planePx = planes.map { p -> ByteArray(w * h).also { p.get(0, 0, it) } }

        val out = ArrayList<Candidate>()
        for (a in hl.indices) for (b in a + 1 until hl.size) {
            var top = hl[a]; var bottom = hl[b]
            if (top.at(w / 2.0) > bottom.at(w / 2.0)) { val t = top; top = bottom; bottom = t }
            if (bottom.at(w / 2.0) - top.at(w / 2.0) < 0.15 * h) continue
            for (c in vl.indices) for (d in c + 1 until vl.size) {
                var left = vl[c]; var right = vl[d]
                if (left.at(h / 2.0) > right.at(h / 2.0)) { val t = left; left = right; right = t }
                if (right.at(h / 2.0) - left.at(h / 2.0) < 0.15 * w) continue
                val quad = listOf(cross(top, left), cross(top, right), cross(bottom, right), cross(bottom, left))
                if (quad.any { it.x < -0.02 * w || it.x > 1.02 * w || it.y < -0.02 * h || it.y > 1.02 * h }) continue
                val q = quad.map { Pt(it.x.coerceIn(0.0, w - 1.0), it.y.coerceIn(0.0, h - 1.0)) }
                if (!Geometry.isConvex(q) || !anglesSane(q)) continue
                val minSide = 0.12 * min(w, h)
                if ((0 until 4).any { q[it].dist(q[(it + 1) % 4]) < minSide }) continue
                val areaFrac = Geometry.polygonArea(q) / (w.toDouble() * h)
                if (areaFrac < 0.1 || areaFrac > 0.985) continue
                // TL-TR and BR-BL are horizontal sides; TR-BR and BL-TL vertical.
                val sides = listOf(
                    sideSupport(hpx, w, h, q[0], q[1]), sideSupport(vpx, w, h, q[1], q[2]),
                    sideSupport(hpx, w, h, q[2], q[3]), sideSupport(vpx, w, h, q[3], q[0]),
                )
                if (sides.min() < 0.5) continue
                val sup = sides.average()
                if (sup < 0.7) continue
                // A page edge separates two different regions; a row of text has the same background on both sides.
                val contrast = (0 until 4).minOf { sideContrast(planePx, w, h, q, it) }
                val sc = sqrt(areaFrac) * sup.pow(4) * (contrast / CONTRAST_FULL).coerceIn(0.2, 1.0) *
                    borderPenalty(q, w, h, areaFrac)
                out.add(Candidate(q, 0.0, 0.0, lineScore = sc))
            }
        }
        return out.sortedByDescending { it.lineScore }.take(5)
    }

    /**
     * Groups collinear segments (same angle, a few pixels apart) into one line whose length is the sum of its
     * pieces, so an edge broken by artwork still ranks as one long line. Longest first.
     */
    private fun mergeLines(lines: List<Line>, mid: Double): List<Line> {
        class Group(var m: Double, var c: Double, var len: Double)
        val groups = ArrayList<Group>()
        for (l in lines.sortedByDescending { it.length }) {
            val g = groups.firstOrNull { kotlin.math.abs(it.m - l.m) < 0.06 && kotlin.math.abs((it.m * mid + it.c) - l.at(mid)) < 6.0 }
            if (g == null) {
                groups.add(Group(l.m, l.c, l.length))
            } else {
                val t = g.len + l.length
                g.m = (g.m * g.len + l.m * l.length) / t
                g.c = (g.c * g.len + l.c * l.length) / t
                g.len = t
            }
        }
        val horizontal = lines.firstOrNull()?.horizontal ?: true
        return groups.sortedByDescending { it.len }.map { Line(horizontal, it.m, it.c, it.len) }
    }

    private fun cross(hz: Line, vt: Line): Pt {
        // y = a*x + b and x = c*y + d  ->  x = c*(a*x + b) + d
        val x = (vt.m * hz.c + vt.c) / (1 - vt.m * hz.m)
        return Pt(x, hz.at(x))
    }

    private fun anglesSane(q: List<Pt>): Boolean = (0 until 4).all {
        val p = q[(it + 3) % 4]; val o = q[it]; val n = q[(it + 1) % 4]
        val ax = p.x - o.x; val ay = p.y - o.y; val bx = n.x - o.x; val by = n.y - o.y
        val cos = (ax * bx + ay * by) / (kotlin.math.hypot(ax, ay) * kotlin.math.hypot(bx, by) + 1e-9)
        kotlin.math.abs(cos) < 0.6 // corners between ~53 and ~127 degrees
    }

    /**
     * How differently coloured the two sides of side [i] of [q] are. The side is cut into a few stretches; for
     * each, the largest (over the planes) difference between the mean just inside and just outside. Averaging
     * within a stretch cancels text out (same background both sides), while a page whose colour changes along
     * its edge (a printed band) still counts, stretch by stretch.
     */
    private fun sideContrast(planes: List<ByteArray>, w: Int, h: Int, q: List<Pt>, i: Int): Double {
        val a = q[i]; val b = q[(i + 1) % 4]
        val cx = q.sumOf { it.x } / 4; val cy = q.sumOf { it.y } / 4
        val len = a.dist(b).coerceAtLeast(1.0)
        var nx = -(b.y - a.y) / len; var ny = (b.x - a.x) / len
        val mx = (a.x + b.x) / 2; val my = (a.y + b.y) / 2
        if ((cx - mx) * nx + (cy - my) * ny < 0) { nx = -nx; ny = -ny } // point the normal inwards
        val perChunk = max(4, len.toInt() / (2 * SIDE_CHUNKS))
        var total = 0.0
        var chunks = 0
        for (ch in 0 until SIDE_CHUNKS) {
            var best = -1.0
            for (px in planes) {
                var sin = 0.0; var sout = 0.0; var count = 0
                for (k in 0 until perChunk) {
                    val t = (ch + (k + 0.5) / perChunk) / SIDE_CHUNKS
                    val x = a.x + (b.x - a.x) * t; val y = a.y + (b.y - a.y) * t
                    val xi = (x + nx * SIDE_PROBE).toInt(); val yi = (y + ny * SIDE_PROBE).toInt()
                    val xo = (x - nx * SIDE_PROBE).toInt(); val yo = (y - ny * SIDE_PROBE).toInt()
                    if (xi !in 0 until w || yi !in 0 until h || xo !in 0 until w || yo !in 0 until h) continue
                    sin += px[yi * w + xi].toInt() and 0xFF
                    sout += px[yo * w + xo].toInt() and 0xFF
                    count++
                }
                if (count >= perChunk / 2) best = max(best, kotlin.math.abs(sin - sout) / count)
            }
            if (best >= 0) { total += best; chunks++ }
        }
        // A side along the frame border has no outside to compare; treat it as neutral.
        return if (chunks == 0) CONTRAST_FULL else total / chunks
    }

    /** Fraction of points along a side that land on an edge pixel. */
    private fun sideSupport(px: ByteArray, w: Int, h: Int, a: Pt, b: Pt): Double {
        val n = max(8, a.dist(b).toInt())
        var hit = 0
        for (i in 0..n) {
            val t = i.toDouble() / n
            val x = (a.x + (b.x - a.x) * t).toInt().coerceIn(0, w - 1)
            val y = (a.y + (b.y - a.y) * t).toInt().coerceIn(0, h - 1)
            if (px[y * w + x].toInt() != 0) hit++
        }
        return hit.toDouble() / (n + 1)
    }

    private fun borderPenalty(quad: List<Pt>, w: Int, h: Int, areaFrac: Double): Double {
        val mx = 0.015 * w
        val my = 0.015 * h
        val onBorder = quad.count { it.x < mx || it.x > w - 1 - mx || it.y < my || it.y > h - 1 - my }
        return if (onBorder >= 2 && areaFrac < 0.6) 0.25 else 1.0
    }

    private fun hullArea(contour: MatOfPoint): Double {
        val idx = MatOfInt()
        CvGeometry.convexHull(contour, idx)
        val src = contour.toArray()
        val pts = idx.toArray().map { Pt(src[it].x, src[it].y) }
        idx.release()
        return Geometry.polygonArea(pts)
    }

}
