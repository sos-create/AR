package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Test

class SpatialWindowRaycasterTest {
    @Test
    fun headLockedWindowHitUsesGazePlusGestureOffset() {
        val window = VrSpatialWindow(
            displayId = 7,
            packageName = "test",
            title = "Test",
            bitmap = null,
            anchorYaw = 12f,
            anchorPitch = -8f,
            distance = 2.35f,
            headLocked = true
        )
        val hit = SpatialWindowRaycaster.hit(
            window = window,
            rayAim = WorldAim(52f, 7f),
            headYaw = 40f,
            headPitch = 15f
        )
        assertEquals(0.5f, hit?.x ?: -1f, 0.001f)
        assertEquals(0.5f, hit?.y ?: -1f, 0.001f)
    }
}
