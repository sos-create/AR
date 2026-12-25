package com.soscreate.ar

import kotlin.math.acos
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Orientation-tolerant classifier based on MediaPipe's 3D world landmarks.
 * Finger extension is a continuous score rather than a strict yes/no angle test, so small joint
 * errors and one partly occluded finger do not immediately erase an otherwise clear pose.
 */
object HandPoseClassifier {

    fun classify(
        worldPoints: List<HandPoint>,
        imagePoints: List<HandPoint> = worldPoints
    ): String? = classifyWithConfidence(worldPoints, imagePoints)?.name

    fun indexExtensionScore(worldPoints: List<HandPoint>): Float? {
        if (worldPoints.size < 21) return null
        return fingerExtension(worldPoints, 5, 6, 7, 8)?.coerceIn(0f, 1f)
    }

    fun classifyWithConfidence(
        worldPoints: List<HandPoint>,
        imagePoints: List<HandPoint> = worldPoints
    ): GesturePrediction? {
        if (worldPoints.size < 21 || imagePoints.size < 21) return null

        val palmWidth = distance(worldPoints[5], worldPoints[17])
        if (!palmWidth.isFinite() || palmWidth < 0.0001f) return null

        val extension = listOf(
            fingerExtension(worldPoints, 5, 6, 7, 8),
            fingerExtension(worldPoints, 9, 10, 11, 12),
            fingerExtension(worldPoints, 13, 14, 15, 16),
            fingerExtension(worldPoints, 17, 18, 19, 20)
        )
        if (extension.any { it == null }) return null
        val score = extension.map { it!!.coerceIn(0f, 1f) }
        val index = score[0]
        val middle = score[1]
        val ring = score[2]
        val little = score[3]

        // All measurements below are 3D bone lengths/angles normalized by palm width.
        // They do not depend on camera up/down/left/right, so rolling or tilting the hand
        // does not change the classification.
        val thumbSpan = distance(worldPoints[2], worldPoints[4]) / palmWidth
        val thumbGap = distance(worldPoints[4], worldPoints[5]) / palmWidth
        val thumbStraightness = thumbExtension(worldPoints)
        val thumbExtended = thumbSpan >= THUMB_EXTENSION_RATIO &&
            thumbStraightness >= THUMB_EXTENDED_SCORE
        val thumbOpenGap = thumbGap >= THUMB_GAP_RATIO

        // A single click is the middle and ring fingertips touching each other.
        // Requiring both fingers to remain extended rejects a naturally closed fist.
        val middleRingTipGap = distance(worldPoints[12], worldPoints[16]) / palmWidth
        if (middleRingTipGap <= MIDDLE_RING_TOUCH_RATIO &&
            middle >= MIDDLE_RING_MIN_EXTENSION &&
            ring >= MIDDLE_RING_MIN_EXTENSION
        ) {
            val margin = minOf(
                (MIDDLE_RING_TOUCH_RATIO - middleRingTipGap) / 0.10f,
                middle - MIDDLE_RING_MIN_EXTENSION,
                ring - MIDDLE_RING_MIN_EXTENSION
            )
            return GesturePrediction("Middle_Ring_Click", confidence(margin, 0.70f))
        }

        // Judge the thumb against the 3D hand shape, not the top of the camera image.
        // This recognises a thumbs-up even when the wrist/palm is rolled or tilted.
        if (score.all { it <= CURLED_SCORE } && thumbExtended && thumbOpenGap) {
            val margin = minOf(
                CURLED_SCORE - index, CURLED_SCORE - middle,
                CURLED_SCORE - ring, CURLED_SCORE - little,
                thumbSpan - THUMB_EXTENSION_RATIO
            )
            return GesturePrediction("Thumb_Up", confidence(margin, 0.42f))
        }

        if (index >= EXTENDED_SCORE && middle >= EXTENDED_SCORE &&
            ring <= CURLED_SCORE && little <= CURLED_SCORE
        ) {
            val spread = distance(worldPoints[8], worldPoints[12]) / palmWidth
            if (spread >= V_FINGER_SPREAD_RATIO) {
                val margin = minOf(
                    index - EXTENDED_SCORE, middle - EXTENDED_SCORE,
                    CURLED_SCORE - ring, CURLED_SCORE - little,
                    (spread - V_FINGER_SPREAD_RATIO) / 0.60f
                )
                return GesturePrediction("Victory", confidence(margin, 0.32f))
            }
        }

        if (index >= EXTENDED_SCORE && middle <= CURLED_SCORE &&
            ring <= CURLED_SCORE && little <= CURLED_SCORE
        ) {
            val margin = minOf(
                index - EXTENDED_SCORE, CURLED_SCORE - middle,
                CURLED_SCORE - ring, CURLED_SCORE - little
            )
            return GesturePrediction("Pointing_Up", confidence(margin, 0.38f))
        }

        if (score.all { it >= EXTENDED_SCORE } && thumbExtended && thumbOpenGap) {
            val margin = minOf(
                index - EXTENDED_SCORE, middle - EXTENDED_SCORE,
                ring - EXTENDED_SCORE, little - EXTENDED_SCORE,
                thumbSpan - THUMB_EXTENSION_RATIO,
                thumbGap - THUMB_GAP_RATIO
            )
            return GesturePrediction("Open_Palm", confidence(margin, 0.40f))
        }

        if (score.all { it <= CURLED_SCORE }) {
            val margin = minOf(
                CURLED_SCORE - index, CURLED_SCORE - middle,
                CURLED_SCORE - ring, CURLED_SCORE - little
            )
            return GesturePrediction("Closed_Fist", confidence(margin, 0.40f))
        }
        return null
    }

