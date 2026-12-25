package com.soscreate.ar

/**
 * Two quick pinch contacts emit one click. A single firm contact held for 850 ms
 * becomes a drag. The hold timer is reset whenever contact quality drops.
 */
class PinchButtonController(
    private val holdThresholdMs: Long = 850L,
    private val doubleTapWindowMs: Long = 520L,
    private val minimumTapDurationMs: Long = 25L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }
    private enum class Stage { IDLE, FIRST_CONTACT, WAIT_SECOND, SECOND_CONTACT, HELD }

    private var stage = Stage.IDLE
    private var contactStartedAt = 0L
    private var firstTapReleasedAt = 0L
    private var holdEligibleSince: Long? = null

    val isHeld: Boolean get() = stage == Stage.HELD

    fun update(contact: Boolean, handPresent: Boolean, nowMs: Long, allowHold: Boolean = true): Signal {
        if (!handPresent) {
            val wasHeld = isHeld
            reset()
            return if (wasHeld) Signal.UP else Signal.NONE
        }
        if (stage == Stage.WAIT_SECOND && nowMs - firstTapReleasedAt > doubleTapWindowMs) {
            stage = Stage.IDLE
            firstTapReleasedAt = 0L
            holdEligibleSince = null
        }
        when (stage) {
            Stage.IDLE -> if (contact) beginContact(Stage.FIRST_CONTACT, nowMs, allowHold)
            Stage.FIRST_CONTACT -> {
                if (contact) {
                    if (allowHold) {
                        if (holdEligibleSince == null) holdEligibleSince = nowMs
                        if (nowMs - (holdEligibleSince ?: nowMs) >= holdThresholdMs) {
                            stage = Stage.HELD
                            return Signal.DOWN
                        }
                    } else holdEligibleSince = null
                } else {
                    val duration = (nowMs - contactStartedAt).coerceAtLeast(0L)
                    holdEligibleSince = null
                    if (duration >= minimumTapDurationMs) {
                        stage = Stage.WAIT_SECOND
                        firstTapReleasedAt = nowMs
                    } else stage = Stage.IDLE
                }
            }
            Stage.WAIT_SECOND -> if (contact) beginContact(Stage.SECOND_CONTACT, nowMs, allowHold)
            Stage.SECOND_CONTACT -> {
                if (contact) {
                    if (allowHold) {
                        if (holdEligibleSince == null) holdEligibleSince = nowMs
                        if (nowMs - (holdEligibleSince ?: nowMs) >= holdThresholdMs) {
                            stage = Stage.HELD
                            return Signal.DOWN
                        }
                    } else holdEligibleSince = null
                } else {
                    val duration = (nowMs - contactStartedAt).coerceAtLeast(0L)
                    stage = Stage.IDLE
                    contactStartedAt = 0L
                    firstTapReleasedAt = 0L
                    holdEligibleSince = null
                    return if (duration >= minimumTapDurationMs) Signal.CLICK else Signal.NONE
                }
            }
            Stage.HELD -> if (!contact) {
                stage = Stage.IDLE
                contactStartedAt = 0L
                firstTapReleasedAt = 0L
                holdEligibleSince = null
                return Signal.UP
            }
        }
        return Signal.NONE
    }

    private fun beginContact(next: Stage, nowMs: Long, allowHold: Boolean) {
        stage = next
        contactStartedAt = nowMs
        holdEligibleSince = nowMs.takeIf { allowHold }
    }

    fun reset(): Signal {
        val wasHeld = isHeld
        stage = Stage.IDLE
        contactStartedAt = 0L
        firstTapReleasedAt = 0L
        holdEligibleSince = null
        return if (wasHeld) Signal.UP else Signal.NONE
    }
}
