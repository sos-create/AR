package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandControlLogicTest {

    @Test
    fun twoQuickTapsProduceOneClick() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 0L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 90L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 170L))
        assertEquals(PinchButtonController.Signal.CLICK, controller.update(false, true, 260L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun secondContactHeldForTwoSecondsStartsGrabAndReleaseEndsIt() {
        val controller = PinchButtonController()
        controller.update(true, true, 0L)
        controller.update(false, true, 90L)
        controller.update(true, true, 160L)
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 2_159L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 2_160L))
        assertTrue(controller.isHeld)
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 2_200L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun firstTapExpiresAfterThreeSecondsAndNextTapStartsANewSequence() {
        val controller = PinchButtonController()
        controller.update(true, true, 0L)
        controller.update(false, true, 80L)
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 3_080L))
        controller.update(true, true, 3_100L)
        controller.update(false, true, 3_180L)
        controller.update(true, true, 3_250L)
        assertEquals(PinchButtonController.Signal.CLICK, controller.update(false, true, 3_340L))
    }

    @Test
    fun secondTapMustBeReleasedBeforeTwoSecondsToClick() {
        val controller = PinchButtonController()
        controller.update(true, true, 0L)
        controller.update(false, true, 70L)
        controller.update(true, true, 120L)
        assertEquals(PinchButtonController.Signal.CLICK, controller.update(false, true, 500L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun losingHandAutomaticallyReleasesHeldButton() {
        val controller = PinchButtonController()
        controller.update(true, true, 0L)
        controller.update(false, true, 70L)
        controller.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 2_100L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, false, 2_150L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun aSlowFirstContactDoesNotArmAButton() {
        val controller = PinchButtonController()
        controller.update(true, true, 0L)
        assertEquals(PinchButtonController.Signal.NONE, controller.update(false, true, 500L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 600L))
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
