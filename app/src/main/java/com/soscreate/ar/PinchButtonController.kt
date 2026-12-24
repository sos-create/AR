package com.soscreate.ar

/**
 * Index-to-thumb interaction with explicit separation between taps:
 * - two short contacts inside doubleTapWindowMs emit exactly one CLICK;
 * - one uninterrupted contact held for holdThresholdMs emits DOWN, then UP on release;
 * - after a click or drag, a neutral release guard prevents a noisy contact tail
 *   from being interpreted as the next gesture.
 */
class PinchButtonController(
    private val holdThresholdMs: Long = 700L,
    private val doubleTapWindowMs: Long = 500L,
    private val minimumTapDurationMs: Long = 30L,
    private val releaseGuardMs: Long = 100L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }
    private enum class Stage {
        IDLE, FIRST_CONTACT, WAIT_SECOND, SECOND_CONTACT, HELD, RELEASE_GUARD
    }

    private var stage = Stage.IDLE
    private var contactStartedAt = 0L
    private var firstTapReleasedAt = 0L
    private var guardStartedAt = 0L

    val isHeld: Boolean
        get() = stage == Stage.HELD

    fun update(contact: Boolean, handPresent: Boolean, nowMs: Long): Signal {
        if (!handPresent) {
            val wasHeld = isHeld
            reset()
            return if (wasHeld) Signal.UP else Signal.NONE
        }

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
                    val duration = nowMs - contactStartedAt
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
                    val duration = nowMs - contactStartedAt
                    stage = Stage.RELEASE_GUARD
                    guardStartedAt = nowMs
                    firstTapReleasedAt = 0L
                    return if (duration >= minimumTapDurationMs) Signal.CLICK else Signal.NONE
                }
            }

            Stage.HELD -> if (!contact) {
                stage = Stage.RELEASE_GUARD
                guardStartedAt = nowMs
                return Signal.UP
            }

            Stage.RELEASE_GUARD -> {
                // Ignore contact flicker until the fingers stay separated long enough.
                if (!contact && nowMs - guardStartedAt >= releaseGuardMs) {
                    stage = Stage.IDLE
                    guardStartedAt = 0L
                    contactStartedAt = 0L
                }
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
        guardStartedAt = 0L
        return if (wasHeld) Signal.UP else Signal.NONE
    }
}
