package com.soscreate.ar

import org.junit.Assert.*
import org.junit.Test

class PinchButtonControllerTest {
    @Test fun oneShortTapClicksOnRelease() {
        val c = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.CLICK, c.update(false, true, 180L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 200L))
    }

    @Test fun shortTrackingNoiseCannotClick() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 110L))
    }

    @Test fun contactLongerThanTapWindowDoesNotClickOrDragBeforeHoldThreshold() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 430L))
    }

    @Test fun heldContactBecomesDrag() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.DOWN, c.update(true, true, 550L))
        assertTrue(c.isHeld)
        assertEquals(PinchButtonController.Signal.UP, c.update(false, true, 600L))
    }

    @Test fun palmGrabDoesNotCountAsClickTap() {
        val c = PinchButtonController()
        c.update(true, true, 100L, clickOnRelease = false)
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 220L, clickOnRelease = false))
    }

    @Test fun trackingLossReleasesHeldGrab() {
        val c = PinchButtonController()
        c.update(true, true, 0L)
        assertEquals(PinchButtonController.Signal.DOWN, c.update(true, true, 500L))
        assertEquals(PinchButtonController.Signal.UP, c.update(false, false, 510L))
    }

    @Test fun clickRequiresReleaseAndDoesNotRepeat() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 160L))
        assertEquals(PinchButtonController.Signal.CLICK, c.update(false, true, 180L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 220L))
    }
}
