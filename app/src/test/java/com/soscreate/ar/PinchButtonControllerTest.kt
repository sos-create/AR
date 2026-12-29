package com.soscreate.ar

import org.junit.Assert.*
import org.junit.Test

class PinchButtonControllerTest {
    @Test fun stableContactClicksOnceWhilePressed() {
        val c = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.CLICK, c.update(true, true, 140L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 260L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 280L))
    }
    @Test fun shortTrackingNoiseCannotClick() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 115L))
    }
    @Test fun longContactDoesNotRepeatOrBecomeDrag() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.CLICK, c.update(true, true, 140L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 700L))
        assertFalse(c.isHeld)
    }
    @Test fun nonClickContactDoesNotTrigger() {
        val c = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 100L, clickOnRelease = false))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 160L, clickOnRelease = false))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 180L))
    }
    @Test fun releaseRearmsNextClick() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.CLICK, c.update(true, true, 140L))
        c.update(false, true, 150L)
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 200L))
        assertEquals(PinchButtonController.Signal.CLICK, c.update(true, true, 240L))
    }
    @Test fun trackingLossResetsContactWithoutLeavingButtonHeld() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.CLICK, c.update(true, true, 140L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, false, 150L))
        assertFalse(c.isHeld)
    }
}
