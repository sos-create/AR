package com.soscreate.ar

import org.junit.Assert.*
import org.junit.Test

class PinchButtonControllerTest {
    @Test fun oneShortPinchClicks() {
        val c=PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE,c.update(true,true,100L))
        assertEquals(PinchButtonController.Signal.CLICK,c.update(false,true,190L))
        assertFalse(c.isHeld)
    }
    @Test fun heldPinchBecomesDrag() {
        val c=PinchButtonController()
        c.update(true,true,100L)
        assertEquals(PinchButtonController.Signal.NONE,c.update(true,true,500L))
        assertEquals(PinchButtonController.Signal.DOWN,c.update(true,true,550L))
        assertTrue(c.isHeld)
        assertEquals(PinchButtonController.Signal.UP,c.update(false,true,600L))
    }
    @Test fun palmGrabDoesNotClickOnShortRelease() {
        val c=PinchButtonController()
        c.update(true,true,100L,clickOnRelease=false)
        assertEquals(PinchButtonController.Signal.NONE,c.update(false,true,220L,clickOnRelease=false))
    }
    @Test fun pinchCanTransitionToPalmGrabWithoutDroppingContact() {
        val c=PinchButtonController()
        c.update(true,true,0L,clickOnRelease=true)
        c.update(true,true,200L,clickOnRelease=false)
        assertEquals(PinchButtonController.Signal.DOWN,c.update(true,true,450L,clickOnRelease=false))
        assertEquals(PinchButtonController.Signal.UP,c.update(false,true,500L))
    }
    @Test fun trackingLossReleasesHeldGrab() {
        val c=PinchButtonController()
        c.update(true,true,0L)
        c.update(true,true,500L)
        assertEquals(PinchButtonController.Signal.UP,c.update(false,false,510L))
    }
    @Test fun tinyTrackingNoiseDoesNotClick() {
        val c=PinchButtonController()
        c.update(true,true,100L)
        assertEquals(PinchButtonController.Signal.NONE,c.update(false,true,110L))
    }
}
