package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Test

class PinchCursorAnchorTest {
    @Test
    fun clickReleaseKeepsMidpointBetweenIndexAndThumbPads() {
        val anchor = PinchCursorAnchor()
        val index = 0.21f to 0.73f
        val thumb = 0.64f to 0.39f
        val midpoint = 0.425f to 0.56f

        assertEquals(
            midpoint,
            anchor.resolve(index, thumb, true, PinchButtonController.Signal.NONE)
        )
        assertEquals(
            midpoint,
            anchor.resolve(index, null, false, PinchButtonController.Signal.CLICK)
        )
        assertEquals(index, anchor.resolve(index, null, false, PinchButtonController.Signal.NONE))
    }

    @Test
    fun dragReleaseUsesTheLastContactMidpoint() {
        val anchor = PinchCursorAnchor()
        val index = 0.32f to 0.54f
        val thumb = 0.52f to 0.44f
        val midpoint = 0.42f to 0.49f
        assertEquals(
            midpoint,
            anchor.resolve(index, thumb, true, PinchButtonController.Signal.DOWN)
        )

        assertEquals(
            midpoint,
            anchor.resolve(0.2f to 0.2f, null, false, PinchButtonController.Signal.UP)
        )
    }

    @Test
    fun resetDoesNotLeakPreviousTapCoordinates() {
        val anchor = PinchCursorAnchor()
        val oldThumb = 0.8f to 0.2f
        anchor.resolve(0f to 0f, oldThumb, true, PinchButtonController.Signal.NONE)
        anchor.reset()

        val index = 0.3f to 0.7f
        assertEquals(
            index,
            anchor.resolve(index, null, false, PinchButtonController.Signal.CLICK)
        )
    }
}
