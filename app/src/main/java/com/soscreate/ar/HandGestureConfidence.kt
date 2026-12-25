package com.soscreate.ar

import kotlin.math.abs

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
        val confidence = prediction?.confidence
        val valid = prediction != null &&
            prediction.name.isNotBlank() &&
            confidence != null &&
            confidence.isFinite() &&
            confidence >= 0.35f

        if (!valid) {
            emptyStreak++
            samples.addLast(Sample("", 0f))
            while (samples.size > capacity) samples.removeFirst()

            if (emptyStreak >= emptyFramesToRelease) {
                // Do not let votes from a gesture that has already disappeared
                // resurrect it when the same label briefly reappears.
                stable = ""
                samples.clear()
            }
            return stable
        }

        emptyStreak = 0
        samples.addLast(
            Sample(prediction!!.name, confidence!!.coerceIn(0f, 1f))
        )
        while (samples.size > capacity) samples.removeFirst()

        val newest = samples.lastOrNull()
        // A single frame may replace the current pose only when confidence is exceptionally high.
        if (newest != null && newest.name.isNotBlank() &&
            newest.name != stable && newest.weight >= strongThreshold
        ) {
            stable = newest.name
            return stable
        }

        val weights = LinkedHashMap<String, Float>()
        samples.forEach { sample ->
            if (sample.name.isNotBlank()) {
                weights[sample.name] = (weights[sample.name] ?: 0f) + sample.weight
            }
        }
        val bestWeight = weights.values.maxOrNull() ?: return stable
        val tiedBest = weights.filterValues { abs(it - bestWeight) <= 0.0001f }.keys
        // Equal evidence is not a reason to randomly change the displayed pose.
        if (tiedBest.size != 1) return stable

        val bestName = tiedBest.first()
        if (bestName == stable) return stable
        val currentWeight = weights[stable] ?: 0f
        if (bestWeight >= minSwitchWeight && bestWeight >= currentWeight + 0.55f) {
            stable = bestName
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
