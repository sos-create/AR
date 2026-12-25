package com.soscreate.ar

import kotlin.math.hypot

data class HandPointerCandidate(
    val wristX: Float,
    val wristY: Float,
    val preferred: Boolean,
    val confidence: Float
)

data class HandPointerSelection(val index: Int, val switched: Boolean)

/** Tracks pointer identity by wrist position rather than unstable Left/Right labels. */
class HandPointerSelector(
    private val maximumContinuityDistance: Float = 0.38f
) {
    private var lastWrist: Pair<Float, Float>? = null

    fun select(candidates: List<HandPointerCandidate>): HandPointerSelection? {
        if (candidates.isEmpty()) return null
        val previous = lastWrist
        if (previous != null) {
            val nearest = candidates.indices
                .filter { candidates[it].wristX.isFinite() && candidates[it].wristY.isFinite() }
                .minByOrNull { index ->
                    hypot(candidates[index].wristX - previous.first, candidates[index].wristY - previous.second)
                }
            if (nearest != null) {
                val candidate = candidates[nearest]
                val distance = hypot(candidate.wristX - previous.first, candidate.wristY - previous.second)
                if (distance <= maximumContinuityDistance) {
                    lastWrist = candidate.wristX to candidate.wristY
                    return HandPointerSelection(nearest, switched = false)
                }
            }
        }

        val valid = candidates.indices.filter {
            candidates[it].wristX.isFinite() && candidates[it].wristY.isFinite()
        }
        if (valid.isEmpty()) return null
        val preferred = valid.filter { candidates[it].preferred }
        val pool = preferred.ifEmpty { valid }
        val selected = pool.maxByOrNull { candidates[it].confidence.coerceIn(0f, 1f) } ?: return null
        lastWrist = candidates[selected].wristX to candidates[selected].wristY
        return HandPointerSelection(selected, switched = previous != null)
    }

    fun reset() { lastWrist = null }
}
