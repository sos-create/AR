package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialWindowGeometryTest {
    @Test
    fun worldLockedWindowMovesOppositeToHeadRotation() {
        val centered = SpatialWindowGeometry.project(
            0f, 0f, 500f, 500f, 0f, 0f, 0f, 0f, 2.35f, 1f, false, true
        )
        val afterHeadTurnsRight = SpatialWindowGeometry.project(
            0f, 0f, 500f, 500f, 20f, 0f, 0f, 0f, 2.35f, 1f, false, true
        )
        assertTrue(centered.centerX > afterHeadTurnsRight.centerX)
    }

    @Test
    fun headLockedWindowRemainsInFrontOfTheEyes() {
        val projection = SpatialWindowGeometry.project(
            50f, 20f, 500f, 500f, 110f, -35f, 0f, 0f, 2.35f, 1f, true, true
        )
        assertEquals(292f, projection.centerX, 0.01f)
        assertEquals(270f, projection.centerY, 0.01f)
    }

    @Test
    fun nearerWindowIsLargerAndHasGreaterStereoDisparity() {
        val nearLeft = SpatialWindowGeometry.project(
            0f, 0f, 500f, 500f, 0f, 0f, 0f, 0f, 1.2f, 1f, false, true
        )
        val nearRight = SpatialWindowGeometry.project(
            0f, 0f, 500f, 500f, 0f, 0f, 0f, 0f, 1.2f, 1f, false, false
        )
        val farLeft = SpatialWindowGeometry.project(
            0f, 0f, 500f, 500f, 0f, 0f, 0f, 0f, 4f, 1f, false, true
        )
        val farRight = SpatialWindowGeometry.project(
            0f, 0f, 500f, 500f, 0f, 0f, 0f, 0f, 4f, 1f, false, false
        )
        assertTrue(nearLeft.width > farLeft.width)
        val nearDisparity = nearRight.centerX - nearLeft.centerX
        val farDisparity = farRight.centerX - farLeft.centerX
        assertTrue(nearDisparity > farDisparity)
    }

    @Test
    fun enlargedLowerKeyboardStaysFullyVisibleInsideTheLens() {
        val keyboard = SpatialWindowGeometry.project(
            eyeLeft = 0f,
            eyeTop = 0f,
            eyeWidth = 500f,
            eyeHeight = 500f,
            headYaw = 0f,
            headPitch = 0f,
            anchorYaw = 0f,
            anchorPitch = -12f,
            distance = 2.35f,
            scale = 1.18f,
            headLocked = false,
            leftEye = true
        )
        assertTrue(keyboard.width > 350f)
        assertTrue(keyboard.top > 0f)
        assertTrue(keyboard.bottom < 500f)
        assertTrue(keyboard.centerY > 250f)
    }

    @Test
    fun slightDownwardHeadTiltBringsKeyboardToCenterAndLeavesBrowserAbove() {
        val browser = SpatialWindowGeometry.project(
            eyeLeft = 0f, eyeTop = 0f, eyeWidth = 500f, eyeHeight = 500f,
            headYaw = 0f, headPitch = -12f,
            anchorYaw = 0f, anchorPitch = 0f,
            distance = 2.35f, scale = 0.68f,
            headLocked = false, leftEye = true
        )
        val keyboard = SpatialWindowGeometry.project(
            eyeLeft = 0f, eyeTop = 0f, eyeWidth = 500f, eyeHeight = 500f,
            headYaw = 0f, headPitch = -12f,
            anchorYaw = 0f, anchorPitch = -12f,
            distance = 2.35f, scale = 1.18f,
            headLocked = false, leftEye = true
        )
        assertEquals(250f, keyboard.centerY, 0.01f)
        assertTrue(browser.centerY < keyboard.centerY)
    }

    @Test
    fun curvedMeshKeepsVerticesOrderedAndBowsEdgesSlightly() {
        val rect = SpatialWindowRect(100f, 50f, 500f, 275f)
        val mesh = SpatialWindowGeometry.curvedMesh(rect, 0.34f, 20)
        assertEquals(84, mesh.size)
        assertTrue(mesh[0] < mesh[20])
        assertTrue(mesh[20] < mesh[40])
        assertTrue(mesh[21] < mesh[1])
    }

    @Test
    fun headLockedWindowKeepsGestureOffsetWhenHeadMoves() {
        val before = SpatialWindowGeometry.project(
            0f, 0f, 1000f, 1000f, 0f, 0f, 12f, -8f, 2.35f, 1f, true, true
        )
        val after = SpatialWindowGeometry.project(
            0f, 0f, 1000f, 1000f, 65f, 22f, 12f, -8f, 2.35f, 1f, true, true
        )
        assertEquals(before.left, after.left, 0.001f)
        assertEquals(before.top, after.top, 0.001f)
        assertEquals(before.right, after.right, 0.001f)
        assertEquals(before.bottom, after.bottom, 0.001f)
    }

    @Test
    fun shortestAngleWrapsAcrossTheCompassBoundary() {
        assertEquals(2f, SpatialWindowGeometry.shortestAngle(-179f - 179f), 0.001f)
        assertEquals(-179f, SpatialWindowGeometry.shortestAngle(181f), 0.001f)
    }
}
