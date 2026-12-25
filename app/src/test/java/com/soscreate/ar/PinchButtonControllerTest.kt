package com.soscreate.ar

import org.junit.Assert.*
import org.junit.Test

class PinchButtonControllerTest {
    @Test fun oneShortTapDoesNotClick(){ val c=PinchButtonController(); c.update(true,true,100L); assertEquals(PinchButtonController.Signal.NONE,c.update(false,true,180L)) }
    @Test fun twoShortTapsProduceExactlyOneClick(){ val c=PinchButtonController(); c.update(true,true,100L); c.update(false,true,180L); c.update(true,true,260L); assertEquals(PinchButtonController.Signal.CLICK,c.update(false,true,340L)); assertEquals(PinchButtonController.Signal.NONE,c.update(false,true,360L)) }
    @Test fun secondTapMustStartInsideWindow(){ val c=PinchButtonController(); c.update(true,true,100L); c.update(false,true,180L); c.update(true,true,650L); assertEquals(PinchButtonController.Signal.NONE,c.update(false,true,730L)) }
    @Test fun briefTrackingGapBetweenTapsDoesNotDiscardFirstTap(){ val c=PinchButtonController(); c.update(true,true,100L); c.update(false,true,180L); c.update(false,false,220L); c.update(true,true,250L); assertEquals(PinchButtonController.Signal.CLICK,c.update(false,true,330L)) }
    @Test fun heldContactBecomesDrag(){ val c=PinchButtonController(); c.update(true,true,100L); c.update(true,true,500L); assertEquals(PinchButtonController.Signal.DOWN,c.update(true,true,550L)); assertTrue(c.isHeld); assertEquals(PinchButtonController.Signal.UP,c.update(false,true,600L)) }
    @Test fun palmGrabDoesNotCountAsClickTap(){ val c=PinchButtonController(); c.update(true,true,100L,clickOnRelease=false); c.update(false,true,220L,clickOnRelease=false); c.update(true,true,260L); assertEquals(PinchButtonController.Signal.NONE,c.update(false,true,340L)) }
    @Test fun trackingLossReleasesHeldGrab(){ val c=PinchButtonController(); c.update(true,true,0L); assertEquals(PinchButtonController.Signal.DOWN,c.update(true,true,500L)); assertEquals(PinchButtonController.Signal.UP,c.update(false,false,510L)) }
    @Test fun shortTrackingNoiseCannotClick(){ val c=PinchButtonController(); c.update(true,true,100L); c.update(false,true,110L); c.update(true,true,140L); assertEquals(PinchButtonController.Signal.NONE,c.update(false,true,150L)) }
}
