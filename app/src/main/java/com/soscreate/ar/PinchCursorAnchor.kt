package com.soscreate.ar

/**
 * Keeps the pointer at the midpoint between the index and thumb pads while pinching.
 * The midpoint is a more stable contact location than using the thumb tip alone.
 * On the CLICK/DOWN/UP frame it remains frozen so the action lands where contact occurred.
 */
class PinchCursorAnchor {
    private var lastContactCursor: Pair<Float, Float>? = null

    fun resolve(
        indexCursor: Pair<Float, Float>,
        thumbCursor: Pair<Float, Float>?,
        pinchActive: Boolean,
        signal: PinchButtonController.Signal
    ): Pair<Float, Float> {
        if (pinchActive && thumbCursor != null) {
            val contact = (
                (indexCursor.first + thumbCursor.first) * 0.5f
                ).coerceIn(0f, 1f) to (
                (indexCursor.second + thumbCursor.second) * 0.5f
                ).coerceIn(0f, 1f)
            lastContactCursor = contact
            return contact
        }

        return when (signal) {
            PinchButtonController.Signal.CLICK,
            PinchButtonController.Signal.DOWN,
            PinchButtonController.Signal.UP -> lastContactCursor ?: indexCursor
            PinchButtonController.Signal.NONE -> indexCursor
        }
    }

    fun reset() {
        lastContactCursor = null
    }
}
