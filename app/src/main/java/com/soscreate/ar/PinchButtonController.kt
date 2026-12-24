package com.soscreate.ar

/**
 * Index-to-thumb interaction:
 * - one sustained contact starts a drag after holdThresholdMs;
 * - two short contacts emit one CLICK on the second release;
 * - releasing a held contact emits UP.
 */
class PinchButtonController(
    private val holdThresholdMs: Long = 420L,
    private val doubleTapWindowMs: Long = 520L,
    private val minimumTapDurationMs: Long = 25L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }
    private enum class Stage { IDLE, FIRST_CONTACT, WAIT_SECOND, SECOND_CONTACT, HELD }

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
        ) stage = Stage.IDLE

        when (stage) {
            Stage.IDLE -> if (contact) start(Stage.FIRST_CONTACT, nowMs)

            Stage.FIRST_CONTACT -> {
                if (contact && nowMs - contactStartedAt >= holdThresholdMs) {
                    stage = Stage.HELD
                    return Signal.DOWN
                }
                if (!contact) {
                    if (nowMs - contactStartedAt >= minimumTapDurationMs) {
                        stage = Stage.WAIT_SECOND
                        firstTapReleasedAt = nowMs
                    } else reset()
                }
            }

            Stage.WAIT_SECOND -> if (contact) start(Stage.SECOND_CONTACT, nowMs)

            Stage.SECOND_CONTACT -> {
                if (contact && nowMs - contactStartedAt >= holdThresholdMs) {
                    stage = Stage.HELD
                    return Signal.DOWN
                }
                if (!contact) {
                    reset()
                    return Signal.CLICK
                }
            }

            Stage.HELD -> if (!contact) {
                reset()
                return Signal.UP
            }
        }
        return Signal.NONE
    }

    private fun start(next: Stage, nowMs: Long) {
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
