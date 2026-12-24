package com.soscreate.ar

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

data class WorldAim(val yaw: Float, val pitch: Float)

/**
 * Angular One Euro filter inspired by the adaptive ray filtering used in spatial hand pointers.
 *
 * It filters in the room coordinate frame, not in the camera image or head-local frame. A still
 * hand therefore remains still while the phone turns. A short dead zone removes landmark jitter;
 * an isolated impossible jump is held for one frame and only accepted when the next frame agrees.
 */
class AngularAimFilter(
    private val minCutoffHz: Float = 2.0f,
    private val beta: Float = 1.6f,
    private val derivativeCutoffHz: Float = 2.2f,
    private val speedFloorDegreesPerSecond: Float = 3f,
    private val deadZoneDegrees: Float = 0.14f,
    private val outlierJumpDegrees: Float = 36f,
    private val releaseZoneMs: Long = 32L
) {
    private var primed = false
    private var lastTimeMs = 0L
    private var yaw = 0f
    private var pitch = 0f
    private var yawVelocity = 0f
    private var pitchVelocity = 0f
    private var yawDerivative = 0f
    private var pitchDerivative = 0f
    private var restYaw = 0f
    private var restPitch = 0f
    private var restingSinceMs = 0L
    private var pendingOutlier: WorldAim? = null

    fun reset() {
        primed = false
        lastTimeMs = 0L
        yawVelocity = 0f
        pitchVelocity = 0f
        yawDerivative = 0f
        pitchDerivative = 0f
        pendingOutlier = null
    }

    fun filter(raw: WorldAim, timeMs: Long, confidence: Float = 1f): WorldAim {
        if (!raw.yaw.isFinite() || !raw.pitch.isFinite() || confidence < 0.40f) {
            return if (primed) WorldAim(yaw, pitch) else raw
        }
        if (!primed || timeMs <= lastTimeMs) {
            primed = true
            lastTimeMs = timeMs
            yaw = normalize(raw.yaw)
            pitch = raw.pitch.coerceIn(-88f, 88f)
            restYaw = yaw
            restPitch = pitch
            restingSinceMs = timeMs
            return WorldAim(yaw, pitch)
        }

        val dt = ((timeMs - lastTimeMs).coerceIn(1L, 80L)) / 1000f
        lastTimeMs = timeMs
        val dy = shortest(raw.yaw - yaw)
        val dp = raw.pitch - pitch
        val jump = sqrt(dy * dy + dp * dp)

        if (jump > outlierJumpDegrees) {
            val previous = pendingOutlier
            pendingOutlier = raw
            if (previous == null ||
                abs(shortest(raw.yaw - previous.yaw)) > outlierJumpDegrees * 0.45f ||
                abs(raw.pitch - previous.pitch) > outlierJumpDegrees * 0.45f
            ) {
                return WorldAim(yaw, pitch)
            }
        } else {
            pendingOutlier = null
        }

        val rawYawSpeed = dy / dt
        val rawPitchSpeed = dp / dt
        yawDerivative += alpha(derivativeCutoffHz, dt) * (rawYawSpeed - yawDerivative)
        pitchDerivative += alpha(derivativeCutoffHz, dt) * (rawPitchSpeed - pitchDerivative)
        val yawCutoff = minCutoffHz + beta * (abs(yawDerivative) - speedFloorDegreesPerSecond).coerceAtLeast(0f)
        val pitchCutoff = minCutoffHz + beta * (abs(pitchDerivative) - speedFloorDegreesPerSecond).coerceAtLeast(0f)
        val nextYaw = yaw + alpha(yawCutoff, dt) * dy
        val nextPitch = pitch + alpha(pitchCutoff, dt) * dp

        val fromRestYaw = shortest(nextYaw - restYaw)
        val fromRestPitch = nextPitch - restPitch
        val restDistance = sqrt(fromRestYaw * fromRestYaw + fromRestPitch * fromRestPitch)
        if (restDistance < deadZoneDegrees) {
            // Soft dead zone: sub-threshold motion contributes only its squared share.
            val share = (restDistance / deadZoneDegrees).coerceIn(0f, 1f)
            val weight = share * share
            yaw = normalize(yaw + shortest(nextYaw - yaw) * weight)
            pitch += (nextPitch - pitch) * weight
            if (timeMs - restingSinceMs >= releaseZoneMs && restDistance < deadZoneDegrees * 0.5f) {
                restYaw = yaw
                restPitch = pitch
                restingSinceMs = timeMs
            }
        } else {
            yaw = normalize(nextYaw)
            pitch = nextPitch.coerceIn(-88f, 88f)
            restYaw = yaw
            restPitch = pitch
            restingSinceMs = timeMs
        }

        yawVelocity = yawDerivative
        pitchVelocity = pitchDerivative
        return WorldAim(yaw, pitch)
    }

    fun velocity(): WorldAim = WorldAim(yawVelocity, pitchVelocity)

    private fun alpha(cutoffHz: Float, dt: Float): Float {
        val tau = 1f / (2f * Math.PI.toFloat() * cutoffHz.coerceAtLeast(0.01f))
        return 1f / (1f + tau / dt.coerceAtLeast(0.001f))
    }

    private fun normalize(value: Float): Float {
        var angle = value
        while (angle > 180f) angle -= 360f
        while (angle < -180f) angle += 360f
        return angle
    }

    private fun shortest(value: Float): Float = normalize(value)
}
