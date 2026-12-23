package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickMenuGestureTest {

    private fun rightHandPose(): List<HandPoint> {
        val points = MutableList(21) { HandPoint(0.5f, 0.6f) }
        points[0] = HandPoint(0.59f, 0.85f)

        // Index finger straight and pointing upward.
        points[5] = HandPoint(0.50f, 0.60f)
        points[6] = HandPoint(0.51f, 0.40f)
        points[7] = HandPoint(0.515f, 0.27f)
        points[8] = HandPoint(0.52f, 0.16f)

        // Middle, ring and little fingers folded down.
        points[9] = HandPoint(0.57f, 0.60f)
        points[10] = HandPoint(0.61f, 0.65f)
        points[11] = HandPoint(0.59f, 0.69f)
        points[12] = HandPoint(0.57f, 0.72f)

        points[13] = HandPoint(0.65f, 0.62f)
        points[14] = HandPoint(0.69f, 0.67f)
        points[15] = HandPoint(0.67f, 0.71f)
        points[16] = HandPoint(0.65f, 0.74f)

        points[17] = HandPoint(0.71f, 0.63f)
        points[18] = HandPoint(0.74f, 0.68f)
        points[19] = HandPoint(0.72f, 0.72f)
        points[20] = HandPoint(0.70f, 0.75f)

        // Thumb is extended horizontally.
        points[1] = HandPoint(0.48f, 0.68f)
        points[2] = HandPoint(0.40f, 0.65f)
        points[3] = HandPoint(0.31f, 0.65f)
        points[4] = HandPoint(0.22f, 0.66f)
        return points
    }

    @Test
    fun onlyAnatomicalRightHandTriggersOnUnmirroredRearCamera() {
        val pose = rightHandPose()
        assertTrue(QuickMenuGesture.matchesRightHandPose("Left", pose, true))
        assertFalse(QuickMenuGesture.matchesRightHandPose("Right", pose, true))
        assertTrue(QuickMenuGesture.matchesRightHandPose("Right", pose, false))
    }

    @Test
    fun sameQuickMenuPoseStillTriggersAfterWristRotation() {
        val original = rightHandPose()
        val rotated = original.map { point ->
            HandPoint(0.5f - (point.y - 0.5f), 0.5f + (point.x - 0.5f), point.z)
        }
        assertTrue(QuickMenuGesture.matchesRightHandPose("Left", rotated))
    }

    @Test
    fun openMiddleFingerDoesNotTrigger() {
        val pose = rightHandPose().toMutableList()
        pose[9] = HandPoint(0.57f, 0.60f)
        pose[10] = HandPoint(0.58f, 0.40f)
        pose[12] = HandPoint(0.59f, 0.16f)
        assertFalse(QuickMenuGesture.matchesRightHandPose("Left", pose))
    }

    @Test
    fun quickMenuOpensOnceAfterThreeSeconds() {
        val detector = QuickMenuHoldDetector(3_000L)
        assertFalse(detector.update(true, 100L))
        assertFalse(detector.update(true, 1_500L))
        assertEquals(0.5f, detector.progress(1_600L), 0.01f)
        assertTrue(detector.update(true, 3_100L))
        assertFalse(detector.update(true, 3_200L))
    }

    @Test
    fun briefTrackingDropDoesNotResetTheThreeSecondHold() {
        val detector = QuickMenuHoldDetector(3_000L, 180L)
        detector.update(true, 0L)
        detector.update(false, 1_400L)
        assertFalse(detector.update(true, 1_500L))
        assertTrue(detector.update(true, 3_020L))
    }

    @Test
    fun releasingPoseResetsHoldAndAllowsAnotherOpening() {
        val detector = QuickMenuHoldDetector(3_000L, 100L)
        detector.update(true, 0L)
        assertTrue(detector.update(true, 3_000L))
        detector.update(false, 3_100L)
        detector.update(false, 3_201L)
        assertFalse(detector.update(true, 3_300L))
        assertTrue(detector.update(true, 6_300L))
    }
}
