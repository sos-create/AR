package com.soscreate.ar

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Gesture: three lower fingers curled, index pointing up and thumb stretched
 * approximately horizontally. The caller must pass a hand already matched to
 * the calibrated owner profile.
 */
object QuickMenuGesture {
    fun isAnatomicalRightHand(mediaPipeLabel: String, unmirroredBackCamera: Boolean = true): Boolean {
        // MediaPipe handedness labels assume a mirrored selfie image. The rear camera
        // is not mirrored, so swap Left/Right to recover anatomical handedness.
        return if (unmirroredBackCamera) mediaPipeLabel == "Left" else mediaPipeLabel == "Right"
    }

    fun matchesRightHandPose(
        mediaPipeLabel: String,
        points: List<HandPoint>,
        unmirroredBackCamera: Boolean = true
    ): Boolean {
        if (!isAnatomicalRightHand(mediaPipeLabel, unmirroredBackCamera) || points.size < 21) {
            return false
        }

        val wrist = points[0]
        val palmWidth = distance(points[5], points[17]).coerceAtLeast(0.025f)

        val indexExtended = angle(points[5], points[6], points[8]) >= 150f &&
            points[8].y < points[6].y - 0.025f &&
            points[8].y < wrist.y - 0.12f &&
            abs(points[8].x - points[6].x) <= abs(points[8].y - points[6].y) * 0.65f

        val middleCurled = isCurled(points, 9, 10, 12, palmWidth)
        val ringCurled = isCurled(points, 13, 14, 16, palmWidth)
        val littleCurled = isCurled(points, 17, 18, 20, palmWidth)

        val thumbDx = points[4].x - points[2].x
        val thumbDy = points[4].y - points[2].y
        val thumbHorizontal = abs(thumbDx) >= palmWidth * 0.52f &&
            abs(thumbDy) <= abs(thumbDx) * 0.52f

        return indexExtended && middleCurled && ringCurled &&
            littleCurled && thumbHorizontal
    }

    private fun isCurled(
        points: List<HandPoint>,
        mcp: Int,
        pip: Int,
        tip: Int,
        palmWidth: Float
    ): Boolean {
        val bendAngle = angle(points[mcp], points[pip], points[tip])
        val tipNearPalm = distance(points[tip], points[mcp]) <
            distance(points[pip], points[mcp]) * 1.12f
        return bendAngle <= 145f || tipNearPalm ||
            distance(points[tip], points[mcp]) < palmWidth * 0.48f
    }

    private fun angle(a: HandPoint, vertex: HandPoint, c: HandPoint): Float {
        val ax = a.x - vertex.x
        val ay = a.y - vertex.y
        val cx = c.x - vertex.x
        val cy = c.y - vertex.y
        val denominator = (sqrt(ax * ax + ay * ay) * sqrt(cx * cx + cy * cy))
            .coerceAtLeast(0.000001f)
        val cosine = ((ax * cx + ay * cy) / denominator).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cosine).toDouble()).toFloat()
    }

    private fun distance(a: HandPoint, b: HandPoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }
}

/** Emits one event after the pose is continuously held for three seconds. */
class QuickMenuHoldDetector(
    private val holdDurationMs: Long = 3_000L,
    private val trackingGraceMs: Long = 180L
) {
    private var poseStartedAt: Long? = null
    private var poseLostAt: Long? = null
    private var hasTriggered = false

    fun update(poseVisible: Boolean, nowMs: Long): Boolean {
        if (poseVisible) {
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
