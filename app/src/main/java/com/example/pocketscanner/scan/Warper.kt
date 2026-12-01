package com.example.pocketscanner.scan

import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.geometry.Geometry as CvGeometry
import org.opencv.imgproc.Imgproc

/** Perspective correction (design doc 4.4). */
object Warper {
    const val FULL_RES_MAX_SIDE = 2400

    /**
     * Flattens the page described by [quad] (normalized to [src]) into a new upright Mat,
     * then applies [rotation] (0/90/180/270, clockwise). The caller owns and must release the result.
     */
    fun warp(src: Mat, quad: Quad, maxSide: Int = FULL_RES_MAX_SIDE, rotation: Int = 0): Mat {
        val w = src.cols().toDouble()
        val h = src.rows().toDouble()
        val px = quad.map { Pt(it.x * w, it.y * h) }
        val size = Geometry.outputSize(px, maxSide)

        val from = MatOfPoint2f(*px.points.map { Point(it.x, it.y) }.toTypedArray())
        val to = MatOfPoint2f(
            Point(0.0, 0.0),
            Point(size.width - 1.0, 0.0),
            Point(size.width - 1.0, size.height - 1.0),
            Point(0.0, size.height - 1.0),
        )
        val m = CvGeometry.getPerspectiveTransform(from, to)
        val warped = Mat()
        try {
            Imgproc.warpPerspective(
                src, warped, m, org.opencv.core.Size(size.width.toDouble(), size.height.toDouble()),
                Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE,
            )
        } finally {
            from.release(); to.release(); m.release()
        }
        val code = when (((rotation % 360) + 360) % 360) {
            90 -> Core.ROTATE_90_CLOCKWISE
            180 -> Core.ROTATE_180
            270 -> Core.ROTATE_90_COUNTERCLOCKWISE
            else -> return warped
        }
        val rotated = Mat()
        Core.rotate(warped, rotated, code)
        warped.release()
        return rotated
    }
}