    /**
     * Three-dimensional thumb straightness. This is based on the thumb's own joints, not its
     * direction in the camera image: the same extended thumb is recognized when the wrist is
     * rolled, the palm faces sideways, or the hand is tilted toward/away from the camera.
     */
    private fun thumbExtension(points: List<HandPoint>): Float {
        val bend = angle(points[2], points[3], points[4])
        val proximal = distance(points[2], points[3])
        val distal = distance(points[3], points[4])
        val path = (proximal + distal).coerceAtLeast(0.0001f)
        val straightness = distance(points[2], points[4]) / path
        val angleScore = ((bend - THUMB_CURLED_ANGLE_DEGREES) /
            (THUMB_EXTENDED_ANGLE_DEGREES - THUMB_CURLED_ANGLE_DEGREES)).coerceIn(0f, 1f)
        val lineScore = ((straightness - THUMB_CURLED_STRAIGHTNESS) /
            (THUMB_EXTENDED_STRAIGHTNESS - THUMB_CURLED_STRAIGHTNESS)).coerceIn(0f, 1f)
        return (angleScore * 0.58f + lineScore * 0.42f).coerceIn(0f, 1f)
    }

    /**
     * 0 means folded and 1 means straight. MCP-PIP-TIP angle and straightness ratio are
     * independent evidence; their average tolerates mild tracking error in either measurement.
     */
    private fun fingerExtension(
        points: List<HandPoint>,
        mcp: Int,
        pip: Int,
        dip: Int,
        tip: Int
    ): Float? {
        // Use both finger joints. Looking only at the PIP-to-tip chord can misread a
        // curled DIP joint as a straight finger, especially when the palm is edge-on.
        val pipAngle = angle(points[mcp], points[pip], points[dip])
        val dipAngle = angle(points[pip], points[dip], points[tip])
        val proximal = distance(points[mcp], points[pip])
        val middle = distance(points[pip], points[dip])
        val distal = distance(points[dip], points[tip])
        if (!pipAngle.isFinite() || !dipAngle.isFinite() ||
            proximal < MIN_BONE_LENGTH || middle < MIN_BONE_LENGTH || distal < MIN_BONE_LENGTH
        ) return null

        // The less straight of the two joints is the better evidence of a folded finger.
        val conservativeBend = minOf(pipAngle, dipAngle)
        val pathLength = proximal + middle + distal
        val straightness = distance(points[mcp], points[tip]) / pathLength.coerceAtLeast(0.0001f)
        val angleScore = ((conservativeBend - CURLED_ANGLE_DEGREES) /
            (EXTENDED_ANGLE_DEGREES - CURLED_ANGLE_DEGREES)).coerceIn(0f, 1f)
        val lineScore = ((straightness - CURLED_STRAIGHTNESS) /
            (EXTENDED_STRAIGHTNESS - CURLED_STRAIGHTNESS)).coerceIn(0f, 1f)
        return (angleScore * 0.58f + lineScore * 0.42f).coerceIn(0f, 1f)
    }

    private fun isThumbPointingUp(
        imagePoints: List<HandPoint>,
        worldPalmWidth: Float
    ): Boolean {
        val base = imagePoints[2]
        val tip = imagePoints[4]
        val dx = abs(tip.x - base.x)
        val dy = base.y - tip.y
        val imagePalmWidth = distance(imagePoints[5], imagePoints[17])
            .coerceAtLeast(worldPalmWidth * 0.35f)
        return dy >= imagePalmWidth * THUMB_UP_MIN_RISE &&
            dy > dx * THUMB_UP_DIRECTION_RATIO
    }

    private fun confidence(margin: Float, fullMargin: Float): Float =
        (0.62f + (margin / fullMargin.coerceAtLeast(0.01f)).coerceIn(0f, 1f) * 0.34f)
            .coerceIn(0.62f, 0.96f)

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
    private const val EXTENDED_SCORE = 0.62f
    private const val CURLED_SCORE = 0.38f
    // Real camera landmarks shorten and bend the thumb slightly as it turns toward
    // the lens. Tolerant 3D thresholds avoid missed natural extensions.
    private const val THUMB_EXTENSION_RATIO = 0.30f
    private const val THUMB_GAP_RATIO = 0.18f
    private const val THUMB_EXTENDED_SCORE = 0.40f
    private const val THUMB_EXTENDED_ANGLE_DEGREES = 144f
    private const val THUMB_CURLED_ANGLE_DEGREES = 126f
    private const val THUMB_EXTENDED_STRAIGHTNESS = 0.84f
    private const val THUMB_CURLED_STRAIGHTNESS = 0.70f
    private const val MIDDLE_RING_TOUCH_RATIO = 0.16f
    private const val MIDDLE_RING_MIN_EXTENSION = 0.48f
    private const val THUMB_UP_MIN_RISE = 0.42f
    private const val THUMB_UP_DIRECTION_RATIO = 0.72f
    private const val V_FINGER_SPREAD_RATIO = 0.24f
}
