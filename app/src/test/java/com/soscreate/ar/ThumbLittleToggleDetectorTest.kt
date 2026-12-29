package com.soscreate.ar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThumbLittleToggleDetectorTest {
    @Test fun stableContactTogglesOnlyOnceUntilReleased() {
        val detector = ThumbLittleToggleDetector()
        val open = handWithTipGap(0.8f)
        val touching = handWithTipGap(0.12f)
        assertFalse(detector.update(open))
        assertFalse(detector.update(touching))
        assertTrue(detector.update(touching))
        assertTrue(detector.isContactActive())
        assertFalse(detector.update(touching))
        assertFalse(detector.update(touching))
        assertFalse(detector.update(open))
        assertTrue(detector.isContactActive())
        assertFalse(detector.update(open))
        assertFalse(detector.isContactActive())
        assertFalse(detector.update(touching))
        assertTrue(detector.update(touching))
    }

    @Test fun threeDimensionalDistanceWorksAfterHandRotation() {
        val detector = ThumbLittleToggleDetector()
        val rotatedContact = handWithVector(0.10f, 0.20f, 0.05f)
        assertFalse(detector.update(rotatedContact))
        assertTrue(detector.update(rotatedContact))
    }

    @Test fun incompleteWorldLandmarksCannotToggle() {
        val detector = ThumbLittleToggleDetector()
        assertFalse(detector.update(emptyList()))
        assertFalse(detector.update(emptyList()))
        assertFalse(detector.isContactActive())
    }

    private fun handWithTipGap(gap: Float) = handWithVector(gap, 0f, 0f)
    private fun handWithVector(dx: Float, dy: Float, dz: Float): List<HandPoint> {
        val points = MutableList(21) { HandPoint(0f, 0f, 0f) }
        points[5] = HandPoint(-0.5f, 0f, 0f)
        points[17] = HandPoint(0.5f, 0f, 0f)
        points[4] = HandPoint(0f, 0f, 0f)
        points[8] = HandPoint(0.75f, 0f, 0f)
        points[20] = HandPoint(dx, dy, dz)
        return points
    }
}
