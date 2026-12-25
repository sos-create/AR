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
    fun middleRingContactProducesOneClickAndNeedsSeparationToRearm() {
        val controller = ContactClickController(enterFramesRequired = 2, releaseFramesRequired = 3)
        repeat(3) { assertFalse(controller.update(contactPose = false)) }
        assertFalse(controller.update(contactPose = true))
        assertTrue(controller.update(contactPose = true))
        repeat(5) { assertFalse(controller.update(contactPose = true)) }

        // Two separated frames are not enough to arm another click.
        repeat(2) { assertFalse(controller.update(contactPose = false)) }
        assertFalse(controller.update(contactPose = true))
        // Three continuous released frames re-arm it.
        repeat(3) { assertFalse(controller.update(contactPose = false)) }
        assertFalse(controller.update(contactPose = true))
        assertTrue(controller.update(contactPose = true))
    }

    @Test
    fun losingHandDisarmsMiddleRingClickUntilContactIsReleasedAgain() {
        val controller = ContactClickController(enterFramesRequired = 1, releaseFramesRequired = 2)
        repeat(2) { assertFalse(controller.update(contactPose = false)) }
        assertTrue(controller.update(contactPose = true))
        assertFalse(controller.update(contactPose = true, handPresent = false))
        assertFalse(controller.update(contactPose = true))
        // After losing the hand, two full released frames are required to re-arm.
        repeat(2) { assertFalse(controller.update(contactPose = false)) }
        assertTrue(controller.update(contactPose = true))
    }

    @Test
    fun leftFistScrollStartsAtNeutralAndMovesPageDownWhenFistMovesDown() {
        val controller = LeftFistScrollController()
        assertEquals(0f, controller.update(fistClosed = true, palmY = 0.40f), 0.000001f)
        val scroll = controller.update(fistClosed = true, palmY = 0.65f)
        assertTrue("Downward fist movement should scroll the page down", scroll < 0f)
        assertTrue(kotlin.math.abs(scroll) <= 0.0028f)
    }

    @Test
    fun raisingLeftFistScrollsPageUp() {
        val controller = LeftFistScrollController()
        controller.update(fistClosed = true, palmY = 0.60f)
        val scroll = controller.update(fistClosed = true, palmY = 0.30f)
        assertTrue("Upward fist movement should scroll the page up", scroll > 0f)
    }

    @Test
    fun smallLeftFistMovementInsideDeadZoneDoesNotScroll() {
        val controller = LeftFistScrollController()
        controller.update(fistClosed = true, palmY = 0.50f)
        assertEquals(0f, controller.update(fistClosed = true, palmY = 0.53f), 0.000001f)
    }

    @Test
    fun openingPalmOrLosingLeftHandStopsAndResetsScrolling() {
        val controller = LeftFistScrollController()
        controller.update(fistClosed = true, palmY = 0.40f)
        assertTrue(controller.update(fistClosed = true, palmY = 0.70f) < 0f)

        assertEquals(0f, controller.update(fistClosed = false, palmY = 0.70f), 0.000001f)
        assertFalse(controller.isActive())
        assertEquals(0f, controller.update(fistClosed = false, palmY = 0.40f), 0.000001f)

        // If the left hand leaves the frame, the next clenched pose starts from a fresh neutral.
        assertEquals(0f, controller.update(fistClosed = false, palmY = Float.NaN), 0.000001f)
        assertEquals(0f, controller.update(fistClosed = true, palmY = 0.20f), 0.000001f)
    }

    @Test
    fun documentsOnlyActionsThatAreActuallyMapped() {
        assertTrue(HandGestureLogic.describeGesture("Pointing_Up").contains("курсор"))
        assertTrue(HandGestureLogic.describeGesture("Open_Palm").contains("без действия"))
        assertTrue(HandGestureLogic.describeGesture("Middle_Ring_Click").contains("нажатия"))
        assertTrue(HandGestureLogic.describeGesture("Closed_Fist").contains("прокрутка"))
        assertTrue(HandGestureLogic.describeGesture("Thumb_Up").contains("центрировать"))
        assertTrue(HandGestureLogic.describeGesture("Victory").contains("выход"))
        assertTrue(HandGestureLogic.describeGesture("ILoveYou").contains("без действия"))
    }
    @Test
    fun pinchNeedsTwoStrongFramesAndCanReleaseForTheNextTap() {
        val filter = PinchRatioFilter()

        // One isolated close frame is tracking noise, not a press.
        assertFalse(filter.update(0.10f))
        // Two consecutive close frames confirm the pinch.
        assertTrue(filter.update(0.10f))
        assertTrue(filter.update(0.18f))

        // Clear separation releases immediately.
        assertFalse(filter.update(0.56f))

        // The next contact is detected as a fresh gesture, not a continuation.
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
    }

    @Test
    fun pinchReleaseStopsOnTheFirstFrameTheFingersSeparate() {
        val filter = PinchRatioFilter()
        assertFalse(filter.update(0.10f))
        assertTrue(filter.update(0.10f))
        assertFalse(filter.update(0.32f))
        assertFalse(filter.isActive())
    }

    @Test
    fun imageCursorFilterTracksQuickMovementWithoutLongMovingAverageLag() {
        val filter = HandCursorFilter()
        assertEquals(0.2f, filter.update(0.2f, 0.2f, 0L).first, 0.0001f)
        val moved = filter.update(0.8f, 0.8f, 33L)
        assertTrue(moved.first > 0.2f)
        assertTrue(moved.second > 0.2f)
    }

    @Test
    fun middleAndRingFingerContactCanProduceAClickWithoutAPinch() {
        val controller = ContactClickController()
        assertFalse(controller.update(contactPose = true))
        assertTrue(controller.update(contactPose = true))
        repeat(5) { assertFalse(controller.update(contactPose = true)) }
    }

}
