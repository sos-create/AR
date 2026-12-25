package com.soscreate.ar

/**
 * Quest-style pinch interaction: one short pinch clicks; a continuous pinch becomes a grab.
 * Palm grab can share the contact state without creating a click when it is released quickly.
 */
class PinchButtonController(
    private val holdThresholdMs: Long = 450L,
    private val minimumClickDurationMs: Long = 30L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }
    private enum class Stage { IDLE, CONTACT, HELD }
    private var stage = Stage.IDLE
    private var contactStartedAt = 0L
    private var clickEligible = false

    val isHeld: Boolean get() = stage == Stage.HELD

    fun update(
        contact: Boolean,
        handPresent: Boolean,
        nowMs: Long,
        allowHold: Boolean = true,
        clickOnRelease: Boolean = contact
    ): Signal {
        if (!handPresent) {
            val wasHeld = isHeld
            clear()
            return if (wasHeld) Signal.UP else Signal.NONE
        }
        when (stage) {
            Stage.IDLE -> if (contact) {
                stage = Stage.CONTACT
                contactStartedAt = nowMs
                clickEligible = clickOnRelease
            }
            Stage.CONTACT -> {
                if (!contact) {
                    val duration = (nowMs - contactStartedAt).coerceAtLeast(0L)
                    val shouldClick = clickEligible && duration >= minimumClickDurationMs
                    clear()
                    return if (shouldClick) Signal.CLICK else Signal.NONE
                }
                // A pinch may naturally transition into a palm grab without dropping the object.
                clickEligible = clickEligible || clickOnRelease
                if (allowHold && nowMs - contactStartedAt >= holdThresholdMs) {
                    stage = Stage.HELD
                    return Signal.DOWN
                }
            }
            Stage.HELD -> if (!contact) {
                clear()
                return Signal.UP
            }
        }
        return Signal.NONE
    }

    fun reset(): Signal {
        val wasHeld = isHeld
        clear()
        return if (wasHeld) Signal.UP else Signal.NONE
    }

    private fun clear() {
        stage = Stage.IDLE
        contactStartedAt = 0L
        clickEligible = false
    }
}
