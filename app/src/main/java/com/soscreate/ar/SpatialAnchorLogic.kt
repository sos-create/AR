package com.soscreate.ar

import kotlin.math.abs
import kotlin.math.tan

data class PanelProjection(
    val x: Float,
    val y: Float,
    val visible: Boolean
)

/**
 * Projects a direction-anchored virtual panel into the current 3DoF headset view.
 * This handles rotation only; it does not pretend to provide 6DoF position tracking.
 */
object SpatialAnchorLogic {
    const val MAX_ANCHOR_PITCH_DEGREES = 38f

    /** Keep virtual windows inside a comfortable vertical band in the headset view. */
    fun clampAnchorPitch(value: Float): Float =
        if (value.isFinite()) value.coerceIn(-MAX_ANCHOR_PITCH_DEGREES, MAX_ANCHOR_PITCH_DEGREES)
        else 0f

    fun shortestAngle(targetDegrees: Float, currentDegrees: Float): Float {
        var difference = targetDegrees - currentDegrees
        while (difference > 180f) difference -= 360f
        while (difference < -180f) difference += 360f
        return difference
    }

    fun project(
        anchorYaw: Float,
        headYaw: Float,
        anchorPitch: Float,
        headPitch: Float,
        width: Float,
        height: Float,
        fieldOfViewDegrees: Float = 90f
    ): PanelProjection {
        require(width > 0f && height > 0f)
        require(fieldOfViewDegrees in 20f..150f)

        val deltaYaw = shortestAngle(anchorYaw, headYaw)
        val deltaPitch = clampAnchorPitch(anchorPitch) - headPitch
        val halfFovRadians = Math.toRadians(fieldOfViewDegrees / 2.0).toFloat()
        val focalX = width / (2f * tan(halfFovRadians))
        val focalY = height / (2f * tan(halfFovRadians))
        val safeYaw = deltaYaw.coerceIn(-88f, 88f)
        val safePitch = deltaPitch.coerceIn(-82f, 82f)
        val x = width / 2f + tan(Math.toRadians(safeYaw.toDouble()).toFloat()) * focalX
        val y = height / 2f - tan(Math.toRadians(safePitch.toDouble()).toFloat()) * focalY

        return PanelProjection(
            x = x,
            y = y,
            visible = abs(deltaYaw) < 88f && abs(deltaPitch) < 82f
        )
    }
}