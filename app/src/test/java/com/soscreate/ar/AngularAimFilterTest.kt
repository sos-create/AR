package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AngularAimFilterTest {
    @Test
    fun firstSampleInitializesFilter() {
        val filter = AngularAimFilter()
        val aim = filter.filter(WorldAim(15f, -8f), 1_000L)
        assertEquals(15f, aim.yaw, 0.001f)
        assertEquals(-8f, aim.pitch, 0.001f)
    }

    @Test
    fun smallLandmarkJitterStaysInsideDeadZone() {
        val filter = AngularAimFilter()
        filter.filter(WorldAim(0f, 0f), 1_000L)
        var result = WorldAim(0f, 0f)
        for (i in 1..30) {
            val jitter = if (i % 2 == 0) 0.12f else -0.12f
            result = filter.filter(WorldAim(jitter, -jitter), 1_000L + i * 16L)
        }
        assertTrue(kotlin.math.abs(result.yaw) < 0.05f)
        assertTrue(kotlin.math.abs(result.pitch) < 0.05f)
    }

    @Test
    fun isolatedLargeJumpIsRejectedUntilConfirmed() {
        val filter = AngularAimFilter()
        filter.filter(WorldAim(0f, 0f), 1_000L)
        val first = filter.filter(WorldAim(55f, 0f), 1_020L)
        assertEquals(0f, first.yaw, 0.001f)
        val second = filter.filter(WorldAim(55f, 0f), 1_040L)
        assertTrue(second.yaw > 0f)
    }

    @Test
    fun yawWrapUsesShortestAngularDistance() {
        val filter = AngularAimFilter()
        filter.filter(WorldAim(179f, 0f), 1_000L)
        val aim = filter.filter(WorldAim(-179f, 0f), 1_016L)
        assertTrue(aim.yaw > 179f || aim.yaw < -179f)
    }

    @Test
    fun lowConfidenceFrameDoesNotMoveTheCursor() {
        val filter = AngularAimFilter()
        filter.filter(WorldAim(4f, 2f), 1_000L)
        val aim = filter.filter(WorldAim(80f, -50f), 1_040L, confidence = 0.1f)
        assertEquals(4f, aim.yaw, 0.001f)
        assertEquals(2f, aim.pitch, 0.001f)
    }
}
