package com.soscreate.ar

/**
 * Index-to-thumb interaction:
 * - one sustained contact starts a drag after holdThresholdMs;
 * - two short contacts in the doubleTapWindowMs emit one CLICK;
 * - releasing a held contact emits UP.
 *
 * Timing is based on monotonic elapsedRealtime supplied by the caller.
 */
class PinchButtonController(
    private val holdThresholdMs: Long = 420L,
    private val doubleTapWindowMs: Long = 420L,
    private val minimumTapDurationMs: Long = 25L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }
    private enum class Stage { IDLE, CONTACT, WAIT_SECOND, HELD, INVALID_CONTACT }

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

        if (stage == Stage.WAIT_SECOND &&
            nowMs - firstTapReleasedAt > doubleTapWindowMs
        ) {
            stage = Stage.IDLE
        }

        when (stage) {
            Stage.IDLE -> if (contact) beginContact(nowMs)

            Stage.CONTACT -> {
                if (!contact) {
                    val duration = nowMs - contactStartedAt
                    if (duration >= minimumTapDurationMs) {
                        stage = Stage.WAIT_SECOND
                        firstTapReleasedAt = nowMs
                    } else {
                        stage = Stage.IDLE
                    }
                } else if (nowMs - contactStartedAt >= holdThresholdMs) {
                    stage = Stage.HELD
                    return Signal.DOWN
                }
            }

            Stage.WAIT_SECOND -> if (contact) beginContact(nowMs)

            Stage.HELD -> if (!contact) {
                reset()
                return Signal.UP
            }

            Stage.INVALID_CONTACT -> if (!contact) reset()
        }

        // A second short contact completes the double tap only after release.
        if (stage == Stage.CONTACT && firstTapReleasedAt > 0L &&
            nowMs - contactStartedAt >= holdThresholdMs && contact
        ) {
            stage = Stage.HELD
            return Signal.DOWN
        }
        if (stage == Stage.WAIT_SECOND && !contact &&
            nowMs - firstTapReleasedAt > doubleTapWindowMs
        ) {
            stage = Stage.IDLE
        }
        return Signal.NONE
    }

    private fun beginContact(nowMs: Long) {
        stage = Stage.CONTACT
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
