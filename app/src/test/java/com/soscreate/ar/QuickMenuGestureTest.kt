package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickMenuGestureTest {

    private fun openPalmPose(): List<HandPoint> {
        val points = MutableList(21) { HandPoint(0.5f, 0.6f) }
        points[0] = HandPoint(0.59f, 0.85f)

        // All four fingers straight; orientation is irrelevant to the classifier.
        setFinger(points, 5, 6, 7, 8, 0.50f)
        setFinger(points, 9, 10, 11, 12, 0.57f)
        setFinger(points, 13, 14, 15, 16, 0.65f)
        setFinger(points, 17, 18, 19, 20, 0.71f)

        // Thumb extended outward from the palm.
        points[1] = HandPoint(0.48f, 0.68f)
        points[2] = HandPoint(0.40f, 0.65f)
        points[3] = HandPoint(0.31f, 0.65f)
        points[4] = HandPoint(0.22f, 0.66f)
        return points
    }

    private fun setFinger(
        points: MutableList<HandPoint>,
        mcp: Int,
        pip: Int,
        dip: Int,
        tip: Int,
        x: Float
    ) {
        points[mcp] = HandPoint(x, 0.60f)
        points[pip] = HandPoint(x - 0.01f, 0.43f)
        points[dip] = HandPoint(x - 0.02f, 0.28f)
        points[tip] = HandPoint(x - 0.025f, 0.12f)
    }

    @Test
    fun onlyAnatomicalRightHandTriggersOnUnmirroredRearCamera() {
        val pose = openPalmPose()
        assertTrue(QuickMenuGesture.matchesRightHandPose("Left", pose, true))
        assertFalse(QuickMenuGesture.matchesRightHandPose("Right", pose, true))
        assertTrue(QuickMenuGesture.matchesRightHandPose("Right", pose, false))
    }

    @Test
    fun anatomicalLeftHandMapsToMediaPipeRightOnRearCamera() {
        assertTrue(QuickMenuGesture.isAnatomicalLeftHand("Right", unmirroredBackCamera = true))
        assertFalse(QuickMenuGesture.isAnatomicalLeftHand("Left", unmirroredBackCamera = true))
        assertTrue(QuickMenuGesture.isAnatomicalLeftHand("Left", unmirroredBackCamera = false))
    }

    @Test
    fun openPalmStillTriggersAfterFullThreeDimensionalRotation() {
        val original = openPalmPose()
        val rotations = listOf(
            Triple(90f, 0f, 0f),
            Triple(0f, 90f, 0f),
            Triple(63f, 41f, -37f),
            Triple(137f, -72f, 219f),
            Triple(248f, 111f, 54f)
        )
        rotations.forEach { (x, y, z) ->
            val rotated = rotate3d(original, x, y, z)
            assertTrue(
                "failed at rotation x=$x y=$y z=$z",
                QuickMenuGesture.matchesRightHandPose("Left", rotated)
            )
        }
    }

    @Test
    fun aPointingClickPoseDoesNotTriggerQuickMenu() {
        val pose = MutableList(21) { HandPoint(0.5f, 0.6f) }
        pose[0] = HandPoint(0.50f, 0.82f)
        setFinger(pose, 5, 6, 7, 8, 0.32f)
        // Fold the other three fingers.
        listOf(9 to 0.44f, 13 to 0.56f, 17 to 0.67f).forEach { (mcp, x) ->
            pose[mcp] = HandPoint(x, 0.60f)
            pose[mcp + 1] = HandPoint(x + 0.04f, 0.66f)
            pose[mcp + 2] = HandPoint(x - 0.01f, 0.73f)
            pose[mcp + 3] = HandPoint(x - 0.06f, 0.68f)
        }
        pose[2] = HandPoint(0.39f, 0.70f)
        pose[3] = HandPoint(0.385f, 0.59f)
        pose[4] = HandPoint(0.38f, 0.48f)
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

    private fun rotate3d(
        points: List<HandPoint>,
        xDegrees: Float,
        yDegrees: Float,
        zDegrees: Float
    ): List<HandPoint> {
        val centerX = points.map { it.x }.average().toFloat()
        val centerY = points.map { it.y }.average().toFloat()
        val centerZ = points.map { it.z }.average().toFloat()
        val xAngle = Math.toRadians(xDegrees.toDouble())
        val yAngle = Math.toRadians(yDegrees.toDouble())
        val zAngle = Math.toRadians(zDegrees.toDouble())
        val cx = kotlin.math.cos(xAngle).toFloat()
        val sx = kotlin.math.sin(xAngle).toFloat()
        val cy = kotlin.math.cos(yAngle).toFloat()
        val sy = kotlin.math.sin(yAngle).toFloat()
        val cz = kotlin.math.cos(zAngle).toFloat()
        val sz = kotlin.math.sin(zAngle).toFloat()

        return points.map { point ->
            val x0 = point.x - centerX
            val y0 = point.y - centerY
            val z0 = point.z - centerZ
            val x1 = x0
            val y1 = y0 * cx - z0 * sx
            val z1 = y0 * sx + z0 * cx
            val x2 = x1 * cy + z1 * sy
            val y2 = y1
            val z2 = -x1 * sy + z1 * cy
            val x3 = x2 * cz - y2 * sz
            val y3 = x2 * sz + y2 * cz
            HandPoint(x3 + centerX, y3 + centerY, z2 + centerZ)
        }
    }
}
