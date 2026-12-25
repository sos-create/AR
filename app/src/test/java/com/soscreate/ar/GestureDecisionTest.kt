package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureDecisionTest {

    @Test
    fun confidentMediaPipeThumbDownOverridesUndirectedGeometricThumbExtension() {
        val result = GesturePredictionResolver.choose(
            landmarkPrediction = GesturePrediction("Thumb_Up", 0.91f),
            mediaPipePrediction = GesturePrediction("Thumb_Down", 0.84f)
        )
        assertEquals("Thumb_Down", result?.name)
    }

    @Test
    fun geometricPoseStillWinsWhenThereIsNoThumbDirectionConflict() {
        val result = GesturePredictionResolver.choose(
            landmarkPrediction = GesturePrediction("Victory", 0.82f),
            mediaPipePrediction = GesturePrediction("Open_Palm", 0.68f)
        )
        assertEquals("Victory", result?.name)
    }

    @Test
    fun mediaPipeResultIsUsedWhenGeometricPoseIsUnavailable() {
        val result = GesturePredictionResolver.choose(
            landmarkPrediction = null,
            mediaPipePrediction = GesturePrediction("ILoveYou", 0.88f)
        )
        assertEquals("ILoveYou", result?.name)
    }

    @Test
    fun fistGateRequiresTwoConsecutiveFramesAndIgnoresOneBadFrame() {
        val gate = PoseActivationGate(
            targetGesture = "Closed_Fist",
            enterFramesRequired = 2,
            releaseFramesRequired = 2,
            immediateReleaseGestures = setOf("Open_Palm"),
            minConfidence = 0.68f
        )

        assertFalse(gate.update(GesturePrediction("Closed_Fist", 0.90f)))
        assertFalse(gate.update(GesturePrediction("Victory", 0.80f)))
        assertFalse(gate.isActive())
        assertFalse(gate.update(GesturePrediction("Closed_Fist", 0.90f)))
        assertTrue(gate.update(GesturePrediction("Closed_Fist", 0.90f)))
        assertTrue(gate.isActive())
    }

    @Test
    fun clearOpenPalmReleasesFistGateImmediately() {
        val gate = PoseActivationGate(
            targetGesture = "Closed_Fist",
            enterFramesRequired = 2,
            releaseFramesRequired = 2,
            immediateReleaseGestures = setOf("Open_Palm"),
            minConfidence = 0.68f
        )
        gate.update(GesturePrediction("Closed_Fist", 0.90f))
        gate.update(GesturePrediction("Closed_Fist", 0.90f))
        assertTrue(gate.isActive())

        assertFalse(gate.update(GesturePrediction("Open_Palm", 0.92f)))
        assertFalse(gate.isActive())
    }

    @Test
    fun oneUncertainFrameDoesNotDropActiveFistButTwoDo() {
        val gate = PoseActivationGate(
            targetGesture = "Closed_Fist",
            enterFramesRequired = 2,
            releaseFramesRequired = 2,
            minConfidence = 0.68f
        )
        gate.update(GesturePrediction("Closed_Fist", 0.90f))
        gate.update(GesturePrediction("Closed_Fist", 0.90f))

        assertTrue(gate.update(null))
        assertTrue(gate.isActive())
        assertFalse(gate.update(null))
        assertFalse(gate.isActive())
    }

    @Test
    fun losingHandAlwaysResetsPoseGate() {
        val gate = PoseActivationGate("Closed_Fist")
        gate.update(GesturePrediction("Closed_Fist", 0.90f))
        gate.update(GesturePrediction("Closed_Fist", 0.90f))
        assertTrue(gate.isActive())

        assertFalse(gate.update(null, handPresent = false))
        assertFalse(gate.isActive())
    }
}
