package com.soscreate.ar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchRatioFilterTest {
    @Test
    fun pinchNeedsTwoFramesUnlessContactIsVeryClear() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.30f))
        assertTrue(filter.update(0.29f))
    }

    @Test
    fun clearContactEntersImmediately() {
        val filter = PinchRatioFilter()
        assertTrue(filter.update(0.10f))
    }

    @Test
    fun dragReleaseIsMoreTolerantThanOrdinaryPinch() {
        val filter = PinchRatioFilter()
        assertTrue(filter.update(0.10f, dragging = true))
        assertTrue(filter.update(0.80f, dragging = true))
        assertTrue(filter.update(0.80f, dragging = true))
        assertFalse(filter.update(0.80f, dragging = true))
    }

    @Test
    fun clearlyOpenedGapAllowsImmediateSecondTap() {
        val filter = PinchRatioFilter()
        assertTrue(filter.update(0.10f))
        assertFalse(filter.update(0.60f))
        assertTrue(filter.update(0.10f))
    }

    @Test
    fun missingFrameDoesNotImmediatelyDropDraggedPinch() {
        val filter = PinchRatioFilter()
        assertTrue(filter.update(0.10f, dragging = true))
        assertTrue(filter.update(null, dragging = true))
        assertTrue(filter.update(null, dragging = true))
        assertFalse(filter.update(null, dragging = true))
    }
}
