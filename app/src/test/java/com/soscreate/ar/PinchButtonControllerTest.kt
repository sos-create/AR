package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchButtonControllerTest {

    @Test
    fun twoShortContactsEmitOneClick() {
        val c = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 180L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 300L))
        assertEquals(PinchButtonController.Signal.CLICK, c.update(false, true, 360L))
        assertFalse(c.isHeld)
    }

    @Test
    fun oneSustainedContactStartsDragAndReleaseEndsIt() {
        val c = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 400L))
        assertEquals(PinchButtonController.Signal.DOWN, c.update(true, true, 520L))
        assertTrue(c.isHeld)
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 600L))
        assertEquals(PinchButtonController.Signal.UP, c.update(false, true, 640L))
        assertFalse(c.isHeld)
    }

    @Test
    fun firstShortContactAloneDoesNotClick() {
        val c = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 180L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 300L))
    }

    @Test
    fun secondContactAfterWindowStartsANewFirstTap() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        c.update(false, true, 180L)
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 1_500L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 1_560L))
    }

    @Test
    fun losingHandDuringDragReleasesIt() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.DOWN, c.update(true, true, 520L))
        assertEquals(PinchButtonController.Signal.UP, c.update(false, false, 540L))
        assertFalse(c.isHeld)
    }

    @Test
    fun resetReleasesAnActiveDrag() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        c.update(true, true, 520L)
        assertEquals(PinchButtonController.Signal.UP, c.reset())
        assertEquals(PinchButtonController.Signal.NONE, c.reset())
    }
}
