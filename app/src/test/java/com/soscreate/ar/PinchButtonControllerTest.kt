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
    fun repeatedDoubleTapsCanClickMoreThanOnce() {
        val c = PinchButtonController()
        var now = 0L
        repeat(5) {
            assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, now))
            now += 80L
            assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, now))
            now += 100L
            assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, now))
            now += 80L
            assertEquals(PinchButtonController.Signal.CLICK, c.update(false, true, now))
            now += 120L
            assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, now))
            now += 10L
        }
    }

    @Test
    fun touchingDoesNotImmediatelyStartAHold() {
        val c = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 350L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 700L))
        assertFalse(c.isHeld)
    }

    @Test
    fun oneUninterruptedLongContactStartsDragOnlyAfter850Ms() {
        val c = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 949L))
        assertEquals(PinchButtonController.Signal.DOWN, c.update(true, true, 950L))
        assertTrue(c.isHeld)
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 900L))
        assertEquals(PinchButtonController.Signal.UP, c.update(false, true, 920L))
        assertFalse(c.isHeld)
    }

    @Test
    fun aSingleShortContactNeverClicksOrStartsDrag() {
        val c = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 170L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 800L))
        assertFalse(c.isHeld)
    }

    @Test
    fun quickSecondContactAfterWindowStartsANewFirstTap() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        c.update(false, true, 180L)
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 800L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 900L))
    }

    @Test
    fun contactFlickerAfterClickCannotStartAnAccidentalHold() {
        val c = PinchButtonController()
        c.update(true, true, 0L)
        c.update(false, true, 80L)
        c.update(true, true, 160L)
        assertEquals(PinchButtonController.Signal.CLICK, c.update(false, true, 240L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 260L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 300L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 370L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 400L))
    }

    @Test
    fun losingHandDuringDragReleasesIt() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.DOWN, c.update(true, true, 950L))
        assertEquals(PinchButtonController.Signal.UP, c.update(false, false, 970L))
        assertFalse(c.isHeld)
    }

    @Test
    fun resetReleasesAnActiveDrag() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        c.update(true, true, 950L)
        assertEquals(PinchButtonController.Signal.UP, c.reset())
        assertEquals(PinchButtonController.Signal.NONE, c.reset())
    }
}
