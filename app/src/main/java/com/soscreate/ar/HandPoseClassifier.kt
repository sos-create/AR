package com.soscreate.ar

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Landmark fallback for the three hand poses used by the interface.
 * MediaPipe's gesture label is still used when the hand shape is ambiguous.
 */
object HandPoseClassifier {

    fun classify(points: List<HandPoint>): String? {
        if (points.size < 21) return null

        val index = isFingerExtended(points, 5, 6, 8)
        val middle = isFingerExtended(points, 9, 10, 12)
        val ring = isFingerExtended(points, 13, 14, 16)
        val little = isFingerExtended(points, 17, 18, 20)

        val fingers = listOf(index, middle, ring, little)
        if (fingers.any { it == null }) return null

        val indexUp = index == true
        val middleUp = middle == true
        val ringUp = ring == true
        val littleUp = little == true
        val allCurled = fingers.all { it == false }

        val indexPointsUp = points[8].y < points[6].y - 0.035f
        val middlePointsUp = points[12].y < points[10].y - 0.035f

        if (allCurled && isThumbPointingUp(points)) return "Thumb_Up"
        if (indexUp && middleUp && indexPointsUp && middlePointsUp && !ringUp && !littleUp) return "Victory"
        if (indexUp && indexPointsUp && !middleUp && !ringUp && !littleUp) return "Pointing_Up"
        if (allCurled) return "Closed_Fist"
        if (fingers.all { it == true }) return "Open_Palm"

        return null
    }

    private fun isFingerExtended(
        points: List<HandPoint>,
        mcp: Int,
        pip: Int,
        tip: Int
    ): Boolean? {
        val wrist = points[0]
        val base = points[mcp]
        val joint = points[pip]
        val fingertip = points[tip]

        val bend = angle(base, joint, fingertip)
        val pipReach = distance(wrist, joint)
        val tipReach = distance(wrist, fingertip)
        if (!bend.isFinite() || pipReach < 0.015f) return null

        return when {
            bend >= 150f && tipReach > pipReach * 1.12f -> true
            bend <= 135f || tipReach < pipReach * 1.08f -> false
            else -> null
        }
    }

    private fun isThumbPointingUp(points: List<HandPoint>): Boolean {
        val wrist = points[0]
        val thumbBase = points[2]
        val thumbTip = points[4]
        val dx = abs(thumbTip.x - thumbBase.x)
        val dy = thumbBase.y - thumbTip.y
        return dy >= 0.075f &&
            dy > dx * 1.15f &&
            distance(wrist, thumbTip) > distance(wrist, thumbBase) * 1.12f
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

    private fun distance(a: HandPoint, b: HandPoint): Float =
        hypot(a.x - b.x, a.y - b.y)
}
