package com.soscreate.ar

/**
 * Converts one stable thumb/index contact into one click. The click is emitted once while
 * the fingers are touching; holding never repeats or turns into a drag.
 */
class PinchButtonController(
    private val minimumContactDurationMs: Long = 30L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }

    private var contactActive = false
    private var contactStartedAt = 0L
    private var clickEligible = false
    private var clickSent = false

    val isHeld: Boolean get() = false

    @Suppress("UNUSED_PARAMETER")
    fun update(
        contact: Boolean,
        handPresent: Boolean,
        nowMs: Long,
        allowHold: Boolean = false,
        clickOnRelease: Boolean = contact
    ): Signal {
        if (!handPresent || !contact) {
            clearContact()
            return Signal.NONE
        }
        if (!contactActive) {
            contactActive = true
            contactStartedAt = nowMs
            clickEligible = clickOnRelease
            clickSent = false
        } else {
            clickEligible = clickEligible || clickOnRelease
        }
        if (!clickSent && clickEligible && nowMs - contactStartedAt >= minimumContactDurationMs) {
            clickSent = true
            return Signal.CLICK
        }
        return Signal.NONE
    }

    fun reset(): Signal {
        clearContact()
        return Signal.NONE
    }

    private fun clearContact() {
        contactActive = false
        contactStartedAt = 0L
        clickEligible = false
        clickSent = false
    }
}
