package com.soscreate.ar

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
}
