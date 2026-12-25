package com.soscreate.ar

import kotlin.math.sqrt

data class HandVectorPoint(val x: Float, val y: Float, val z: Float)

/**
 * Shape descriptor used only to acquire the owner's hand. Once acquired, the hand
 * is followed temporally by wrist continuity, as in model-based VR hand tracking.
 * It is not biometric authentication.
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
        if (points.take(21).any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() }) return null

        val palmWidth = distance(points[5], points[17])
        if (!palmWidth.isFinite() || palmWidth < 0.001f) return null

        return FloatArray(landmarkPairs.size) { index ->
            val (a, b) = landmarkPairs[index]
            val ratio = distance(points[a], points[b]) / palmWidth
            if (ratio.isFinite()) ratio.coerceAtLeast(0.003f) else Float.NaN
        }.takeIf { values -> values.all { it.isFinite() } }
    }

    /**
     * Robust per-feature trimmed mean. One-frame landmark jumps do not shift the
     * saved profile, and partially occluded / coincident landmarks are tolerated.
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
     * Robust shape difference. Up to 25% of distorted bone/palm measurements are
     * ignored so a temporarily occluded finger cannot reject the whole hand.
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
            errors[i] = kotlin.math.abs(expected - actual) / expected.coerceAtLeast(0.025f)
        }
        errors.sort()
        val keepCount = (errors.size * 0.75f).toInt().coerceAtLeast(1)
        var total = 0.0
        for (i in 0 until keepCount) total += errors[i].toDouble()
        return (total / keepCount).toFloat()
    }

    fun matches(reference: FloatArray, candidate: FloatArray, maxDifference: Float = 0.45f): Boolean =
        difference(reference, candidate) <= maxDifference

    private fun distance(a: HandVectorPoint, b: HandVectorPoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}


/**
 * First frame: acquire the best profile match.
 * Following frames: keep the same physical hand using nearest-wrist association.
 * A short tracking miss does not erase the last wrist immediately; callers expire
 * continuity after a brief grace window and then reacquire against the saved profile.
 */
object OwnerHandSelection {
    /**
     * A saved owner profile is an optional preference, never a prerequisite for hand tracking.
     * If no profile exists, accept every detected hand. If profiles exist, prefer matching
     * hands, keep hands whose side has no profile, and fall back to all hands when every
     * configured profile fails to match (for example after a camera/hand-position change).
     */
    fun selectIndices(
        handednessLabels: List<String>,
        candidateFingerprints: List<FloatArray?>,
        ownerProfiles: Map<String, FloatArray?>,
        maximumDifference: Float = 0.45f,
        candidateWristPositions: List<Pair<Float, Float>?> = emptyList(),
        previousWristBySide: Map<String, Pair<Float, Float>> = emptyMap(),
        continuityRadius: Float = 0.36f
    ): List<Int> {
        val allIndices = handednessLabels.indices.toList()
        val configuredSides = ownerProfiles.filterValues { it != null && it.isNotEmpty() }.keys
        if (configuredSides.isEmpty()) return allIndices

        val matched = matchingIndices(
            handednessLabels = handednessLabels,
            candidateFingerprints = candidateFingerprints,
            ownerProfiles = ownerProfiles,
            maximumDifference = maximumDifference,
            candidateWristPositions = candidateWristPositions,
            previousWristBySide = previousWristBySide,
            continuityRadius = continuityRadius
        )
        if (matched.isEmpty()) return allIndices

        val unprofiled = allIndices.filter { index ->
            handednessLabels.getOrNull(index).orEmpty() !in configuredSides
        }
        return (matched + unprofiled).distinct().sorted()
    }

    fun matchingIndices(
        handednessLabels: List<String>,
        candidateFingerprints: List<FloatArray?>,
        ownerProfiles: Map<String, FloatArray?>,
        maximumDifference: Float = 0.45f,
        candidateWristPositions: List<Pair<Float, Float>?> = emptyList(),
        previousWristBySide: Map<String, Pair<Float, Float>> = emptyMap(),
        continuityRadius: Float = 0.36f
    ): List<Int> {
        require(maximumDifference > 0f && maximumDifference.isFinite())
        require(continuityRadius > 0f && continuityRadius.isFinite())

        val selected = mutableListOf<Int>()
        ownerProfiles.forEach { (side, reference) ->
            if (reference == null || reference.isEmpty()) return@forEach

            val sideCandidates = handednessLabels.indices.filter { index ->
                handednessLabels[index] == side &&
                    candidateWristPositions.getOrNull(index)?.let { wrist ->
                        wrist.first.isFinite() && wrist.second.isFinite()
                    } == true
            }
            if (sideCandidates.isEmpty()) return@forEach

            val previous = previousWristBySide[side]
            val continued = previous?.takeIf { it.first.isFinite() && it.second.isFinite() }?.let { wrist ->
                sideCandidates.map { index ->
                    val candidate = candidateWristPositions[index]!!
                    val dx = candidate.first - wrist.first
                    val dy = candidate.second - wrist.second
                    index to sqrt(dx * dx + dy * dy)
                }.minByOrNull { it.second }?.takeIf { it.second <= continuityRadius }
            }

            // Tracking continuity has priority over the per-frame shape score. A bent
            // finger, changed camera angle or one bad landmark must not switch hands.
            val chosen = continued?.first ?: run {
                sideCandidates.mapNotNull { index ->
                    val fingerprint = candidateFingerprints.getOrNull(index) ?: return@mapNotNull null
                    val score = HandOwnerFingerprint.difference(reference, fingerprint)
                    if (score.isFinite() && score <= maximumDifference) index to score else null
                }.minByOrNull { it.second }?.first
            }

            if (chosen != null) selected += chosen
        }
        return selected.distinct().sorted()
    }
}
