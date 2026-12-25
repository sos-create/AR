package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandOwnerFingerprintTest {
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
        assertTrue(HandOwnerFingerprint.difference(reference, candidate) > 0.28f)
        assertTrue(!HandOwnerFingerprint.matches(reference, candidate))
    }

    @Test
    fun ambiguousSameSideHandsUseBestShapeMatchInsteadOfDisablingInput() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val candidates = listOf(
            floatArrayOf(1f, 1f, 1f),
            floatArrayOf(1.01f, 1.01f, 1.01f)
        )

        val selected = OwnerHandSelection.matchingIndices(
            handednessLabels = listOf("Left", "Left"),
            candidateFingerprints = candidates,
            ownerProfiles = mapOf("Left" to reference)
        )

        assertEquals(listOf(0), selected)
    }

    @Test
    fun wristContinuityWinsWhenTwoSameSideCandidatesHaveSimilarScores() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val selected = OwnerHandSelection.matchingIndices(
            handednessLabels = listOf("Left", "Left"),
            candidateFingerprints = listOf(
                floatArrayOf(1.01f, 1.01f, 1.01f),
                floatArrayOf(1.02f, 1.02f, 1.02f)
            ),
            ownerProfiles = mapOf("Left" to reference),
            candidateWristPositions = listOf(0.15f to 0.50f, 0.78f to 0.50f),
            previousWristBySide = mapOf("Left" to (0.76f to 0.51f))
        )
        assertEquals(listOf(1), selected)
    }

    @Test
    fun clearlyBetterOwnerMatchWinsOverUnrelatedHand() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val candidates = listOf(
            floatArrayOf(1f, 1f, 1f),
            floatArrayOf(1.08f, 1.08f, 1.08f)
        )

        val selected = OwnerHandSelection.matchingIndices(
            handednessLabels = listOf("Left", "Left"),
            candidateFingerprints = candidates,
            ownerProfiles = mapOf("Left" to reference)
        )

        assertEquals(listOf(0), selected)
    }

    @Test
    fun handednessMustMatchTheSavedOwnerSide() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val selected = OwnerHandSelection.matchingIndices(
            handednessLabels = listOf("Right"),
            candidateFingerprints = listOf(reference.copyOf()),
            ownerProfiles = mapOf("Left" to reference)
        )
        assertTrue(selected.isEmpty())
    }

    @Test
    fun malformedCandidateFingerprintsNeverMatch() {
        val reference = floatArrayOf(1f, 1f, 1f)
        val invalid = floatArrayOf(Float.NaN, 1f, 1f)
        assertEquals(
            emptyList<Int>(),
            OwnerHandSelection.matchingIndices(
                handednessLabels = listOf("Left"),
                candidateFingerprints = listOf(invalid),
                ownerProfiles = mapOf("Left" to reference)
            )
        )
    }
}
