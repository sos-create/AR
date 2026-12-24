package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InferenceFrameGateTest {
    @Test
    fun skipsExactlyOneOfEveryThreeFramesWithoutStalling() {
        val gate = InferenceFrameGate(skipEvery = 3)
        val actual = (1..9).map { gate.shouldInfer() }
        assertEquals(listOf(true, true, false, true, true, false, true, true, false), actual)
    }

    @Test
    fun supportsEveryFrameWhenSkipIsDisabled() {
        val gate = InferenceFrameGate(skipEvery = 1)
        repeat(12) { assertTrue(gate.shouldInfer()) }
    }

    @Test
    fun resetRestartsTheCadence() {
        val gate = InferenceFrameGate(skipEvery = 3)
        assertTrue(gate.shouldInfer())
        assertTrue(gate.shouldInfer())
        assertFalse(gate.shouldInfer())
        gate.reset()
        assertTrue(gate.shouldInfer())
        assertTrue(gate.shouldInfer())
        assertFalse(gate.shouldInfer())
    }
}
