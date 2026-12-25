package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandOwnerFingerprintTest {
    @Test
    fun noSavedProfileAcceptsEveryDetectedHand() {
        val selected = OwnerHandSelection.selectIndices(
            handednessLabels = listOf("Left", "Right"),
            candidateFingerprints = listOf(null, null),
            ownerProfiles = mapOf("Left" to null, "Right" to null)
        )
        assertEquals(listOf(0, 1), selected)
    }

    @Test
    fun staleOwnerProfileDoesNotDisableAllHandTracking() {
        val selected = OwnerHandSelection.selectIndices(
            handednessLabels = listOf("Left", "Right"),
            candidateFingerprints = listOf(
                floatArrayOf(2f, 2f, 2f),
                floatArrayOf(3f, 3f, 3f)
            ),
            ownerProfiles = mapOf("Left" to floatArrayOf(1f, 1f, 1f), "Right" to null),
            candidateWristPositions = listOf(0.2f to 0.5f, 0.8f to 0.5f)
        )
        assertEquals(listOf(0, 1), selected)
    }

    @Test
    fun unprofiledSecondHandRemainsAvailableForTwoHandGestures() {
        val selected = OwnerHandSelection.selectIndices(
            handednessLabels = listOf("Left", "Right"),
            candidateFingerprints = listOf(
                floatArrayOf(1.02f, 1.02f, 1.02f),
                floatArrayOf(4f, 4f, 4f)
            ),
            ownerProfiles = mapOf("Left" to floatArrayOf(1f, 1f, 1f), "Right" to null),
            candidateWristPositions = listOf(0.2f to 0.5f, 0.8f to 0.5f)
        )
        assertEquals(listOf(0, 1), selected)
    }

    @Test
    fun trimmedCalibrationMeanIgnoresSingleFrameTrackingOutliers() {
        val samples = mutableListOf<FloatArray>()
        repeat(10) { samples += FloatArray(3) { 0.12f } }
        samples += FloatArray(3) { 0.03f }
        samples += FloatArray(3) { 0.48f }

        val profile = HandOwnerFingerprint.average(samples)!!
        profile.forEach { assertEquals(0.12f, it, 0.0001f) }
    }

    @Test
    fun invalidCalibrationSamplesAreDiscarded() {
        val samples = listOf(
            floatArrayOf(0.2f, 0.3f),
            floatArrayOf(Float.NaN, 0.3f),
            floatArrayOf(0.2f, Float.POSITIVE_INFINITY),
            floatArrayOf(0.2f, 0.3f)
        )

        val profile = HandOwnerFingerprint.average(samples)!!
        assertEquals(0.2f, profile[0], 0.0001f)
        assertEquals(0.3f, profile[1], 0.0001f)
    }

    @Test
    fun coincidentLandmarksDoNotInvalidateAnOtherwiseUsableHand() {
        val points = MutableList(21) { HandVectorPoint(0.5f, 0.5f, 0f) }
        points[5] = HandVectorPoint(0.4f, 0.5f, 0f)
        points[17] = HandVectorPoint(0.6f, 0.5f, 0f)
        points[0] = HandVectorPoint(0.5f, 0.7f, 0f)
        val fingerprint = HandOwnerFingerprint.create(points)
        assertTrue(fingerprint != null)
        assertTrue(fingerprint!!.all { it.isFinite() && it > 0f })
    }

    @Test
    fun robustDifferenceIgnoresSeveralDistortedLandmarkDistances() {
        val reference = FloatArray(19) { 1f }
        val candidate = FloatArray(19) { 1f }
        for (i in 15 until 19) candidate[i] = 2f
        assertEquals(0f, HandOwnerFingerprint.difference(reference, candidate), 0.0001f)
    }

    @Test
    fun consistentShapeDifferenceIsNotHiddenByRobustFilter() {
        val reference = FloatArray(19) { 1f }
        val candidate = FloatArray(19) { 1.5f }
        assertTrue(HandOwnerFingerprint.difference(reference, candidate) > 0.45f)
        assertTrue(!HandOwnerFingerprint.matches(reference, candidate))
    }

    @Test
    fun wristContinuityKeepsTheSamePhysicalHandEvenWhenPoseChanges() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val selected = OwnerHandSelection.matchingIndices(
            handednessLabels = listOf("Left", "Left"),
            candidateFingerprints = listOf(
                floatArrayOf(2f, 2f, 2f),
                floatArrayOf(1f, 1f, 1f)
            ),
            ownerProfiles = mapOf("Left" to reference),
            candidateWristPositions = listOf(0.24f to 0.42f, 0.82f to 0.50f),
            previousWristBySide = mapOf("Left" to (0.25f to 0.43f))
        )
        assertEquals(listOf(0), selected)
    }

    @Test
    fun wristContinuityCanFollowHandWhenFingerprintTemporarilyFails() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val selected = OwnerHandSelection.matchingIndices(
            handednessLabels = listOf("Right"),
            candidateFingerprints = listOf(null),
            ownerProfiles = mapOf("Right" to reference),
            candidateWristPositions = listOf(0.31f to 0.46f),
            previousWristBySide = mapOf("Right" to (0.30f to 0.45f))
        )
        assertEquals(listOf(0), selected)
    }

    @Test
    fun firstAcquisitionUsesTheSavedProfileAndDoesNotAcceptAnUnmatchedHand() {
        val reference = floatArrayOf(1f, 1f, 1f)
        assertEquals(
            emptyList<Int>(),
            OwnerHandSelection.matchingIndices(
                handednessLabels = listOf("Left"),
                candidateFingerprints = listOf(floatArrayOf(2f, 2f, 2f)),
                ownerProfiles = mapOf("Left" to reference),
                candidateWristPositions = listOf(0.5f to 0.5f)
            )
        )
    }

    @Test
    fun clearlyBetterOwnerMatchWinsAtFirstAcquisition() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val selected = OwnerHandSelection.matchingIndices(
            handednessLabels = listOf("Left", "Left"),
            candidateFingerprints = listOf(
                floatArrayOf(1.05f, 1.05f, 1.05f),
                floatArrayOf(1.50f, 1.50f, 1.50f)
            ),
            ownerProfiles = mapOf("Left" to reference),
            candidateWristPositions = listOf(0.15f to 0.50f, 0.78f to 0.50f)
        )
        assertEquals(listOf(0), selected)
    }

    @Test
    fun handednessMustMatchTheSavedOwnerSide() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val selected = OwnerHandSelection.matchingIndices(
            handednessLabels = listOf("Right"),
            candidateFingerprints = listOf(reference.copyOf()),
            ownerProfiles = mapOf("Left" to reference),
            candidateWristPositions = listOf(0.4f to 0.5f)
        )
        assertTrue(selected.isEmpty())
    }

    @Test
    fun malformedCandidateFingerprintsNeverMatchInitialAcquisition() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val invalid = floatArrayOf(Float.NaN, 1f, 1f)
        assertEquals(
            emptyList<Int>(),
            OwnerHandSelection.matchingIndices(
                handednessLabels = listOf("Left"),
                candidateFingerprints = listOf(invalid),
                ownerProfiles = mapOf("Left" to reference),
                candidateWristPositions = listOf(0.5f to 0.5f)
            )
        )
    }
}
