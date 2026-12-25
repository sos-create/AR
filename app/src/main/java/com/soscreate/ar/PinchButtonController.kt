package com.soscreate.ar

/**
 * Converts a debounced index-to-thumb contact into deliberate actions:
 * - two short contacts with a release between them emit one CLICK;
 * - one uninterrupted contact held for holdThresholdMs emits DOWN, then UP on release;
 * - after a click the controller is immediately ready for a new tap sequence.
 *
 * Contact noise is filtered by PinchRatioFilter before it reaches this state machine.
 */
class PinchButtonController(
    private val holdThresholdMs: Long = 700L,
    private val doubleTapWindowMs: Long = 520L,
    private val minimumTapDurationMs: Long = 25L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }

    private enum class Stage {
        IDLE,
        FIRST_CONTACT,
        WAIT_SECOND,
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
            val wasHeld = isHeld
            reset()
            return if (wasHeld) Signal.UP else Signal.NONE
        }

        // Expire an unfinished first tap before processing the current frame. If a
        // new contact is already present, it becomes the first contact of a new pair.
        if (stage == Stage.WAIT_SECOND &&
            nowMs - firstTapReleasedAt > doubleTapWindowMs
        ) {
            stage = Stage.IDLE
            firstTapReleasedAt = 0L
        }

        when (stage) {
            Stage.IDLE -> if (contact) {
                beginContact(Stage.FIRST_CONTACT, nowMs)
            }

            Stage.FIRST_CONTACT -> {
                if (contact) {
                    if (nowMs - contactStartedAt >= holdThresholdMs) {
                        stage = Stage.HELD
                        return Signal.DOWN
                    }
                } else {
                    val duration = (nowMs - contactStartedAt).coerceAtLeast(0L)
                    if (duration >= minimumTapDurationMs) {
                        stage = Stage.WAIT_SECOND
                        firstTapReleasedAt = nowMs
                    } else {
                        stage = Stage.IDLE
                    }
                }
            }

            Stage.WAIT_SECOND -> if (contact) {
                beginContact(Stage.SECOND_CONTACT, nowMs)
            }

            Stage.SECOND_CONTACT -> {
                if (contact) {
                    if (nowMs - contactStartedAt >= holdThresholdMs) {
                        stage = Stage.HELD
                        return Signal.DOWN
                    }
                } else {
                    val duration = (nowMs - contactStartedAt).coerceAtLeast(0L)
                    stage = Stage.IDLE
                    contactStartedAt = 0L
                    firstTapReleasedAt = 0L
                    return if (duration >= minimumTapDurationMs) Signal.CLICK else Signal.NONE
                }
            }

            Stage.HELD -> if (!contact) {
                stage = Stage.IDLE
                contactStartedAt = 0L
                firstTapReleasedAt = 0L
                return Signal.UP
            }
        }
        return Signal.NONE
    }

    private fun beginContact(next: Stage, nowMs: Long) {
        stage = next
        contactStartedAt = nowMs
    }

    fun reset(): Signal {
        val wasHeld = isHeld
        stage = Stage.IDLE
        contactStartedAt = 0L
        firstTapReleasedAt = 0L
        return if (wasHeld) Signal.UP else Signal.NONE
    }
}
