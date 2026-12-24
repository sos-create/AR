package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandGestureLogicTest {

    @Test
    fun mapsCameraCenterToCenterOfVisibleSquareCrop() {
        val x = 0.5f
        val cropY = 0.68f
        val frameWidth = 640
        val frameHeight = 480
        val side = 480f * HandGestureLogic.CAMERA_CROP_SCALE
        val top = (frameHeight - side) * cropY
        val centerY = (top + side / 2f) / frameHeight

        val mapped = HandGestureLogic.mapToVisibleCrop(
            frameWidth,
            frameHeight,
            x,
            centerY,
            cropY
        )

        assertEquals(0.5f, mapped.first, 0.001f)
        assertEquals(0.5f, mapped.second, 0.001f)
    }

    @Test
    fun mapsVisibleCropCornersToZeroAndOne() {
        val width = 640
        val height = 480
        val side = 480f * HandGestureLogic.CAMERA_CROP_SCALE
        val left = (width - side) / 2f
        val top = (height - side) * 0.68f

        val topLeft = HandGestureLogic.mapToVisibleCrop(
            width, height, left / width, top / height, 0.68f
        )
        val bottomRight = HandGestureLogic.mapToVisibleCrop(
            width,
            height,
            (left + side) / width,
            (top + side) / height,
            0.68f
        )

        assertEquals(0f, topLeft.first, 0.001f)
        assertEquals(0f, topLeft.second, 0.001f)
        assertEquals(1f, bottomRight.first, 0.001f)
        assertEquals(1f, bottomRight.second, 0.001f)
    }

    @Test
    fun thumbContactCursorUsesSmallPadOffsetBeyondTheLandmark() {
        val point = HandGestureLogic.extendThumbTip(
            tip = HandPoint(0.50f, 0.40f, 0.02f),
            previousJoint = HandPoint(0.40f, 0.50f, 0.00f)
        )
        assertEquals(0.508f, point.x, 0.0001f)
        assertEquals(0.392f, point.y, 0.0001f)
        assertEquals(0.0216f, point.z, 0.0001f)
    }

    @Test
    fun thumbContactCursorFallsBackToLandmarkWhenJointIsMissing() {
        val tip = HandPoint(0.50f, 0.40f, 0.02f)
        assertEquals(tip, HandGestureLogic.extendThumbTip(tip, null))
    }

    @Test
    fun pinchUsesPalmRelativeEnterAndExitThresholds() {
        assertFalse(HandGestureLogic.isPinching(0.34f, false))
        assertTrue(HandGestureLogic.isPinching(0.25f, false))
        assertTrue(HandGestureLogic.isPinching(0.40f, true))
        assertFalse(HandGestureLogic.isPinching(0.50f, true))
    }

    @Test
    fun stabilizerUsesMajorityVoteAndThreeEmptyFramesToRelease() {
        val stabilizer = GestureStabilizer(windowFrames = 5, votesRequired = 3)

        assertEquals("", stabilizer.update("Open_Palm"))
        assertEquals("", stabilizer.update("Open_Palm"))
        assertEquals("Open_Palm", stabilizer.update("Open_Palm"))
        assertEquals("Open_Palm", stabilizer.update(""))
        assertEquals("Open_Palm", stabilizer.update(""))
        assertEquals("", stabilizer.update(""))
    }

    @Test
    fun oneFrameGestureNoiseDoesNotChangeTheStablePose() {
        val stabilizer = GestureStabilizer(windowFrames = 5, votesRequired = 3)
        stabilizer.update("Open_Palm")
        stabilizer.update("Open_Palm")
        assertEquals("Open_Palm", stabilizer.update("Open_Palm"))
        assertEquals("Open_Palm", stabilizer.update("Victory"))
        assertEquals("Open_Palm", stabilizer.update("Victory"))
        assertEquals("Victory", stabilizer.update("Victory"))
    }

    @Test
    fun pinchRatioIsNormalizedByPalmWidth() {
        val points = MutableList(21) { HandPoint(0f, 0f, 0f) }
        points[5] = HandPoint(0f, 0f, 0f)
        points[17] = HandPoint(1f, 0f, 0f)
        points[4] = HandPoint(0.35f, 0f, 0f)
        points[8] = HandPoint(0.65f, 0f, 0f)
        assertEquals(0.30f, HandGestureLogic.pinchRatio(points)!!, 0.0001f)
    }

    @Test
    fun thumbExtensionClickRequiresFoldedPoseThenTwoExtensionFrames() {
        val controller = ThumbExtensionClickController(enterFramesRequired = 2, releaseFramesRequired = 3)
        repeat(5) { assertFalse(controller.update(clickPose = true)) }
        repeat(3) { assertFalse(controller.update(clickPose = false, foldedPose = true)) }
        assertFalse(controller.update(clickPose = true))
        assertTrue(controller.update(clickPose = true))
        repeat(5) { assertFalse(controller.update(clickPose = true)) }
    }

    @Test
    fun bendingThumbAfterClickDoesNotClickAndThreeFoldedFramesRearmIt() {
        val controller = ThumbExtensionClickController(enterFramesRequired = 2, releaseFramesRequired = 3)
        repeat(3) { assertFalse(controller.update(clickPose = false, foldedPose = true)) }
        assertFalse(controller.update(clickPose = true))
        assertTrue(controller.update(clickPose = true))

        // A short fold is not enough; only three uninterrupted folded frames re-arm the click.
        repeat(2) { assertFalse(controller.update(clickPose = false, foldedPose = true)) }
        assertFalse(controller.update(clickPose = true))
        repeat(3) { assertFalse(controller.update(clickPose = false, foldedPose = true)) }
        assertFalse(controller.update(clickPose = true))
        assertTrue(controller.update(clickPose = true))
    }

    @Test
    fun losingHandDisarmsClickUntilFoldedPoseIsSeenAgain() {
        val controller = ThumbExtensionClickController(enterFramesRequired = 1, releaseFramesRequired = 2)
        assertFalse(controller.update(clickPose = false, foldedPose = true))
        assertFalse(controller.update(clickPose = false, foldedPose = true))
        assertFalse(controller.update(clickPose = true, handPresent = false))
        assertFalse(controller.update(clickPose = true))
        assertFalse(controller.update(clickPose = false, foldedPose = true))
        assertFalse(controller.update(clickPose = false, foldedPose = true))
        assertTrue(controller.update(clickPose = true))
    }

    @Test
    fun documentsOnlyActionsThatAreActuallyMapped() {
        assertTrue(HandGestureLogic.describeGesture("Pointing_Up").contains("курсор"))
        assertTrue(HandGestureLogic.describeGesture("Open_Palm").contains("без действия"))
        assertTrue(HandGestureLogic.describeGesture("Pointing_Click").contains("нажатия"))
        assertTrue(HandGestureLogic.describeGesture("Closed_Fist").contains("прокрутка"))
        assertTrue(HandGestureLogic.describeGesture("Thumb_Up").contains("центрировать"))
        assertTrue(HandGestureLogic.describeGesture("Victory").contains("выход"))
        assertTrue(HandGestureLogic.describeGesture("ILoveYou").contains("без действия"))
    }
}
