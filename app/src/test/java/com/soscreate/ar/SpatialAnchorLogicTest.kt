package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialAnchorLogicTest {
    @Test
    fun aWorldLockedPanelMovesOppositeToHeadYaw() {
        val projection = SpatialAnchorLogic.project(
            anchorYaw = 0f, headYaw = 20f,
            anchorPitch = 0f, headPitch = 0f,
            width = 1000f, height = 1000f
        )
        assertTrue(projection.x < 500f)
        assertTrue(projection.visible)
    }

    @Test
    fun lookingUpMovesTheWorldLockedPanelDownInTheView() {
        val projection = SpatialAnchorLogic.project(
            anchorYaw = 0f, headYaw = 0f,
            anchorPitch = 0f, headPitch = 20f,
            width = 1000f, height = 1000f
        )
        assertTrue(projection.y > 500f)
    }

    @Test
    fun verticalAnchorPitchIsClampedToComfortableUpperAndLowerLimits() {
        assertEquals(
            SpatialAnchorLogic.MAX_ANCHOR_PITCH_DEGREES,
            SpatialAnchorLogic.clampAnchorPitch(90f),
            0.001f
        )
        assertEquals(
            -SpatialAnchorLogic.MAX_ANCHOR_PITCH_DEGREES,
            SpatialAnchorLogic.clampAnchorPitch(-90f),
            0.001f
        )
        assertEquals(12f, SpatialAnchorLogic.clampAnchorPitch(12f), 0.001f)
    }

    @Test
    fun nonFiniteAnchorPitchResetsToNeutral() {
        assertEquals(0f, SpatialAnchorLogic.clampAnchorPitch(Float.NaN), 0.001f)
    }

    @Test
    fun yawWrapAroundUsesTheShortestRotation() {
        assertEquals(2f, SpatialAnchorLogic.shortestAngle(-179f, 179f), 0.001f)
        val projection = SpatialAnchorLogic.project(
            anchorYaw = -179f, headYaw = 179f,
            anchorPitch = 0f, headPitch = 0f,
            width = 1000f, height = 1000f
        )
        assertTrue(projection.x > 500f)
        assertTrue(projection.visible)
    }

    @Test
    fun anAnchorBehindTheHeadIsMarkedOutsideTheView() {
        val projection = SpatialAnchorLogic.project(
            anchorYaw = 0f, headYaw = 120f,
            anchorPitch = 0f, headPitch = 0f,
            width = 1000f, height = 1000f
        )
        assertFalse(projection.visible)
    }
}