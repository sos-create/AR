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

    fun average(samples: List<FloatArray>): FloatArray? {
        if (samples.isEmpty()) return null
        val size = samples.first().size
        if (size == 0 || samples.any { it.size != size }) return null
        return FloatArray(size) { index ->
            samples.sumOf { it[index].toDouble() }.div(samples.size).toFloat()
        }
    }

    /** Mean relative bone-length error. Lower is a closer match. */
    fun difference(reference: FloatArray, candidate: FloatArray): Float {
        if (reference.isEmpty() || reference.size != candidate.size) return Float.POSITIVE_INFINITY
        var total = 0f
        for (i in reference.indices) {
            val denominator = reference[i].coerceAtLeast(0.025f)
            total += kotlin.math.abs(reference[i] - candidate[i]) / denominator
        }
        return total / reference.size
    }

    fun matches(reference: FloatArray, candidate: FloatArray, maxDifference: Float = 0.20f): Boolean =
        difference(reference, candidate) <= maxDifference

    private fun distance(a: HandVectorPoint, b: HandVectorPoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}


/**
 * Selects only hands that match a saved owner profile. At most one hand per
 * MediaPipe handedness label is returned: the closest profile match wins.
 * This is a convenience identity filter, not a biometric security boundary.
 */
object OwnerHandSelection {
    fun matchingIndices(
        handednessLabels: List<String>,
        candidateFingerprints: List<FloatArray?>,
        ownerProfiles: Map<String, FloatArray?>,
        maximumDifference: Float = 0.12f
    ): List<Int> {
        require(maximumDifference > 0f)
        val selected = mutableListOf<Int>()
        ownerProfiles.forEach { (side, reference) ->
            if (reference == null) return@forEach
            val best = candidateFingerprints.indices
                .filter { index ->
                    handednessLabels.getOrNull(index) == side &&
                        candidateFingerprints.getOrNull(index) != null
                }
                .map { index ->
                    index to HandOwnerFingerprint.difference(reference, candidateFingerprints[index]!!)
                }
                .filter { it.second.isFinite() && it.second <= maximumDifference }
                .minByOrNull { it.second }
            if (best != null) selected += best.first
        }
        return selected.distinct().sorted()
    }
}
