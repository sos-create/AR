package com.soscreate.ar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchRatioFilterTest {
    @Test
    fun weakContactNeedsThreeFramesButFirmContactNeedsTwo() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.24f))
        assertFalse(filter.update(0.24f))
        assertTrue(filter.update(0.24f))
    }

    @Test
    fun firmContactNeedsTwoConsecutiveFrames() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
    }

    @Test
    fun anyClearFingerSeparationReleasesImmediately() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
        assertFalse(filter.update(0.32f))
        assertFalse(filter.isActive())
    }

    @Test
    fun smallSeparationDuringDragAlsoReleasesImmediately() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f, dragging = true))
        assertTrue(filter.update(0.10f, dragging = true))
        assertFalse(filter.update(0.31f, dragging = true))
    }

    @Test
    fun missingLandmarkFrameImmediatelyReleasesThePinch() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
        assertFalse(filter.update(null, dragging = true))
        assertFalse(filter.isActive())
    }

    @Test
    fun repeatedPinchReleaseCyclesDoNotLeaveContactLatched() {
        val filter = PinchRatioFilter()
        repeat(6) {
            assertFalse(filter.update(0.12f))
            assertTrue(filter.update(0.12f))
            assertFalse(filter.update(0.33f))
        }
        assertFalse(filter.update(0.12f))
        assertTrue(filter.update(0.12f))
    }

    @Test
    fun weakOrAlmostReleasedContactCannotStartThePress() {
        val filter = PinchRatioFilter()
        repeat(4) { assertFalse(filter.update(0.30f)) }
        assertFalse(filter.isActive())
    }
}
