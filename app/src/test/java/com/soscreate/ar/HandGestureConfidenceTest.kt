package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Test

class HandGestureConfidenceTest {
    @Test
    fun stablePoseRequiresConsistentWeightedFrames() {
        val filter = HandGestureConfidence(capacity = 7, minSwitchWeight = 2f)
        assertEquals("", filter.update(GesturePrediction("Open_Palm", 0.70f)))
        assertEquals("", filter.update(GesturePrediction("Open_Palm", 0.70f)))
        assertEquals("Open_Palm", filter.update(GesturePrediction("Open_Palm", 0.70f)))
    }

    @Test
    fun oneWeakNoiseFrameDoesNotReplaceCurrentPose() {
        val filter = HandGestureConfidence()
        repeat(4) { filter.update(GesturePrediction("Open_Palm", 0.72f)) }
        assertEquals("Open_Palm", filter.update(GesturePrediction("Victory", 0.38f)))
    }

    @Test
    fun strongClearPoseCanSwitchImmediately() {
        val filter = HandGestureConfidence()
        repeat(4) { filter.update(GesturePrediction("Open_Palm", 0.72f)) }
        assertEquals("Victory", filter.update(GesturePrediction("Victory", 0.96f)))
    }

    @Test
    fun missingLandmarksReleaseAfterConfiguredEmptyFrames() {
        val filter = HandGestureConfidence(emptyFramesToRelease = 4)
        repeat(4) { filter.update(GesturePrediction("Closed_Fist", 0.8f)) }
        assertEquals("Closed_Fist", filter.current())
        repeat(3) { filter.update(null) }
        assertEquals("Closed_Fist", filter.current())
        assertEquals("", filter.update(null))
    }

    @Test
    fun expiredPoseVotesCannotResurrectAnOldGesture() {
        val filter = HandGestureConfidence(emptyFramesToRelease = 2)
        repeat(4) { filter.update(GesturePrediction("Closed_Fist", 0.72f)) }
        assertEquals("Closed_Fist", filter.current())

        filter.update(null)
        assertEquals("Closed_Fist", filter.update(null))
        assertEquals("", filter.current())

        assertEquals("", filter.update(GesturePrediction("Closed_Fist", 0.72f)))
        assertEquals("", filter.update(GesturePrediction("Closed_Fist", 0.72f)))
        assertEquals("Closed_Fist", filter.update(GesturePrediction("Closed_Fist", 0.72f)))
    }

    @Test
    fun nonFiniteConfidenceIsIgnoredInsteadOfPoisoningTheVoteWindow() {
        val filter = HandGestureConfidence()
        repeat(5) { filter.update(GesturePrediction("Open_Palm", Float.NaN)) }
        assertEquals("", filter.current())

        repeat(3) { filter.update(GesturePrediction("Open_Palm", 0.70f)) }
        assertEquals("Open_Palm", filter.current())
    }

    @Test
    fun equalEvidenceDoesNotSwitchAwayFromTheCurrentPose() {
        val filter = HandGestureConfidence(
            capacity = 5,
            minSwitchWeight = 0.5f,
            strongThreshold = 0.99f
        )
        assertEquals("Open_Palm", filter.update(GesturePrediction("Open_Palm", 0.70f)))
        assertEquals("Open_Palm", filter.update(GesturePrediction("Victory", 0.70f)))
    }
}
