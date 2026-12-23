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
        unmirroredBackCamera: Boolean = true,
        worldPoints: List<HandPoint> = points
    ): Boolean {
        if (!isAnatomicalRightHand(mediaPipeLabel, unmirroredBackCamera) ||
            points.size < 21 || worldPoints.size < 21
        ) return false

        // Reuse the same 3D finger classifier as the normal gesture controller.
        if (HandPoseClassifier.classify(worldPoints, points) != "Pointing_Up") return false

        // In the quick-menu pose, the thumb is extended roughly along the palm-width
        // axis. The dot-product test is rotation invariant, unlike image-space dx/dy.
        val palmX = worldPoints[17].x - worldPoints[5].x
        val palmY = worldPoints[17].y - worldPoints[5].y
        val palmZ = worldPoints[17].z - worldPoints[5].z
        val thumbX = worldPoints[4].x - worldPoints[2].x
        val thumbY = worldPoints[4].y - worldPoints[2].y
        val thumbZ = worldPoints[4].z - worldPoints[2].z
        val palmLength = length(palmX, palmY, palmZ).coerceAtLeast(0.0001f)
        val thumbLength = length(thumbX, thumbY, thumbZ)
        val parallel = kotlin.math.abs(
            (palmX * thumbX + palmY * thumbY + palmZ * thumbZ) /
                (palmLength * thumbLength.coerceAtLeast(0.0001f))
        )
        return thumbLength / palmLength >= 0.45f && parallel >= 0.62f
    }

    private fun length(x: Float, y: Float, z: Float): Float =
        sqrt(x * x + y * y + z * z)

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
