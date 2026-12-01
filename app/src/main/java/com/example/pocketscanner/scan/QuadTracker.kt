package com.example.pocketscanner.scan

import kotlin.math.hypot
import kotlin.math.max

/** What the camera overlay should show after each analysed frame. */
data class TrackerState(
    /** Smoothed outline in upright normalized coordinates, or null when hidden. */
    val quad: Quad? = null,
    /** 1.0 while freshly detected, reduced while the last outline is being held through dropouts. */
    val opacity: Float = 0f,
    /** 0..1 progress toward auto-capture (stable time / required time). */
    val progress: Float = 0f,
    /** True once the page has been steady long enough and an auto-capture should fire. */
    val readyToCapture: Boolean = false,
    val detected: Boolean = false,
)

/**
 * Smooths detections and decides when the page is steady (design doc 4.2).
 * Pure Kotlin and time-based (frame-rate independent), so it can be unit tested.
 */
class QuadTracker(
    private val smoothing: Double = 0.35,
    private val maxMissedFrames: Int = 5,
    private val stableMovePerFrame: Double = 0.015,
    private val stableSeconds: Double = 0.8,
    private val cooldownSeconds: Double = 1.5,
    /** Width / height of the upright frame, so distances are measured in pixel-like units. */
    private val aspect: Double = 3.0 / 4.0,
    private val changedEnoughFraction: Double = 0.08,
) {
    private var smoothed: Quad? = null
    private var previousRaw: Quad? = null
    private var missed = 0
    private var stableSinceNanos = -1L
    private var lastCaptureNanos = Long.MIN_VALUE / 2
    private var lastCapturedQuad: Quad? = null
    private var needsFreshPage = false

    fun reset() {
        smoothed = null; previousRaw = null; missed = 0; stableSinceNanos = -1L
    }

    /** Call right after a capture so the same page is not captured twice. */
    fun markCaptured(nowNanos: Long) {
        lastCaptureNanos = nowNanos
        lastCapturedQuad = smoothed
        needsFreshPage = true
        stableSinceNanos = -1L
    }

    /** Starts the cooldown without requiring a new page, so a failed capture is not retried in a tight loop. */
    fun markFailed(nowNanos: Long) {
        lastCaptureNanos = nowNanos
        stableSinceNanos = -1L
    }

    /**
     * @param raw the detection for this frame, or null
     * @param sharpEnough whether the frame is sharp enough to capture
     * @param autoCapture whether the stable timer should arm auto-capture at all
     */
    fun update(raw: Quad?, nowNanos: Long, sharpEnough: Boolean, autoCapture: Boolean = true): TrackerState {
        if (raw == null) {
            missed++
            stableSinceNanos = -1L
            previousRaw = null
            if (needsFreshPage && missed > maxMissedFrames) needsFreshPage = false // page left the frame
            val held = smoothed
            return if (held != null && missed <= maxMissedFrames) {
                TrackerState(held, opacity = 0.45f, detected = false)
            } else {
                smoothed = null
                TrackerState()
            }
        }
        missed = 0

        val prevSmooth = smoothed
        val sm = if (prevSmooth == null) raw else lerp(prevSmooth, raw, smoothing)
        smoothed = sm

        // Stability: every raw corner moved < 1.5 % of the frame diagonal since the previous frame.
        val diag = hypot(aspect, 1.0)
        val prev = previousRaw
        val steady = prev != null && maxCornerMove(prev, raw) < stableMovePerFrame * diag
        previousRaw = raw
        if (steady && sharpEnough) {
            if (stableSinceNanos < 0) stableSinceNanos = nowNanos
        } else {
            stableSinceNanos = -1L
        }

        if (needsFreshPage) {
            val ref = lastCapturedQuad
            if (ref == null || maxCornerMove(ref, sm) > changedEnoughFraction * diag) needsFreshPage = false
        }

        val stableFor = if (stableSinceNanos < 0) 0.0 else (nowNanos - stableSinceNanos) / 1e9
        val progress = (stableFor / stableSeconds).coerceIn(0.0, 1.0).toFloat()
        val cooled = (nowNanos - lastCaptureNanos) / 1e9 >= cooldownSeconds
        val ready = autoCapture && progress >= 1f && cooled && !needsFreshPage
        return TrackerState(sm, opacity = 1f, progress = if (autoCapture) progress else 0f, readyToCapture = ready, detected = true)
    }

    private fun lerp(a: Quad, b: Quad, k: Double): Quad {
        fun f(p: Pt, q: Pt) = Pt(p.x + k * (q.x - p.x), p.y + k * (q.y - p.y))
        return Quad(f(a.tl, b.tl), f(a.tr, b.tr), f(a.br, b.br), f(a.bl, b.bl))
    }

    private fun maxCornerMove(a: Quad, b: Quad): Double {
        var m = 0.0
        for (i in 0 until 4) {
            val p = a.points[i]
            val q = b.points[i]
            m = max(m, hypot((p.x - q.x) * aspect, p.y - q.y))
        }
        return m
    }
}
