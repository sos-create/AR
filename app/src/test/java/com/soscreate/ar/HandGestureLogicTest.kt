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
    fun pinchUsesSeparateEnterAndExitThresholds() {
        assertFalse(HandGestureLogic.isPinching(0.07f, false))
        assertTrue(HandGestureLogic.isPinching(0.055f, false))
        assertTrue(HandGestureLogic.isPinching(0.08f, true))
        assertFalse(HandGestureLogic.isPinching(0.09f, true))
    }

    @Test
    fun stabilizerRequiresTwoMatchingFramesAndClearsAfterTwoEmptyFrames() {
        val stabilizer = GestureStabilizer(framesRequired = 2)

        assertEquals("", stabilizer.update("Open_Palm"))
        assertEquals("Open_Palm", stabilizer.update("Open_Palm"))
        assertEquals("Open_Palm", stabilizer.update(""))
        assertEquals("", stabilizer.update(""))
    }

    @Test
    fun documentsOnlyActionsThatAreActuallyMapped() {
        assertTrue(HandGestureLogic.describeGesture("Pointing_Up").contains("распознана"))
        assertTrue(HandGestureLogic.describeGesture("Open_Palm").contains("нажать"))
        assertTrue(HandGestureLogic.describeGesture("Closed_Fist").contains("прокрутка"))
        assertTrue(HandGestureLogic.describeGesture("Thumb_Up").contains("центрировать"))
        assertTrue(HandGestureLogic.describeGesture("Victory").contains("выход"))
        assertTrue(HandGestureLogic.describeGesture("ILoveYou").contains("без действия"))
    }
}
