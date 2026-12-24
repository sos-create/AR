package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandPoseClassifierTest {

    @Test
    fun recognizesVictoryWhenIndexAndMiddleAreExtended() {
        assertEquals("Victory", HandPoseClassifier.classify(handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.EXTENDED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        )))
    }

    @Test
    fun recognizesClosedFistWhenAllFourFingersAreCurled() {
        assertEquals("Closed_Fist", HandPoseClassifier.classify(handPose(
            index = FingerPose.CURLED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        )))
    }

    @Test
    fun recognizesClosedFistAcrossThreeDimensionalHandRotations() {
        val original = handPose(
            index = FingerPose.CURLED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        )
        val rotations = listOf(
            Triple(90f, 0f, 0f),
            Triple(0f, 90f, 0f),
            Triple(0f, 0f, 180f),
            Triple(63f, 41f, -37f),
            Triple(137f, -72f, 219f),
            Triple(248f, 111f, 54f)
        )
        rotations.forEach { (x, y, z) ->
            val rotated = rotate3d(original, x, y, z)
            assertEquals(
                "fist must remain a fist at rotation $x/$y/$z",
                "Closed_Fist",
                HandPoseClassifier.classify(rotated, rotated)
            )
        }
    }

    @Test
    fun openPalmRemainsOpenAfterPalmRollAndTilt() {
        val original = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.EXTENDED,
            ring = FingerPose.EXTENDED,
            little = FingerPose.EXTENDED
        ).toMutableList()
        setThumbExtended(original)
        val rotated = rotate3d(original, 71f, -43f, 128f)
        assertEquals("Open_Palm", HandPoseClassifier.classify(rotated, rotated))
    }

    @Test
    fun recognizesThumbUpSeparatelyFromFist() {
        val points = handPose(
            index = FingerPose.CURLED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        ).toMutableList()
        points[2] = HandPoint(0.38f, 0.68f)
        points[3] = HandPoint(0.34f, 0.53f)
        points[4] = HandPoint(0.31f, 0.35f)
        assertEquals("Thumb_Up", HandPoseClassifier.classify(points))
    }

    @Test
    fun recognisesThumbUpWhenTheWholeHandIsRolledSideways() {
        val original = handPose(
            index = FingerPose.CURLED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        ).toMutableList()
        original[2] = HandPoint(0.38f, 0.68f)
        original[3] = HandPoint(0.34f, 0.53f)
        original[4] = HandPoint(0.31f, 0.35f)
        val rotated = original.map { point ->
            HandPoint(0.5f - (point.y - 0.5f), 0.5f + (point.x - 0.5f), point.z)
        }
        assertEquals("Thumb_Up", HandPoseClassifier.classify(rotated, rotated))
    }

    @Test
    fun recognizesMiddleRingTouchAsSingleClick() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.EXTENDED,
            ring = FingerPose.EXTENDED,
            little = FingerPose.EXTENDED
        ).toMutableList()
        points[16] = points[12]
        assertEquals("Middle_Ring_Click", HandPoseClassifier.classify(points))
    }

    @Test
    fun recognizesMiddleRingTouchAfterHandRotation() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.EXTENDED,
            ring = FingerPose.EXTENDED,
            little = FingerPose.EXTENDED
        ).toMutableList()
        points[16] = points[12]
        val rotated = rotate3d(points, 63f, 41f, -37f)
        assertEquals("Middle_Ring_Click", HandPoseClassifier.classify(rotated, rotated))
    }

    @Test
    fun recognizesOpenPalmWhenAllFourFingersAreExtended() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.EXTENDED,
            ring = FingerPose.EXTENDED,
            little = FingerPose.EXTENDED
        ).toMutableList()
        points[2] = HandPoint(0.42f, 0.70f)
        points[3] = HandPoint(0.32f, 0.71f)
        points[4] = HandPoint(0.22f, 0.73f)
        assertEquals("Open_Palm", HandPoseClassifier.classify(points))
    }

    @Test
    fun recognizesPointingUpWhenOnlyTheIndexFingerIsExtendedAndThumbIsFolded() {
        assertEquals("Pointing_Up", HandPoseClassifier.classify(handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        )))
    }

    @Test
    fun recognizesPointingAfterThumbExtensionWhenThumbExtends() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        ).toMutableList()
        setThumbExtended(points)
        assertEquals("Pointing_Up", HandPoseClassifier.classify(points))
    }

    @Test
    fun keepsPointingGestureWhenThumbExtendsNaturally() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        ).toMutableList()
        points[2] = HandPoint(0.39f, 0.70f)
        points[3] = HandPoint(0.35f, 0.61f)
        points[4] = HandPoint(0.31f, 0.53f)
        assertEquals("Pointing_Up", HandPoseClassifier.classify(points))
    }

    @Test
    fun rejectsThumbTuckedAgainstPalmEvenWhenThumbBonesAreStraight() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        ).toMutableList()
        points[2] = HandPoint(0.39f, 0.70f)
        points[3] = HandPoint(0.34f, 0.66f)
        points[4] = HandPoint(0.30f, 0.62f)
        assertEquals("Pointing_Up", HandPoseClassifier.classify(points))
    }

    @Test
    fun recognizesPointingAfterThumbExtensionAtManyThreeDimensionalCameraAngles() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        ).toMutableList()
        setThumbExtended(points)

        val orientations = listOf(
            Triple(0f, 0f, 0f),
            Triple(90f, 0f, 0f),
            Triple(0f, 90f, 0f),
            Triple(0f, 0f, 180f),
            Triple(63f, 41f, -37f),
            Triple(137f, -72f, 219f),
            Triple(248f, 111f, 54f),
            Triple(-82f, 173f, 301f)
        )

        orientations.forEach { (x, y, z) ->
            val rotated = rotate3d(points, x, y, z)
            assertEquals(
                "failed at rotation x=$x y=$y z=$z",
                "Pointing_Up",
                HandPoseClassifier.classify(rotated, rotated)
            )
        }
    }

    @Test
    fun recognizesPointingAfterThumbExtensionWhenThumbExtendsAlongThePalmWidthAxis() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        ).toMutableList()
        points[2] = HandPoint(0.39f, 0.70f)
        points[3] = HandPoint(0.29f, 0.695f)
        points[4] = HandPoint(0.19f, 0.69f)
        assertEquals("Pointing_Up", HandPoseClassifier.classify(points))
    }

    @Test
    fun rejectsBentThumbEvenWhenItsTipIsFarFromThePalm() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        ).toMutableList()
        points[2] = HandPoint(0.39f, 0.70f)
        points[3] = HandPoint(0.29f, 0.70f)
        points[4] = HandPoint(0.35f, 0.59f)
        assertEquals("Pointing_Up", HandPoseClassifier.classify(points))
    }

    @Test
    fun recognizesPointingAfterThumbExtensionWhenTheWholeHandIsRotated() {
        val points = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        ).toMutableList()
        setThumbExtended(points)
        val rotated = points.map { point ->
            HandPoint(0.5f - (point.y - 0.5f), 0.5f + (point.x - 0.5f), point.z)
        }
        assertEquals("Pointing_Up", HandPoseClassifier.classify(rotated, rotated))
    }

    @Test
    fun recognizesPointingAfterTheWholeHandIsRotated() {
        val original = handPose(
            index = FingerPose.EXTENDED,
            middle = FingerPose.CURLED,
            ring = FingerPose.CURLED,
            little = FingerPose.CURLED
        )
        val rotated = original.map { point ->
            HandPoint(0.5f - (point.y - 0.5f), 0.5f + (point.x - 0.5f), point.z)
        }
        assertEquals("Pointing_Up", HandPoseClassifier.classify(rotated, rotated))
    }

    @Test
    fun rejectsIncompleteLandmarkList() {
        assertNull(HandPoseClassifier.classify(List(10) { HandPoint(0.5f, 0.5f) }))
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

    private enum class FingerPose { EXTENDED, CURLED }

    private fun handPose(
        index: FingerPose,
        middle: FingerPose,
        ring: FingerPose,
        little: FingerPose
    ): List<HandPoint> {
        val points = MutableList(21) { HandPoint(0.5f, 0.6f) }
        points[0] = HandPoint(0.50f, 0.82f)
        setFinger(points, 5, 6, 7, 8, 0.32f, index)
        setFinger(points, 9, 10, 11, 12, 0.44f, middle)
        setFinger(points, 13, 14, 15, 16, 0.56f, ring)
        setFinger(points, 17, 18, 19, 20, 0.67f, little)
        points[1] = HandPoint(0.44f, 0.73f)
        points[2] = HandPoint(0.39f, 0.70f)
        points[3] = HandPoint(0.34f, 0.72f)
        points[4] = HandPoint(0.30f, 0.70f)
        return points
    }

    private fun setThumbExtended(points: MutableList<HandPoint>) {
        // Extend the thumb diagonally/forward, not horizontally along the palm-width axis
        // used by the quick-menu pose.
        points[2] = HandPoint(0.39f, 0.70f)
        points[3] = HandPoint(0.385f, 0.59f)
        points[4] = HandPoint(0.38f, 0.48f)
    }

    private fun setFinger(
        points: MutableList<HandPoint>,
        mcp: Int,
        pip: Int,
        dip: Int,
        tip: Int,
        x: Float,
        pose: FingerPose
    ) {
        if (pose == FingerPose.EXTENDED) {
            points[mcp] = HandPoint(x, 0.60f)
            points[pip] = HandPoint(x - 0.01f, 0.43f)
            points[dip] = HandPoint(x - 0.02f, 0.28f)
            points[tip] = HandPoint(x - 0.025f, 0.12f)
        } else {
            points[mcp] = HandPoint(x, 0.60f)
            points[pip] = HandPoint(x + 0.04f, 0.66f)
            points[dip] = HandPoint(x - 0.01f, 0.73f)
            points[tip] = HandPoint(x - 0.06f, 0.68f)
        }
    }
}
