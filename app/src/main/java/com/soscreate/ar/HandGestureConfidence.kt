package com.soscreate.ar

import kotlin.math.max
import kotlin.math.min

data class GesturePrediction(val name: String, val confidence: Float)

/**
 * Confidence-weighted temporal voting for hand poses. One blurry/occluded frame cannot replace a
 * stable gesture; a strong new pose wins quickly, while weaker guesses must agree for longer.
 */
class HandGestureConfidence(
    private val capacity: Int = 7,
    private val minSwitchWeight: Float = 2.0f,
    private val strongThreshold: Float = 0.88f,
    private val emptyFramesToRelease: Int = 4
) {
    private data class Sample(val name: String, val weight: Float)
    private val samples = ArrayDeque<Sample>()
    private var stable = ""
    private var emptyStreak = 0

    init {
        require(capacity >= 3)
        require(minSwitchWeight > 0f)
        require(emptyFramesToRelease >= 2)
    }

    fun update(prediction: GesturePrediction?): String {
        if (prediction == null || prediction.name.isBlank() || prediction.confidence < 0.35f) {
            emptyStreak++
            samples.addLast(Sample("", 0f))
        } else {
            emptyStreak = 0
            samples.addLast(
                Sample(prediction.name, prediction.confidence.coerceIn(0f, 1f))
            )
        }
        while (samples.size > capacity) samples.removeFirst()

        if (emptyStreak >= emptyFramesToRelease) {
            stable = ""
            return stable
        }

        val newest = samples.lastOrNull()
        // A very clear new pose should not be held back by the accumulated weight of the old one.
        if (newest != null && newest.name.isNotBlank() &&
            newest.name != stable && newest.weight >= strongThreshold
        ) {
            stable = newest.name
            return stable
        }

        val weights = HashMap<String, Float>()
        samples.forEach { if (it.name.isNotBlank()) weights[it.name] = (weights[it.name] ?: 0f) + it.weight }
        val best = weights.maxByOrNull { it.value } ?: return stable
        val currentWeight = weights[stable] ?: 0f
        if (best.key == stable) return stable
        if (best.value >= minSwitchWeight && best.value >= currentWeight + 0.55f) {
            stable = best.key
        }
        return stable
    }

    fun reset() {
        samples.clear()
        stable = ""
        emptyStreak = 0
    }

    fun current(): String = stable
}
