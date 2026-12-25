package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandCursorFilterTest {

    @Test
    fun stationaryLandmarkJitterIsSmoothed() {
        val filter = HandCursorFilter()
        filter.update(0.5f, 0.5f, 1_000L)

        var last = 0.5f to 0.5f
        val noisy = listOf(0.512f, 0.489f, 0.508f, 0.493f, 0.511f, 0.496f)
        noisy.forEachIndexed { index, x ->
            last = filter.update(x, 0.5f, 1_033L + index * 33L)
        }

        assertTrue("filtered coordinate should not follow the full raw jitter", last.first in 0.49f..0.51f)
    }

    @Test
    fun cursorRespondsToSustainedMovement() {
        val filter = HandCursorFilter()
        filter.update(0.2f, 0.5f, 1_000L)

        var result = 0.2f to 0.5f
        repeat(8) { index ->
            result = filter.update(0.8f, 0.5f, 1_033L + index * 33L)
        }

        assertTrue("cursor should move toward the new fingertip position", result.first > 0.70f)
        assertTrue("cursor should remain within normalized coordinates", result.first in 0f..1f)
    }

    @Test
    fun resetMakesNextPointImmediate() {
        val filter = HandCursorFilter()
        filter.update(0.2f, 0.3f, 1_000L)
        filter.update(0.9f, 0.8f, 1_033L)
        filter.reset()

        val result = filter.update(0.7f, 0.6f, 2_000L)
        assertTrue(result.first == 0.7f && result.second == 0.6f)
    }

    @Test
    fun tinyStillnessJitterDoesNotMoveTheCursor() {
        val filter = HandCursorFilter(stillnessRadius = 0.004f)
        val initial = filter.update(0.5f, 0.5f, 1_000L)
        val second = filter.update(0.502f, 0.499f, 1_033L)
        val third = filter.update(0.498f, 0.501f, 1_066L)
        assertEquals(initial.first, second.first, 0.0001f)
        assertEquals(initial.first, third.first, 0.0001f)
        assertEquals(initial.second, third.second, 0.0001f)
    }

    @Test
    fun slowIntentionalMotionAccumulatesPastStillnessAnchor() {
        val filter = HandCursorFilter(stillnessRadius = 0.004f)
        val initial = filter.update(0.5f, 0.5f, 1_000L)
        filter.update(0.502f, 0.5f, 1_033L)
        filter.update(0.504f, 0.5f, 1_066L)
        val moved = filter.update(0.507f, 0.5f, 1_099L)
        assertTrue(moved.first > initial.first)
    }
}
