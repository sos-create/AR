package com.soscreate.ar

/** One short thumb/index contact clicks; a continuous contact becomes a drag. */
class PinchButtonController(
    private val holdThresholdMs: Long = 450L,
    private val minimumClickDurationMs: Long = 30L,
    private val maximumTapDurationMs: Long = 300L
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
            val held = isHeld
            clearContact()
            return if (held) Signal.UP else Signal.NONE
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
                    val click = clickEligible &&
                        duration in minimumClickDurationMs..maximumTapDurationMs
                    clearContact()
                    return if (click) Signal.CLICK else Signal.NONE
                }

                clickEligible = clickEligible || clickOnRelease
                if (allowHold && nowMs - contactStartedAt >= holdThresholdMs) {
                    stage = Stage.HELD
                    return Signal.DOWN
                }
            }

            Stage.HELD -> if (!contact) {
                clearContact()
                return Signal.UP
            }
        }
        return Signal.NONE
    }

    fun reset(): Signal {
        val held = isHeld
        clearContact()
        return if (held) Signal.UP else Signal.NONE
    }

    private fun clearContact() {
        stage = Stage.IDLE
        contactStartedAt = 0L
        clickEligible = false
    }
}
