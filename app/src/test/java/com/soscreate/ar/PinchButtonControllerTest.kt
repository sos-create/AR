package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchButtonControllerTest {

    @Test
    fun firstShortPinchOnlyArmsTheNextHeldPinch() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 180L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun firstLongPinchNeverStartsDragging() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 550L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 600L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun secondPinchMustBeHeldBeforeDragStartsAndReleaseEndsIt() {
        val controller = PinchButtonController()

        // First tap: short contact and release. It only arms the next contact.
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 180L))

        // Second contact: no drag until the 420 ms hold threshold is reached.
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 300L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 650L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 720L))
        assertTrue(controller.isHeld)
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 780L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 820L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun secondQuickTapDoesNotClickOrDrag() {
        val controller = PinchButtonController()
        controller.update(true, true, 100L)
        controller.update(false, true, 180L)
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 300L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 360L))
        assertFalse(controller.isHeld)
        // The rejected second tap does not leave a drag armed.
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 500L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 560L))
    }

    @Test
    fun secondTapMustArriveBeforeTheArmingWindowExpires() {
        val controller = PinchButtonController()
        controller.update(true, true, 100L)
        controller.update(false, true, 180L)
        // This contact is now treated as a new first tap, not as the drag hold.
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 1_500L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 1_900L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun losingHandDuringDragReleasesIt() {
        val controller = PinchButtonController()
        controller.update(true, true, 100L)
        controller.update(false, true, 180L)
        controller.update(true, true, 300L)
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 720L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, false, 740L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun resetReleasesAnActiveDrag() {
        val controller = PinchButtonController()
        controller.update(true, true, 100L)
        controller.update(false, true, 180L)
        controller.update(true, true, 300L)
        controller.update(true, true, 720L)
        assertEquals(PinchButtonController.Signal.UP, controller.reset())
        assertEquals(PinchButtonController.Signal.NONE, controller.reset())
    }
}
