package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchButtonControllerTest {
    @Test
    fun shortPinchDoesNotProduceClick() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 180L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 250L))
    }

    @Test
    fun sustainedPinchStartsOneGrabAndReleaseEndsIt() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 300L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 550L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 620L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 700L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 720L))
    }

    @Test
    fun repeatedShortPinchesStillDoNotClick() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 150L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 300L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 350L))
    }

    @Test
    fun oneSustainedContactStartsGrabWithoutDoublePinch() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 550L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 620L))
    }

    @Test
    fun lostHandReleasesActiveDrag() {
        val controller = PinchButtonController()
        controller.update(true, true, 100L)
        controller.update(true, true, 600L)
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, false, 650L))
    }

    @Test
    fun extendedThumbEmitsOneClickAfterTwoStableFramesAndRequiresFoldingBeforeNext() {
        val controller = ThumbExtensionClickController(enterFramesRequired = 2, releaseFramesRequired = 3)
        assertFalse(controller.update(clickPose = true))
        assertTrue(controller.update(clickPose = true))
        assertFalse(controller.update(clickPose = true))
        assertFalse(controller.update(clickPose = true))

        // One or two noisy folded frames do not re-arm the click controller.
        assertFalse(controller.update(clickPose = false))
        assertFalse(controller.update(clickPose = true))
        assertFalse(controller.update(clickPose = false))
        assertFalse(controller.update(clickPose = true))

        // Three consecutive folded-thumb frames arm exactly one new click.
        assertFalse(controller.update(clickPose = false))
        assertFalse(controller.update(clickPose = false))
        assertFalse(controller.update(clickPose = false))
        assertFalse(controller.update(clickPose = true))
        assertTrue(controller.update(clickPose = true))
        assertFalse(controller.update(clickPose = true))
    }

    @Test
    fun losingHandResetsThumbClickController() {
        val controller = ThumbExtensionClickController()
        assertFalse(controller.update(clickPose = true))
        assertTrue(controller.update(clickPose = true))
        assertFalse(controller.update(clickPose = true, handPresent = false))
        assertFalse(controller.update(clickPose = true))
        assertTrue(controller.update(clickPose = true))
    }
}
