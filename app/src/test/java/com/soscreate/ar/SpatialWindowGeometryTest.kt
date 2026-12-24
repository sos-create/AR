package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SpatialWindowGeometryTest {
    @Test
    fun headLockedWindowKeepsGestureOffsetWhenHeadMoves() {
        val before = SpatialWindowGeometry.project(
            eyeLeft = 0f, eyeTop = 0f, eyeWidth = 1000f, eyeHeight = 1000f,
            headYaw = 0f, headPitch = 0f, anchorYaw = 12f, anchorPitch = -8f,
            distance = 2.35f, scale = 1f, headLocked = true, leftEye = true
        )
        val after = SpatialWindowGeometry.project(
            eyeLeft = 0f, eyeTop = 0f, eyeWidth = 1000f, eyeHeight = 1000f,
            headYaw = 65f, headPitch = 22f, anchorYaw = 12f, anchorPitch = -8f,
            distance = 2.35f, scale = 1f, headLocked = true, leftEye = true
        )
        assertEquals(before.left, after.left, 0.001f)
        assertEquals(before.top, after.top, 0.001f)
        assertEquals(before.right, after.right, 0.001f)
        assertEquals(before.bottom, after.bottom, 0.001f)
    }

    @Test
    fun worldLockedWindowRemainsRoomAnchored() {
        val before = SpatialWindowGeometry.project(
            eyeLeft = 0f, eyeTop = 0f, eyeWidth = 1000f, eyeHeight = 1000f,
            headYaw = 0f, headPitch = 0f, anchorYaw = 12f, anchorPitch = -8f,
            distance = 2.35f, scale = 1f, headLocked = false, leftEye = true
        )
        val after = SpatialWindowGeometry.project(
            eyeLeft = 0f, eyeTop = 0f, eyeWidth = 1000f, eyeHeight = 1000f,
            headYaw = 65f, headPitch = 22f, anchorYaw = 12f, anchorPitch = -8f,
            distance = 2.35f, scale = 1f, headLocked = false, leftEye = true
        )
        assertNotEquals(before.left, after.left, 0.01f)
    }
}
