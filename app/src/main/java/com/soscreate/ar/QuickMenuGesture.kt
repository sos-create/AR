package com.soscreate.ar

import kotlin.math.abs
import kotlin.math.sqrt

/** Palm-pinch menu: palm faces the phone camera while thumb and index are pinched. */
object QuickMenuGesture {
    fun isAnatomicalRightHand(mediaPipeLabel: String, unmirroredBackCamera: Boolean = true): Boolean =
        if (unmirroredBackCamera) mediaPipeLabel == "Left" else mediaPipeLabel == "Right"

    fun isAnatomicalLeftHand(mediaPipeLabel: String, unmirroredBackCamera: Boolean = true): Boolean =
        if (unmirroredBackCamera) mediaPipeLabel == "Right" else mediaPipeLabel == "Left"

    fun isPalmFacingCamera(points: List<HandPoint>, minimumFacing: Float = 0.48f): Boolean {
        if (points.size < 21) return false
        val wrist = points[0]
        val indexBase = points[5]
        val littleBase = points[17]
        val ux = indexBase.x - wrist.x
        val uy = indexBase.y - wrist.y
        val uz = indexBase.z - wrist.z
        val vx = littleBase.x - wrist.x
        val vy = littleBase.y - wrist.y
        val vz = littleBase.z - wrist.z
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        val length = sqrt(nx * nx + ny * ny + nz * nz)
        if (!length.isFinite() || length < 0.00001f) return false
        return abs(nz / length) >= minimumFacing
    }
}

/** Emits one menu event after a continuous palm-facing pinch. */
class QuickMenuHoldDetector(
    private val holdDurationMs: Long = 900L,
    private val trackingGraceMs: Long = 120L
) {
    private var poseStartedAt: Long? = null
    private var poseLostAt: Long? = null
    private var hasTriggered = false

    fun update(palmPinchVisible: Boolean, nowMs: Long): Boolean {
        if (palmPinchVisible) {
            poseLostAt = null
            if (poseStartedAt == null) poseStartedAt = nowMs
            if (!hasTriggered && nowMs - (poseStartedAt ?: nowMs) >= holdDurationMs) {
                hasTriggered = true
                return true
            }
            return false
        }
        if (poseStartedAt != null) {
            if (poseLostAt == null) poseLostAt = nowMs
            if (nowMs - (poseLostAt ?: nowMs) > trackingGraceMs) reset()
        }
        return false
    }

    fun progress(nowMs: Long): Float {
        val start = poseStartedAt ?: return 0f
        return ((nowMs - start).toFloat() / holdDurationMs).coerceIn(0f, 1f)
    }

    fun reset() {
        poseStartedAt = null
        poseLostAt = null
        hasTriggered = false
    }
}

/** Hysteresis for a model-reported hand pose such as a palm grab. */
class StablePoseLatch(
    private val enterFramesRequired: Int = 2,
    private val releaseFramesRequired: Int = 2
) {
    private var enterFrames = 0
    private var releaseFrames = 0
    private var active = false

    fun update(rawActive: Boolean, handPresent: Boolean = true): Boolean {
        if (!handPresent) { reset(); return false }
        if (rawActive) {
            releaseFrames = 0
            if (!active && ++enterFrames >= enterFramesRequired) {
                active = true
                enterFrames = 0
            }
        } else {
            enterFrames = 0
            if (active && ++releaseFrames >= releaseFramesRequired) {
                active = false
                releaseFrames = 0
            }
        }
        return active
    }

    fun reset() {
        enterFrames = 0
        releaseFrames = 0
        active = false
    }
}
