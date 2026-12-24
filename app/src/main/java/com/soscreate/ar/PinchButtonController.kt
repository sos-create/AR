package com.soscreate.ar

/**
 * Drag is deliberately a two-step gesture:
 * 1) a short index-to-thumb contact arms the drag;
 * 2) a second contact held long enough starts it.
 * A single accidental/long first pinch can therefore never move a window.
 */
class PinchButtonController(
    private val holdThresholdMs: Long = 420L,
    private val firstTapMaxDurationMs: Long = 320L,
    private val secondTapWindowMs: Long = 1_100L,
    private val minimumTapDurationMs: Long = 30L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }
    private enum class Stage {
        IDLE,
        FIRST_CONTACT,
        INVALID_FIRST_CONTACT,
        ARMED,
        SECOND_CONTACT,
        HELD
    }

    private var stage = Stage.IDLE
    private var contactStartedAt = 0L
    private var firstTapReleasedAt = 0L

    val isHeld: Boolean
        get() = stage == Stage.HELD

    fun update(contact: Boolean, handPresent: Boolean, nowMs: Long): Signal {
        if (!handPresent) {
            val wasHeld = stage == Stage.HELD
            reset()
            return if (wasHeld) Signal.UP else Signal.NONE
        }

        if (stage == Stage.ARMED && nowMs - firstTapReleasedAt > secondTapWindowMs) {
            stage = Stage.IDLE
        }

        when (stage) {
            Stage.IDLE -> if (contact) {
                stage = Stage.FIRST_CONTACT
                contactStartedAt = nowMs
            }

            Stage.FIRST_CONTACT -> {
                if (contact) {
                    if (nowMs - contactStartedAt > firstTapMaxDurationMs) {
                        stage = Stage.INVALID_FIRST_CONTACT
                    }
                } else {
                    val duration = nowMs - contactStartedAt
                    if (duration in minimumTapDurationMs..firstTapMaxDurationMs) {
                        stage = Stage.ARMED
                        firstTapReleasedAt = nowMs
                    } else {
                        reset()
                    }
                }
            }

            Stage.INVALID_FIRST_CONTACT -> if (!contact) reset()

            Stage.ARMED -> if (contact) {
                stage = Stage.SECOND_CONTACT
                contactStartedAt = nowMs
            }

            Stage.SECOND_CONTACT -> {
                if (!contact) {
                    // A second quick tap is not a click and does not start a drag.
                    reset()
                } else if (nowMs - contactStartedAt >= holdThresholdMs) {
                    stage = Stage.HELD
                    return Signal.DOWN
                }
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
        firstTapReleasedAt = 0L
        return if (wasHeld) Signal.UP else Signal.NONE
    }
}
