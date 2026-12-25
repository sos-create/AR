package com.soscreate.ar

/**
 * Resolves the two independent pose sources.
 *
 * The geometric classifier is intentionally preferred for rotation-tolerant poses and the
 * app-specific Middle_Ring_Click pose. Its thumb classifier, however, only measures extension
 * from the fist; it cannot reliably distinguish an upward from a downward thumb. In that one
 * ambiguous case, a confident trained MediaPipe Thumb_Down label must win.
 */
object GesturePredictionResolver {
    fun choose(
        landmarkPrediction: GesturePrediction?,
        mediaPipePrediction: GesturePrediction?
    ): GesturePrediction? {
        if (mediaPipePrediction?.name == "Thumb_Down" &&
            mediaPipePrediction.confidence >= HandGestureLogic.MIN_GESTURE_CONFIDENCE
        ) {
            return mediaPipePrediction
        }

        if (landmarkPrediction != null && landmarkPrediction.confidence >= 0.50f) {
            return landmarkPrediction
        }

        return mediaPipePrediction ?: landmarkPrediction
    }
}

/**
 * Hysteresis gate for a pose-driven continuous action.
 *
 * A target pose must be seen for several consecutive processed frames before activation.
 * A short ambiguous frame does not break an active pose, while a clearly incompatible pose
 * (for example Open_Palm when scrolling with a fist) releases immediately.
 */
class PoseActivationGate(
    private val targetGesture: String,
    private val enterFramesRequired: Int = 2,
    private val releaseFramesRequired: Int = 2,
    private val immediateReleaseGestures: Set<String> = emptySet(),
    private val minConfidence: Float = 0.68f
) {
    private var enterFrames = 0
    private var releaseFrames = 0
    private var active = false

    init {
        require(targetGesture.isNotBlank())
        require(enterFramesRequired >= 1)
        require(releaseFramesRequired >= 1)
        require(minConfidence in 0f..1f)
    }

    fun update(prediction: GesturePrediction?, handPresent: Boolean = true): Boolean {
        if (!handPresent) {
            reset()
            return false
        }

        val name = prediction?.name.orEmpty()
        val confidence = prediction?.confidence ?: 0f
        val valid = confidence.isFinite() && confidence >= minConfidence

        if (name == targetGesture && valid) {
            enterFrames++
            releaseFrames = 0
            if (enterFrames >= enterFramesRequired) {
                active = true
                enterFrames = 0
            }
            return active
        }

        enterFrames = 0
        if (valid && name in immediateReleaseGestures) {
            active = false
            releaseFrames = 0
            return false
        }

        if (active) {
            releaseFrames++
            if (releaseFrames >= releaseFramesRequired) {
                active = false
                releaseFrames = 0
            }
        } else {
            releaseFrames = 0
        }

        return active
    }

    fun reset() {
        enterFrames = 0
        releaseFrames = 0
        active = false
    }

    fun isActive(): Boolean = active
}
