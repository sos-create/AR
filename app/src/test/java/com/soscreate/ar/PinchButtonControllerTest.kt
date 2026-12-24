package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Test

class PinchButtonControllerTest {
    @Test
    fun twoShortContactsProduceExactlyOneClickOnSecondRelease() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 180L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 300L))
        assertEquals(PinchButtonController.Signal.CLICK, controller.update(false, true, 390L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 420L))
    }

    @Test
    fun singleContactNeverClicks() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 200L))
    }

    @Test
    fun longerFirstTapIsStillAcceptedWithinTolerance() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 700L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 850L))
        assertEquals(PinchButtonController.Signal.CLICK, controller.update(false, true, 1_000L))
    }

    @Test
    fun longSecondContactBecomesDragAndReleases() {
        val controller = PinchButtonController()
        controller.update(true, true, 100L)
        controller.update(false, true, 180L)
        controller.update(true, true, 300L)
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 2_300L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 2_400L))
    }

    @Test
    fun oneSustainedPinchStartsWindowGrabQuickly() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 550L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 620L))
    }

    @Test
    fun lostHandReleasesActiveDrag() {
        val controller = PinchButtonController()
        controller.update(true, true, 100L)
        controller.update(false, true, 180L)
        controller.update(true, true, 300L)
        controller.update(true, true, 2_300L)
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, false, 2_350L))
    }
}
