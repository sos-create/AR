package com.soscreate.ar

import kotlin.math.sqrt

data class HandVectorPoint(val x: Float, val y: Float, val z: Float)

/**
 * Soft owner-hand matching from MediaPipe world landmarks.
 * This is a convenience filter, not an authentication/biometric security boundary.
 */
object HandOwnerFingerprint {
    private val landmarkPairs = arrayOf(
        0 to 5, 0 to 9, 0 to 13, 0 to 17,
        1 to 2, 2 to 3, 3 to 4,
        5 to 6, 6 to 7, 7 to 8,
        9 to 10, 10 to 11, 11 to 12,
        13 to 14, 14 to 15, 15 to 16,
        17 to 18, 18 to 19, 19 to 20
    )

    fun create(points: List<HandVectorPoint>): FloatArray? {
        if (points.size < 21) return null
        val palmWidth = distance(points[5], points[17])
        if (!palmWidth.isFinite() || palmWidth < 0.001f) return null

        return FloatArray(landmarkPairs.size) { index ->
            val (a, b) = landmarkPairs[index]
            distance(points[a], points[b]) / palmWidth
        }.takeIf { values -> values.all { it.isFinite() && it > 0f } }
    }

    /**
     * Robust per-feature trimmed mean. MediaPipe occasionally produces one-frame
     * landmark jumps during calibration; trimming the highest and lowest 15% keeps
     * those outliers from shifting the saved owner profile.
     */
    fun average(samples: List<FloatArray>): FloatArray? {
        val featureCount = samples.firstOrNull()?.size ?: return null
        if (featureCount == 0) return null

        val validSamples = samples.filter { sample ->
            sample.size == featureCount && sample.all { it.isFinite() && it > 0f }
        }
        if (validSamples.isEmpty()) return null

        return FloatArray(featureCount) { feature ->
            val ordered = validSamples.map { it[feature] }.sorted()
            val trimCount = if (ordered.size >= 8) (ordered.size * 0.15f).toInt() else 0
            ordered.subList(trimCount, ordered.size - trimCount).average().toFloat()
        }
    }

    /**
     * Robust shape difference. A few world-landmark distances can be distorted by
     * occlusion or wrist rotation. Ignore the largest 25% of feature errors instead
     * of allowing a handful of bad landmarks to reject the whole hand.
     */
    fun difference(reference: FloatArray, candidate: FloatArray): Float {
        if (reference.isEmpty() || reference.size != candidate.size) return Float.POSITIVE_INFINITY
        val errors = FloatArray(reference.size)
        for (i in reference.indices) {
            val expected = reference[i]
            val actual = candidate[i]
            if (!expected.isFinite() || expected <= 0f || !actual.isFinite() || actual <= 0f) {
                return Float.POSITIVE_INFINITY
            }
            val denominator = expected.coerceAtLeast(0.025f)
            errors[i] = kotlin.math.abs(expected - actual) / denominator
        }
        errors.sort()
        val keepCount = (errors.size * 0.75f).toInt().coerceAtLeast(1)
        var total = 0.0
        for (i in 0 until keepCount) total += errors[i].toDouble()
        return (total / keepCount).toFloat()
    }

    fun matches(reference: FloatArray, candidate: FloatArray, maxDifference: Float = 0.28f): Boolean =
        difference(reference, candidate) <= maxDifference

    private fun distance(a: HandVectorPoint, b: HandVectorPoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}


/**
 * Selects only hands that best match a saved owner profile. When two detections
 * have similar shape scores, wrist continuity keeps the already selected hand
 * instead of dropping all input. This is not biometric authentication.
 */
object OwnerHandSelection {
    fun matchingIndices(
        handednessLabels: List<String>,
        candidateFingerprints: List<FloatArray?>,
        ownerProfiles: Map<String, FloatArray?>,
        maximumDifference: Float = 0.28f,
        minimumSeparation: Float = 0.025f,
        candidateWristPositions: List<Pair<Float, Float>?> = emptyList(),
        previousWristBySide: Map<String, Pair<Float, Float>> = emptyMap()
    ): List<Int> {
        require(maximumDifference > 0f && maximumDifference.isFinite())
        require(minimumSeparation >= 0f && minimumSeparation.isFinite())

        val selected = mutableListOf<Int>()
        ownerProfiles.forEach { (side, reference) ->
            if (reference == null) return@forEach
            val ranked = candidateFingerprints.indices
                .filter { index ->
                    handednessLabels.getOrNull(index) == side &&
                        candidateFingerprints.getOrNull(index) != null
                }
                .map { index ->
                    index to HandOwnerFingerprint.difference(reference, candidateFingerprints[index]!!)
                }
                .filter { it.second.isFinite() && it.second <= maximumDifference }
                .sortedWith(compareBy<Pair<Int, Float>> { it.second }.thenBy { it.first } )

            val best = ranked.firstOrNull() ?: return@forEach
            val runnerUp = ranked.getOrNull(1)
            val chosen = if (runnerUp != null &&
                runnerUp.second - best.second < minimumSeparation
            ) {
                val previous = previousWristBySide[side]
                val nearestPrevious = previous?.let { wrist ->
                    ranked.mapNotNull { (index, _) ->
                        val candidateWrist = candidateWristPositions.getOrNull(index)
                            ?: return@mapNotNull null
                        val dx = candidateWrist.first - wrist.first
                        val dy = candidateWrist.second - wrist.second
                        index to sqrt(dx * dx + dy * dy)
                    }.minByOrNull { it.second }
                }
                // Follow the same physical hand when two candidates score similarly.
                nearestPrevious?.takeIf { it.second <= 0.40f }?.first ?: best.first
            } else {
                best.first
            }
            selected += chosen
        }
        return selected.distinct().sorted()
    }
}
