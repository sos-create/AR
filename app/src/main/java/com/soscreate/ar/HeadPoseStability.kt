package com.soscreate.ar

import kotlin.math.abs
import kotlin.math.sign

/**
 * Rejects sub-degree sensor noise and limits single-sample angular jumps.
 * The caller still applies its own time-based low-pass after this dead-zone/rate limiter.
 */
object HeadPoseStability {
    fun stabilizeDelta(
        deltaDegrees: Float,
        deltaSeconds: Float,
        deadbandDegrees: Float = 0.32f,
        maximumDegreesPerSecond: Float = 240f
    ): Float {
        if (!deltaDegrees.isFinite() || !deltaSeconds.isFinite() ||
            deltaSeconds <= 0f || deadbandDegrees < 0f || maximumDegreesPerSecond <= 0f
        ) return 0f

        val magnitude = abs(deltaDegrees)
        if (magnitude <= deadbandDegrees) return 0f
        val outsideDeadband = magnitude - deadbandDegrees
        val maximumStep = maximumDegreesPerSecond * deltaSeconds.coerceAtMost(0.08f)
        return sign(deltaDegrees) * outsideDeadband.coerceAtMost(maximumStep)
    }
}
