package com.soscreate.ar

/**
 * A sustained index-to-thumb pinch starts a window grab. Releasing before the hold threshold
 * does nothing; quick clicks are handled separately by ThumbExtensionClickController.
 */
class PinchButtonController(
    private val holdThresholdMs: Long = 420L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }
    private enum class Stage { IDLE, CONTACT, HELD }

    private var stage = Stage.IDLE
    private var contactStartedAt = 0L

    val isHeld: Boolean
        get() = stage == Stage.HELD

    fun update(contact: Boolean, handPresent: Boolean, nowMs: Long): Signal {
        if (!handPresent) {
            val wasHeld = stage == Stage.HELD
            reset()
            return if (wasHeld) Signal.UP else Signal.NONE
        }
        when (stage) {
            Stage.IDLE -> if (contact) {
                stage = Stage.CONTACT
                contactStartedAt = nowMs
            }
            Stage.CONTACT -> {
                if (contact && nowMs - contactStartedAt >= holdThresholdMs) {
                    stage = Stage.HELD
                    return Signal.DOWN
                }
                if (!contact) reset()
            }
            Stage.HELD -> if (!contact) {
                reset()
                return Signal.UP
            }
        }
        return Signal.NONE
    }

    fun reset(): Signal {
        val wasHeld = stage == Stage.HELD
        stage = Stage.IDLE
        contactStartedAt = 0L
        return if (wasHeld) Signal.UP else Signal.NONE
    }
}
