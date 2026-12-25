package com.soscreate.ar

import org.junit.Assert.assertEquals
import org.junit.Test

class PinchCursorAnchorTest {
    @Test
    fun clickReleaseKeepsMidpointBetweenIndexAndThumbPads() {
        val anchor = PinchCursorAnchor()
        val index = 0.21f to 0.73f
        val thumb = 0.64f to 0.39f

        val pressed = anchor.resolve(index, thumb, true, PinchButtonController.Signal.NONE)
        assertEquals(0.425f, pressed.first, 0.0001f)
        assertEquals(0.56f, pressed.second, 0.0001f)

        val released = anchor.resolve(index, null, false, PinchButtonController.Signal.CLICK)
        assertEquals(pressed.first, released.first, 0.0001f)
        assertEquals(pressed.second, released.second, 0.0001f)
        assertEquals(index, anchor.resolve(index, null, false, PinchButtonController.Signal.NONE))
    }

    @Test
    fun dragReleaseUsesTheLastContactMidpoint() {
        val anchor = PinchCursorAnchor()
        val index = 0.32f to 0.54f
        val thumb = 0.52f to 0.44f
        val pressed = anchor.resolve(index, thumb, true, PinchButtonController.Signal.DOWN)
        assertEquals(0.42f, pressed.first, 0.0001f)
        assertEquals(0.49f, pressed.second, 0.0001f)

        val released = anchor.resolve(
            0.2f to 0.2f, null, false, PinchButtonController.Signal.UP
        )
        assertEquals(pressed.first, released.first, 0.0001f)
        assertEquals(pressed.second, released.second, 0.0001f)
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
