package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorldCursorAnchorTest {
    @Test
    fun keepsTheOriginalWorldPointUntilTheClickFeedbackExpires() {
        val anchor = WorldCursorAnchor()
        val original = WorldCursorPoint(1.25f, -0.4f, 2.8f)

        anchor.latch(original, untilMs = 1_420L)

        // Later hand/camera updates do not overwrite the latched point.
        assertEquals(original, anchor.current(1_100L))
        assertEquals(original, anchor.current(1_419L))
    }

    @Test
    fun expiresExactlyAtTheRequestedTime() {
        val anchor = WorldCursorAnchor()
        anchor.latch(WorldCursorPoint(0f, 0f, 2f), untilMs = 500L)

        assertNull(anchor.current(500L))
        assertNull(anchor.current(501L))
    }

    @Test
    fun rejectsNonFiniteWorldCoordinates() {
        val anchor = WorldCursorAnchor()
        anchor.latch(WorldCursorPoint(Float.NaN, 0f, 2f), untilMs = 500L)

        assertNull(anchor.current(100L))
    }
}
