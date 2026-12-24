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


/**
 * A keyboard-only head-pitch gate. It captures the current neutral angle when enabled,
 * ignores yaw/roll entirely, and returns to a hard zero when the keyboard closes.
 */
class HeadPitchGate {
    private var enabled = false
    private var neutralPitch = 0f

    fun setEnabled(active: Boolean, currentRawPitch: Float): Float {
        if (active != enabled) {
            enabled = active
            neutralPitch = currentRawPitch.takeIf { it.isFinite() } ?: 0f
        }
        return output(currentRawPitch, 1f)
    }

    fun output(rawPitch: Float, sensitivity: Float): Float {
        if (!enabled || !rawPitch.isFinite() || !sensitivity.isFinite()) return 0f
        return ((rawPitch - neutralPitch) * sensitivity.coerceIn(0.35f, 2.0f))
            .coerceIn(-65f, 65f)
    }

    fun isEnabled(): Boolean = enabled
}
