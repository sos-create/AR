package com.soscreate.ar

/**
 * Quick menu: hold an open palm with the anatomical right hand. This is intentionally
 * separate from Pointing_Click, so extending the thumb in any direction can remain a click.
 */
object QuickMenuGesture {
    private const val MIN_OPEN_PALM_CONFIDENCE = 0.74f

    fun isAnatomicalRightHand(mediaPipeLabel: String, unmirroredBackCamera: Boolean = true): Boolean {
        // MediaPipe handedness labels assume a mirrored selfie image. The rear camera
        // is not mirrored, so swap Left/Right to recover anatomical handedness.
        return if (unmirroredBackCamera) mediaPipeLabel == "Left" else mediaPipeLabel == "Right"
    }

    fun isAnatomicalLeftHand(mediaPipeLabel: String, unmirroredBackCamera: Boolean = true): Boolean {
        // MediaPipe labels assume a mirrored selfie camera. On our rear camera they are swapped.
        return if (unmirroredBackCamera) mediaPipeLabel == "Right" else mediaPipeLabel == "Left"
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

        val prediction = HandPoseClassifier.classifyWithConfidence(worldPoints, points)
            ?: HandPoseClassifier.classifyWithConfidence(points, points)
        return prediction?.name == "Open_Palm" &&
            prediction.confidence >= MIN_OPEN_PALM_CONFIDENCE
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
