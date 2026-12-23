package com.soscreate.ar

/**
 * Two short index-to-thumb taps make a click. A sustained second pinch is
 * reserved for gesture 3 (grabbing/moving a virtual window); it is not needed
 * to generate a click. Releasing/loss of tracking always releases a grab.
 */
class PinchButtonController(
    private val firstTapMaxMs: Long = 300L,
    private val doubleTapWindowMs: Long = 420L,
    private val holdThresholdMs: Long = 260L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }
    private enum class Stage { IDLE, FIRST_CONTACT, WAIT_SECOND, SECOND_CONTACT, HELD }

    private var stage = Stage.IDLE
    private var contactStartedAt = 0L
    private var firstReleasedAt = 0L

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
                stage = Stage.FIRST_CONTACT
                contactStartedAt = nowMs
            }

            Stage.FIRST_CONTACT -> if (!contact) {
                val duration = nowMs - contactStartedAt
                if (duration in 1..firstTapMaxMs) {
                    stage = Stage.WAIT_SECOND
                    firstReleasedAt = nowMs
                } else {
                    reset()
                }
            }

            Stage.WAIT_SECOND -> {
                if (nowMs - firstReleasedAt > doubleTapWindowMs) {
                    reset()
                    if (contact) {
                        stage = Stage.FIRST_CONTACT
                        contactStartedAt = nowMs
                    }
                } else if (contact) {
                    stage = Stage.SECOND_CONTACT
                    contactStartedAt = nowMs
                }
            }

            Stage.SECOND_CONTACT -> {
                if (contact && nowMs - contactStartedAt >= holdThresholdMs) {
                    stage = Stage.HELD
                    return Signal.DOWN
                }
                if (!contact) {
                    val duration = nowMs - contactStartedAt
                    reset()
                    if (duration in 1 until holdThresholdMs) return Signal.CLICK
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
        firstReleasedAt = 0L
        return if (wasHeld) Signal.UP else Signal.NONE
    }
}
