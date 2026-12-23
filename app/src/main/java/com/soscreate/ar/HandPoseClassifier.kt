package com.soscreate.ar

import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Orientation-tolerant hand-pose classifier.
 *
 * The primary input is MediaPipe world landmarks (3D); image landmarks are used
 * only for the directional distinction of a thumbs-up pose. Distances are
 * normalized by palm width so the same thresholds work at different camera ranges.
 */
object HandPoseClassifier {

    fun classify(
        worldPoints: List<HandPoint>,
        imagePoints: List<HandPoint> = worldPoints
    ): String? {
        if (worldPoints.size < 21 || imagePoints.size < 21) return null

        val palmWidth = distance(worldPoints[5], worldPoints[17])
        if (!palmWidth.isFinite() || palmWidth < 0.0001f) return null

        val fingers = listOf(
            fingerExtended(worldPoints, 5, 6, 8),
            fingerExtended(worldPoints, 9, 10, 12),
            fingerExtended(worldPoints, 13, 14, 16),
            fingerExtended(worldPoints, 17, 18, 20)
        )
        if (fingers.any { it == null }) return null

        val index = fingers[0] == true
        val middle = fingers[1] == true
        val ring = fingers[2] == true
        val little = fingers[3] == true
        val allCurled = fingers.all { it == false }

        val thumbSpan = distance(worldPoints[2], worldPoints[4])
        val thumbExtended = thumbSpan / palmWidth >= THUMB_EXTENSION_RATIO
        val thumbOpenGap = distance(worldPoints[4], worldPoints[5]) / palmWidth >= THUMB_GAP_RATIO

        if (allCurled && thumbExtended && isThumbPointingUp(imagePoints, palmWidth)) {
            return "Thumb_Up"
        }
        if (index && middle && !ring && !little) {
            val spread = distance(worldPoints[8], worldPoints[12]) / palmWidth
            if (spread >= V_FINGER_SPREAD_RATIO) return "Victory"
        }
        if (index && !middle && !ring && !little) return "Pointing_Up"
        if (fingers.all { it == true } && thumbExtended && thumbOpenGap) return "Open_Palm"
        if (allCurled) return "Closed_Fist"

        return null
    }

    private fun fingerExtended(
        points: List<HandPoint>,
        mcp: Int,
        pip: Int,
        tip: Int
    ): Boolean? {
        val bend = angle(points[mcp], points[pip], points[tip])
        val proximal = distance(points[mcp], points[pip])
        val distal = distance(points[pip], points[tip])
        val pathLength = proximal + distal
        if (!bend.isFinite() || proximal < MIN_BONE_LENGTH || distal < MIN_BONE_LENGTH) {
            return null
        }

        val straightness = distance(points[mcp], points[tip]) / pathLength.coerceAtLeast(0.0001f)
        return when {
            bend >= EXTENDED_ANGLE_DEGREES && straightness >= EXTENDED_STRAIGHTNESS -> true
            bend <= CURLED_ANGLE_DEGREES || straightness <= CURLED_STRAIGHTNESS -> false
            else -> null
        }
    }

    private fun isThumbPointingUp(
        imagePoints: List<HandPoint>,
        worldPalmWidth: Float
    ): Boolean {
        val base = imagePoints[2]
        val tip = imagePoints[4]
        val dx = kotlin.math.abs(tip.x - base.x)
        val dy = base.y - tip.y
        val imagePalmWidth = distance(imagePoints[5], imagePoints[17])
            .coerceAtLeast(worldPalmWidth * 0.35f)
        return dy >= imagePalmWidth * THUMB_UP_MIN_RISE &&
            dy > dx * THUMB_UP_DIRECTION_RATIO
    }

    private fun angle(a: HandPoint, vertex: HandPoint, c: HandPoint): Float {
        val ax = a.x - vertex.x
        val ay = a.y - vertex.y
        val az = a.z - vertex.z
        val cx = c.x - vertex.x
        val cy = c.y - vertex.y
        val cz = c.z - vertex.z
        val aLength = sqrt(ax * ax + ay * ay + az * az)
        val cLength = sqrt(cx * cx + cy * cy + cz * cz)
        val denominator = (aLength * cLength).coerceAtLeast(0.000001f)
        val cosine = ((ax * cx + ay * cy + az * cz) / denominator).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cosine).toDouble()).toFloat()
    }

    private fun distance(a: HandPoint, b: HandPoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private const val EXTENDED_ANGLE_DEGREES = 150f
    private const val CURLED_ANGLE_DEGREES = 138f
    private const val EXTENDED_STRAIGHTNESS = 0.88f
    private const val CURLED_STRAIGHTNESS = 0.82f
    private const val MIN_BONE_LENGTH = 0.0005f
    private const val THUMB_EXTENSION_RATIO = 0.48f
    private const val THUMB_GAP_RATIO = 0.22f
    private const val THUMB_UP_MIN_RISE = 0.42f
    private const val THUMB_UP_DIRECTION_RATIO = 0.72f
    private const val V_FINGER_SPREAD_RATIO = 0.24f
}
