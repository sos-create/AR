package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandControlLogicTest {
    @Test fun oneTapDoesNotClickButTwoTapsDo() {
        val c=PinchButtonController()
        c.update(true,true,100L)
        assertEquals(PinchButtonController.Signal.NONE,c.update(false,true,180L))
        c.update(true,true,260L)
        assertEquals(PinchButtonController.Signal.CLICK,c.update(false,true,340L))
    }
    @Test fun continuousPinchCreatesDragNotRepeatedClicks() {
        val c=PinchButtonController()
        c.update(true,true,0L)
        assertEquals(PinchButtonController.Signal.NONE,c.update(true,true,400L))
        assertEquals(PinchButtonController.Signal.DOWN,c.update(true,true,450L))
        assertEquals(PinchButtonController.Signal.UP,c.update(false,true,480L))
    }
    @Test fun shortPalmGrabDoesNotEmitClick() {
        val c=PinchButtonController()
        c.update(true,true,0L,clickOnRelease=false)
        assertEquals(PinchButtonController.Signal.NONE,c.update(false,true,90L,clickOnRelease=false))
    }
    @Test fun fingerContactAnchorUsesMidpointAndFreezesClickLocation() {
        val anchor=PinchCursorAnchor()
        val index=0.4f to 0.6f
        val thumb=0.6f to 0.4f
        assertEquals(0.5f to 0.5f,anchor.resolve(index,thumb,true,PinchButtonController.Signal.NONE))
        assertEquals(0.5f to 0.5f,anchor.resolve(index,null,false,PinchButtonController.Signal.CLICK))
    }
    @Test fun losingHandReleasesHeldButton() {
        val c=PinchButtonController()
        c.update(true,true,0L);c.update(true,true,450L)
        assertTrue(c.isHeld)
        assertEquals(PinchButtonController.Signal.UP,c.update(false,false,470L))
        assertFalse(c.isHeld)
    }
}
