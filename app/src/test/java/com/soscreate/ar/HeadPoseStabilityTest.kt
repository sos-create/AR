package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Test

class HeadPoseStabilityTest {
    @Test
    fun tinySensorJitterDoesNotMoveWorldAnchoredWindows() {
        assertEquals(0f, HeadPoseStability.stabilizeDelta(0.20f, 0.016f), 0.0001f)
        assertEquals(0f, HeadPoseStability.stabilizeDelta(-0.31f, 0.016f), 0.0001f)
    }

    @Test
    fun realMovementRemainsResponsiveOutsideDeadband() {
        assertEquals(0.68f, HeadPoseStability.stabilizeDelta(1.0f, 0.016f), 0.0001f)
        assertEquals(-0.68f, HeadPoseStability.stabilizeDelta(-1.0f, 0.016f), 0.0001f)
    }

    @Test
    fun oneFrameSensorSpikeIsRateLimited() {
        assertEquals(3.84f, HeadPoseStability.stabilizeDelta(90f, 0.016f), 0.0001f)
    }

    @Test
    fun invalidTimingCannotCreateAnAngularJump() {
        assertEquals(0f, HeadPoseStability.stabilizeDelta(10f, 0f), 0.0001f)
        assertEquals(0f, HeadPoseStability.stabilizeDelta(Float.NaN, 0.016f), 0.0001f)
    }
}
