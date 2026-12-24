package com.soscreate.ar

/**
 * Two short index-to-thumb taps make a click. The second contact becomes a
 * grab only after being held for two seconds. The second contact must start within
 * 1.1 seconds after the first release. A single sustained pinch also starts a grab,
 * so window movement does not require the user to perform a double-pinch sequence.
 */
class PinchButtonController(
    private val firstTapMaxMs: Long = 650L,
    private val doubleTapWindowMs: Long = 1_100L,
    private val holdThresholdMs: Long = 420L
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

            Stage.FIRST_CONTACT -> {
                if (contact && nowMs - contactStartedAt >= holdThresholdMs) {
                    stage = Stage.HELD
                    return Signal.DOWN
                }
                if (!contact) {
                    val duration = nowMs - contactStartedAt
                    if (duration in 1..firstTapMaxMs) {
                        stage = Stage.WAIT_SECOND
                        firstReleasedAt = nowMs
                    } else {
                        reset()
                    }
                }
            }

            Stage.WAIT_SECOND -> {
                if (nowMs - firstReleasedAt >= doubleTapWindowMs) {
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
