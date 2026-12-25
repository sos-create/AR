package com.soscreate.ar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchRatioFilterTest {
    @Test
    fun weakContactNeedsThreeFramesWhileClearContactNeedsTwo() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.27f))
        assertFalse(filter.update(0.27f))
        assertTrue(filter.update(0.27f))
    }

    @Test
    fun clearContactNeedsTwoConsecutiveFrames() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
    }

    @Test
    fun clearSeparationReleasesImmediately() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
        assertFalse(filter.update(0.62f))
    }

    @Test
    fun normalSeparationNeedsTwoConsecutiveFramesAndAllowsNextTap() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
        assertTrue(filter.update(0.42f))
        assertFalse(filter.update(0.42f))
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
    }

    @Test
    fun draggingNeedsThreeFramesForSmallReleaseButClearGapStillReleasesImmediately() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f, dragging = true))
        assertTrue(filter.update(0.10f, dragging = true))
        assertTrue(filter.update(0.45f, dragging = true))
        assertTrue(filter.update(0.45f, dragging = true))
        assertFalse(filter.update(0.45f, dragging = true))
        assertFalse(filter.update(0.10f, dragging = true))
        assertTrue(filter.update(0.10f, dragging = true))
        assertFalse(filter.update(0.62f, dragging = true))
    }

    @Test
    fun missingFramesReleaseOnlyAfterShortGracePeriod() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f, dragging = true))
        assertTrue(filter.update(0.10f, dragging = true))
        assertTrue(filter.update(null, dragging = true))
        assertTrue(filter.update(null, dragging = true))
        assertFalse(filter.update(null, dragging = true))
    }

    @Test
    fun repeatedPinchReleaseCyclesDoNotLeaveContactLatched() {
        val filter = PinchRatioFilter()
        repeat(6) {
            assertFalse(filter.update(0.12f))
            assertTrue(filter.update(0.12f))
            assertTrue(filter.update(0.38f))
            assertTrue(filter.update(0.42f))
            assertFalse(filter.update(0.42f))
        }
        // A fresh pair of frames can always start the next contact after release.
        assertFalse(filter.update(0.12f))
        assertTrue(filter.update(0.12f))
    }
}
