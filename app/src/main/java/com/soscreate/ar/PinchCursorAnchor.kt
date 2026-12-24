package com.soscreate.ar

/**
 * Keeps the actual pointer on the thumb tip during contact and on the same position
 * for the release frame that emits CLICK/DOWN/UP. This keeps the visual indicator,
 * world-space ray and injected touch coordinates in sync.
 */
class PinchCursorAnchor {
    private var lastThumbCursor: Pair<Float, Float>? = null

    fun resolve(
        indexCursor: Pair<Float, Float>,
        thumbCursor: Pair<Float, Float>?,
        pinchActive: Boolean,
        signal: PinchButtonController.Signal
    ): Pair<Float, Float> {
        if (pinchActive && thumbCursor != null) {
            lastThumbCursor = thumbCursor
            return thumbCursor
        }

        return when (signal) {
            PinchButtonController.Signal.CLICK,
            PinchButtonController.Signal.DOWN,
            PinchButtonController.Signal.UP -> lastThumbCursor ?: indexCursor
            PinchButtonController.Signal.NONE -> indexCursor
        }
    }

    fun reset() {
        lastThumbCursor = null
    }
}
