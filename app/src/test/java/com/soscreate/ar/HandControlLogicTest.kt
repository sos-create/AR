package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandControlLogicTest {

    @Test
    fun twoQuickPinchesProduceExactlyOneClick() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 0L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 90L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 170L))
        assertEquals(PinchButtonController.Signal.CLICK, controller.update(false, true, 260L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun firstShortTapThenSecondHeldContactStartsAndEndsGrab() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 0L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 80L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 100L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 799L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 800L))
        assertTrue(controller.isHeld)
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 840L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun oneShortPinchByItselfDoesNotClick() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 0L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 90L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 700L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun secondShortPinchOutsideTheWindowStartsANewFirstTap() {
        val controller = PinchButtonController()
        controller.update(true, true, 0L)
        controller.update(false, true, 80L)
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 700L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 780L))
    }

    @Test
    fun aSingleLongContactStartsDragInsteadOfArmingClick() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 0L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 700L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 750L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun losingHandAutomaticallyReleasesHeldButton() {
        val controller = PinchButtonController()
        controller.update(true, true, 0L)
        controller.update(false, true, 70L)
        controller.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 800L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, false, 820L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun handFingerprintIsScaleAndTranslationInvariant() {
        val original = (0 until 21).map { index ->
            HandVectorPoint(index * 0.013f, (index % 4) * 0.017f, (index % 3) * 0.009f)
        }
        val scaled = original.map {
            HandVectorPoint(it.x * 2.4f + 0.7f, it.y * 2.4f - 0.3f, it.z * 2.4f + 1.1f)
        }
        val first = HandOwnerFingerprint.create(original)!!
        val second = HandOwnerFingerprint.create(scaled)!!
        assertEquals(0f, HandOwnerFingerprint.difference(first, second), 0.0001f)
        assertTrue(HandOwnerFingerprint.matches(first, second))
    }
}
