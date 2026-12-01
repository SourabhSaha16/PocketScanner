package com.example.pocketscanner

import com.example.pocketscanner.scan.Pt
import com.example.pocketscanner.scan.Quad
import com.example.pocketscanner.scan.QuadTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuadTrackerTest {
    private val ms = 1_000_000L
    private val page = Quad.inset(0.1)

    private fun shifted(q: Quad, dx: Double) = q.map { Pt(it.x + dx, it.y) }

    @Test fun smoothsTowardNewDetections() {
        val t = QuadTracker()
        t.update(page, 0, true)
        val s = t.update(shifted(page, 0.1), 33 * ms, true)
        val moved = s.quad!!.tl.x - page.tl.x
        assertEquals(0.035, moved, 1e-9) // 0.35 * 0.1
    }

    @Test fun capturesAfterEightHundredMillisecondsOfStillness() {
        val t = QuadTracker()
        var ready = false
        var firstReady = -1L
        for (i in 0..60) {
            val now = i * 33L * ms
            if (t.update(page, now, true).readyToCapture && !ready) { ready = true; firstReady = i * 33L }
        }
        assertTrue(ready)
        assertTrue("fired at $firstReady ms", firstReady in 800L..900L)
    }

    @Test fun movementResetsTheStableTimer() {
        val t = QuadTracker()
        var q = page
        for (i in 0..60) {
            q = shifted(page, if (i % 2 == 0) 0.0 else 0.05) // jitter > 1.5 % of the diagonal
            assertFalse(t.update(q, i * 33L * ms, true).readyToCapture)
        }
    }

    @Test fun blurryFramesNeverTriggerCapture() {
        val t = QuadTracker()
        for (i in 0..60) assertFalse(t.update(page, i * 33L * ms, sharpEnough = false).readyToCapture)
    }

    @Test fun manualModeNeverAutoCaptures() {
        val t = QuadTracker()
        for (i in 0..60) assertFalse(t.update(page, i * 33L * ms, true, autoCapture = false).readyToCapture)
    }

    @Test fun holdsOutlineThroughShortDropoutsThenHides() {
        val t = QuadTracker()
        t.update(page, 0, true)
        for (i in 1..5) {
            val s = t.update(null, i * 33L * ms, true)
            assertNotNull(s.quad); assertTrue(s.opacity < 1f)
        }
        assertNull(t.update(null, 6 * 33L * ms, true).quad)
    }

    @Test fun doesNotCaptureTheSamePageTwice() {
        val t = QuadTracker()
        var now = 0L
        var fired = false
        while (!fired && now < 5_000 * ms) { fired = t.update(page, now, true).readyToCapture; now += 33 * ms }
        assertTrue(fired)
        t.markCaptured(now)
        // Same page stays in view for 10 s: no second capture.
        val end = now + 10_000 * ms
        while (now < end) { assertFalse(t.update(page, now, true).readyToCapture); now += 33 * ms }
    }

    @Test fun capturesAgainAfterAPageLeavesAndAnotherArrives() {
        val t = QuadTracker()
        var now = 0L
        var fired = false
        while (!fired) { fired = t.update(page, now, true).readyToCapture; now += 33 * ms }
        t.markCaptured(now)
        repeat(10) { t.update(null, now, true); now += 33 * ms } // page leaves
        var second = false
        val end = now + 4_000 * ms
        while (!second && now < end) { second = t.update(page, now, true).readyToCapture; now += 33 * ms }
        assertTrue(second)
    }

    @Test fun capturesAgainWhenTheNewPageIsClearlyDifferent() {
        val t = QuadTracker()
        var now = 0L
        var fired = false
        while (!fired) { fired = t.update(page, now, true).readyToCapture; now += 33 * ms }
        t.markCaptured(now)
        val other = Quad.inset(0.3)
        var second = false
        val end = now + 6_000 * ms
        while (!second && now < end) { second = t.update(other, now, true).readyToCapture; now += 33 * ms }
        assertTrue(second)
    }
}
