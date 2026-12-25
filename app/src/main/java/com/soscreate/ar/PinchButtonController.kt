package com.soscreate.ar

/** Two short thumb/index contacts make one click; a continuous contact becomes a drag. */
class PinchButtonController(
    private val holdThresholdMs: Long = 450L,
    private val minimumClickDurationMs: Long = 30L,
    private val maximumTapDurationMs: Long = 300L,
    private val doubleTapWindowMs: Long = 420L
) {
    enum class Signal { NONE, CLICK, DOWN, UP }
    private enum class Stage { IDLE, CONTACT, HELD }
    private var stage = Stage.IDLE
    private var contactStartedAt = 0L
    private var clickEligible = false
    private var firstTapReleasedAt = 0L
    private var secondTapCandidate = false
    val isHeld: Boolean get() = stage == Stage.HELD

    fun update(contact: Boolean, handPresent: Boolean, nowMs: Long,
        allowHold: Boolean = true, clickOnRelease: Boolean = contact): Signal {
        if (!handPresent) { val held = isHeld; clearContact(); if (held) firstTapReleasedAt = 0L; return if (held) Signal.UP else Signal.NONE }
        when (stage) {
            Stage.IDLE -> {
                if (firstTapReleasedAt > 0L && (nowMs < firstTapReleasedAt || nowMs-firstTapReleasedAt > doubleTapWindowMs)) firstTapReleasedAt = 0L
                if (contact) {
                    secondTapCandidate = clickOnRelease && firstTapReleasedAt > 0L && nowMs >= firstTapReleasedAt && nowMs-firstTapReleasedAt <= doubleTapWindowMs
                    if (!clickOnRelease) firstTapReleasedAt = 0L
                    stage = Stage.CONTACT; contactStartedAt = nowMs; clickEligible = clickOnRelease
                }
            }
            Stage.CONTACT -> {
                if (!contact) {
                    val duration=(nowMs-contactStartedAt).coerceAtLeast(0L)
                    val shortTap=clickEligible && duration in minimumClickDurationMs..maximumTapDurationMs
                    val click=shortTap && secondTapCandidate
                    firstTapReleasedAt=if(shortTap && !click) nowMs else 0L
                    clearContact(); return if(click) Signal.CLICK else Signal.NONE
                }
                clickEligible=clickEligible || clickOnRelease
                if(allowHold && nowMs-contactStartedAt>=holdThresholdMs){
                    stage=Stage.HELD; firstTapReleasedAt=0L; secondTapCandidate=false; return Signal.DOWN
                }
            }
            Stage.HELD -> if(!contact){ clearContact(); firstTapReleasedAt=0L; return Signal.UP }
        }
        return Signal.NONE
    }
    fun reset(): Signal { val held=isHeld; clearContact(); firstTapReleasedAt=0L; return if(held) Signal.UP else Signal.NONE }
    private fun clearContact(){ stage=Stage.IDLE; contactStartedAt=0L; clickEligible=false; secondTapCandidate=false }
}
