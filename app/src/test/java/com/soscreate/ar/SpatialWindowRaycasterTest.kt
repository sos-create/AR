package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialWindowRaycasterTest {
    private fun window(
        id: Int = 1,
        yaw: Float = 0f,
        pitch: Float = 0f,
        distance: Float = 2.35f,
        locked: Boolean = false
    ) = VrSpatialWindow(
        displayId = id,
        packageName = "example.app",
        title = "Example",
        bitmap = null,
        anchorYaw = yaw,
        anchorPitch = pitch,
        distance = distance,
        headLocked = locked
    )

    @Test
    fun centerRayHitsCenterOfPanel() {
        val hit = SpatialWindowRaycaster.hit(window(), WorldAim(0f, 0f), 0f, 0f)!!
        assertEquals(0.5f, hit.x, 0.001f)
        assertEquals(0.5f, hit.y, 0.001f)
        assertEquals(2.35f, hit.distance, 0.001f)
    }

    @Test
    fun rayOnRightSideHitsRightPartOfPanel() {
        val hit = SpatialWindowRaycaster.hit(window(), WorldAim(10f, 0f), 0f, 0f)!!
        assertTrue(hit.x > 0.5f)
    }

    @Test
    fun rayOutsidePanelDoesNotHit() {
        assertNull(SpatialWindowRaycaster.hit(window(), WorldAim(75f, 0f), 0f, 0f))
    }

    @Test
    fun headLockedPanelFollowsCurrentHeadPose() {
        val panel = window(yaw = 0f, pitch = 0f, locked = true)
        val hit = SpatialWindowRaycaster.hit(panel, WorldAim(35f, 12f), 35f, 12f)!!
        assertEquals(0.5f, hit.x, 0.001f)
        assertEquals(0.5f, hit.y, 0.001f)
    }

    @Test
    fun headLockedPanelUsesGazePlusStoredGestureOffset() {
        val panel = window(yaw = 12f, pitch = -8f, locked = true)
        val hit = SpatialWindowRaycaster.hit(panel, WorldAim(52f, 7f), 40f, 15f)!!
        assertEquals(0.5f, hit.x, 0.001f)
        assertEquals(0.5f, hit.y, 0.001f)
    }

    @Test
    fun trackedRayIntersectsFixedRoomPlaneAtCorrectPoint() {
        val point = SpatialWindowRaycaster.intersectWorldPlane(
            WorldRay(0f, 0f, 0f, 0f, 0f, -1f),
            0f, 0f, -2f, 0f, 0f
        )!!
        assertEquals(0f, point[0], 0.001f)
        assertEquals(0f, point[1], 0.001f)
        assertEquals(-2f, point[2], 0.001f)
    }

    @Test
    fun trackedRayDoesNotIntersectPlaneBehindCamera() {
        assertNull(
            SpatialWindowRaycaster.intersectWorldPlane(
                WorldRay(0f, 0f, 0f, 0f, 0f, 1f),
                0f, 0f, -2f, 0f, 0f
            )
        )
    }

    @Test
    fun nearestOverlappingPanelReceivesRay() {
        val far = window(id = 1, distance = 4f)
        val near = window(id = 2, distance = 1.5f)
        val target = SpatialWindowRaycaster.nearest(
            listOf(far, near), WorldAim(0f, 0f), 0f, 0f
        )!!.first
        assertEquals(2, target.displayId)
    }
}
