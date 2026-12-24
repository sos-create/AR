package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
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


class HeadPitchGateTest {
    @Test
    fun ignoresHeadMovementWhileKeyboardIsClosed() {
        val gate = HeadPitchGate()
        assertEquals(0f, gate.output(24f, 1f), 0.0001f)
        assertFalse(gate.isEnabled())
    }

    @Test
    fun capturesNeutralAngleWhenKeyboardOpens() {
        val gate = HeadPitchGate()
        assertEquals(0f, gate.setEnabled(true, 18f), 0.0001f)
        assertEquals(0f, gate.output(18f, 1f), 0.0001f)
        assertEquals(12f, gate.output(30f, 1f), 0.0001f)
        assertTrue(gate.isEnabled())
    }

    @Test
    fun appliesSensitivityOnlyToVerticalMovementAndResetsWhenClosed() {
        val gate = HeadPitchGate()
        gate.setEnabled(true, -10f)
        assertEquals(30f, gate.output(5f, 2f), 0.0001f)
        assertEquals(0f, gate.setEnabled(false, 5f), 0.0001f)
        assertEquals(0f, gate.output(45f, 2f), 0.0001f)
    }
}
