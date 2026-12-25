package com.soscreate.ar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchRatioFilterTest {
    @Test fun weakContactRequiresTwoConsecutiveFrames() {
        val filter=PinchRatioFilter()
        assertFalse(filter.update(0.28f))
        assertTrue(filter.update(0.28f))
    }
    @Test fun firmContactRequiresTwoConsecutiveFrames() {
        val filter=PinchRatioFilter()
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
    }
    @Test fun clearSeparationReleasesImmediately() {
        val filter=PinchRatioFilter()
        filter.update(0.10f);assertTrue(filter.update(0.10f))
        assertFalse(filter.update(0.50f))
        assertFalse(filter.isActive())
    }
    @Test fun missingLandmarkImmediatelyReleasesPinch() {
        val filter=PinchRatioFilter()
        filter.update(0.10f);assertTrue(filter.update(0.10f))
        assertFalse(filter.update(null,dragging=true))
        assertFalse(filter.isActive())
    }
    @Test fun repeatedPinchesRearmAfterRelease() {
        val filter=PinchRatioFilter()
        repeat(5) {
            assertFalse(filter.update(0.18f))
            assertTrue(filter.update(0.18f))
            assertFalse(filter.update(0.50f))
        }
    }
    @Test fun valuesOutsideEnterRangeDoNotStartContact() {
        val filter=PinchRatioFilter()
        repeat(5){assertFalse(filter.update(0.34f))}
        assertFalse(filter.isActive())
    }
}
