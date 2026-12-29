package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HandControlLogicTest {
    @Test fun oneIndexThumbContactCreatesOneClick() {
        val c = PinchButtonController()
        c.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.CLICK, c.update(true, true, 140L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 250L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(false, true, 260L))
    }
    @Test fun contactMustBeReleasedBeforeAnotherClick() {
        val c = PinchButtonController()
        c.update(true, true, 0L)
        assertEquals(PinchButtonController.Signal.CLICK, c.update(true, true, 40L))
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 400L))
        c.update(false, true, 420L)
        assertEquals(PinchButtonController.Signal.NONE, c.update(true, true, 500L))
        assertEquals(PinchButtonController.Signal.CLICK, c.update(true, true, 540L))
        assertFalse(c.isHeld)
    }
}
