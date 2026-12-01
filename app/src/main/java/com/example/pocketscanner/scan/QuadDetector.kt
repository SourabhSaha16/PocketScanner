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
 * Finds the page in a grayscale image (design doc 4.1). Shared by live frames, stills and imports.
 * Returns corners ordered TL, TR, BR, BL in normalized 0..1 coordinates of the input image.
 */
object QuadDetector {
    private const val WORK_LONG_SIDE = 500.0
    private const val MAX_HULL_POINTS = 28

    private class Candidate(val quad: List<Pt>, val contourArea: Double, val hullArea: Double)

    fun detectQuad(gray: Mat): Quad? {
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

            val candidates = ArrayList<Candidate>()
            val median = medianOf(blur)
            // Pass 1: automatic thresholds from the median brightness (design doc 4.1).
            edgeCandidates(blur, w, h, candidates, max(10.0, 0.66 * median), max(30.0, 1.33 * median), ::own)
            // Pass 2: a bright desk pushes the automatic thresholds above a pale page's faint edge,
            // so retry with fixed low thresholds before giving up on edges.
            if (candidates.none { score(it, w, h) > 0.0 }) {
                edgeCandidates(blur, w, h, candidates, 12.0, 36.0, ::own)
                // Fallback: the bright region (design doc 4.1 step 4). Textured desks can split Otsu
                // into three classes, so also try the threshold between the two brightest ones.
                for (t in brightThresholds(blur)) brightRegionCandidate(blur, t, candidates, ::own)
            }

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

    /** sqrt(areaFrac) * fill^3 * quadness^8, or 0 when the candidate is rejected. */
    private fun score(c: Candidate, w: Int, h: Int): Double {
        val quadArea = Geometry.polygonArea(c.quad)
        if (quadArea <= 0.0) return 0.0
        val areaFrac = quadArea / (w.toDouble() * h)
        if (areaFrac < 0.08 || areaFrac > 0.985) return 0.0
        val fill = min(1.0, c.contourArea / quadArea)
        val quadness = if (c.hullArea > 0) min(1.0, quadArea / c.hullArea) else 0.0
        if (fill < 0.82 || quadness < 0.9) return 0.0
        return sqrt(areaFrac) * fill.pow(3) * quadness.pow(8)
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
        val kernel = own(Imgproc.getStructuringElement(Imgproc.MORPH_RECT, org.opencv.core.Size(3.0, 3.0)))
        Imgproc.dilate(edges, edges, kernel)

        val contours = ArrayList<MatOfPoint>()
        val hierarchy = own(Mat())
        Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
        try {
            val top = contours.sortedByDescending { CvGeometry.contourArea(it) }.take(5)
            for (contour in top) {
                val area = CvGeometry.contourArea(contour)
                if (area < 0.08 * w * h) continue
                val c2f = MatOfPoint2f(*contour.toArray())
                val approx = MatOfPoint2f()
                try {
                    CvGeometry.approxPolyDP(c2f, approx, 0.02 * CvGeometry.arcLength(c2f, true), true)
                    val pts = approx.toArray()
                    if (pts.size != 4) continue
                    val approxMat = MatOfPoint(*pts)
                    val convex = CvGeometry.isContourConvex(approxMat)
                    approxMat.release()
                    if (!convex) continue
                    val quad = pts.map { Pt(it.x, it.y) }
                    if (Geometry.polygonArea(quad) < 0.15 * w * h) continue
                    out.add(Candidate(quad, area, hullArea(contour)))
                } finally {
                    c2f.release(); approx.release()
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

    private fun hullArea(contour: MatOfPoint): Double {
        val idx = MatOfInt()
        CvGeometry.convexHull(contour, idx)
        val src = contour.toArray()
        val pts = idx.toArray().map { Pt(src[it].x, src[it].y) }
        idx.release()
        return Geometry.polygonArea(pts)
    }

    /** Variance of the Laplacian: a standard sharpness measure. Higher means sharper. */
    fun sharpness(gray: Mat): Double {
        val lap = Mat()
        val mean = org.opencv.core.MatOfDouble()
        val std = org.opencv.core.MatOfDouble()
        try {
            Imgproc.Laplacian(gray, lap, org.opencv.core.CvType.CV_16S)
            Core.meanStdDev(lap, mean, std)
            val s = std.toArray().firstOrNull() ?: 0.0
            return s * s
        } finally {
            lap.release(); mean.release(); std.release()
        }
    }
}
