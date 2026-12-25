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
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 949L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 950L))
        assertTrue(controller.isHeld)
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 960L))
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
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 849L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 850L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 900L))
        assertFalse(controller.isHeld)
    }

    @Test
    fun losingHandAutomaticallyReleasesHeldButton() {
        val controller = PinchButtonController()
        controller.update(true, true, 0L)
        controller.update(false, true, 70L)
        controller.update(true, true, 100L)
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 950L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, false, 970L))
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
    @Test
    fun repeatedDoubleTapSequencesRemainArmedAfterEachClick() {
        val controller = PinchButtonController()

        // First pair.
        controller.update(true, true, 0L)
        controller.update(false, true, 80L)
        controller.update(true, true, 150L)
        assertEquals(PinchButtonController.Signal.CLICK, controller.update(false, true, 230L))

        // A new pair shortly after the first click must not be swallowed by a release guard.
        controller.update(true, true, 300L)
        controller.update(false, true, 380L)
        controller.update(true, true, 450L)
        assertEquals(PinchButtonController.Signal.CLICK, controller.update(false, true, 530L))
    }

    @Test
    fun shortTapDoesNotStartHoldAndAContactMustStayContinuousForTheFullThreshold() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 0L))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 849L))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 850L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 900L))
    }

    @Test
    fun midpointAnchorUsesBothFingertipsAndFreezesClickLocation() {
        val anchor = PinchCursorAnchor()
        val index = 0.40f to 0.60f
        val thumb = 0.60f to 0.40f
        assertEquals(
            0.50f to 0.50f,
            anchor.resolve(index, thumb, pinchActive = true, signal = PinchButtonController.Signal.NONE)
        )
        assertEquals(
            0.50f to 0.50f,
            anchor.resolve(index, null, pinchActive = false, signal = PinchButtonController.Signal.CLICK)
        )
    }

    @Test
    fun marginalContactCannotAccumulateTimeTowardFalseHold() {
        val controller = PinchButtonController()
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 0L, allowHold = false))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 900L, allowHold = false))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 910L, allowHold = true))
        assertEquals(PinchButtonController.Signal.NONE, controller.update(true, true, 1_759L, allowHold = true))
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 1_760L, allowHold = true))
    }

    @Test
    fun holdIsReleasedOnTheFirstFrameWithoutContact() {
        val controller = PinchButtonController()
        controller.update(true, true, 0L)
        assertEquals(PinchButtonController.Signal.DOWN, controller.update(true, true, 850L))
        assertEquals(PinchButtonController.Signal.UP, controller.update(false, true, 851L))
        assertFalse(controller.isHeld)
    }

}
