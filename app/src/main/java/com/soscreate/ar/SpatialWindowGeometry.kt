package com.soscreate.ar

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

data class SpatialWindowRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom
    fun normalizedX(x: Float): Float = if (width <= 0f) 0f else ((x - left) / width).coerceIn(0f, 1f)
    fun normalizedY(y: Float): Float = if (height <= 0f) 0f else ((y - top) / height).coerceIn(0f, 1f)
}

/** A small, phone-friendly 3D projection model for a world-anchored curved panel. */
object SpatialWindowGeometry {
    private const val REFERENCE_DISTANCE = 2.35f
    private const val HORIZONTAL_FOV_FACTOR = 0.68f
    private const val VERTICAL_FOV_FACTOR = 0.62f
    private const val EYE_BASELINE_FACTOR = 0.016f

    fun project(
        eyeLeft: Float,
        eyeTop: Float,
        eyeWidth: Float,
        eyeHeight: Float,
        headYaw: Float,
        headPitch: Float,
        anchorYaw: Float,
        anchorPitch: Float,
        distance: Float,
        scale: Float,
        headLocked: Boolean,
        leftEye: Boolean
    ): SpatialWindowRect {
        val safeDistance = distance.coerceIn(0.75f, 8f)
        // Head-locked anchors are offsets from the current gaze; gesture movement changes
        // the offsets but never strands the panel at an old world-space position.
        val yawDelta = if (headLocked) anchorYaw else shortestAngle(anchorYaw - headYaw)
        val pitchDelta = if (headLocked) anchorPitch else (anchorPitch - headPitch).coerceIn(-75f, 75f)
        val yawRadians = yawDelta * PI.toFloat() / 180f
        val pitchRadians = pitchDelta * PI.toFloat() / 180f
        val depthScale = (REFERENCE_DISTANCE / safeDistance).coerceIn(0.42f, 1.65f)
        val panelWidth = eyeWidth * 0.62f * scale.coerceIn(0.45f, 1.8f) * depthScale
        val panelHeight = panelWidth * 9f / 16f
        val centerX = eyeLeft + eyeWidth * 0.5f +
            tan(yawRadians).coerceIn(-2.2f, 2.2f) * eyeWidth * HORIZONTAL_FOV_FACTOR +
            (if (leftEye) -1f else 1f) * eyeWidth * EYE_BASELINE_FACTOR * (REFERENCE_DISTANCE / safeDistance)
        val centerY = eyeTop + eyeHeight * 0.5f -
            tan(pitchRadians).coerceIn(-1.6f, 1.6f) * eyeHeight * VERTICAL_FOV_FACTOR
        return SpatialWindowRect(
            centerX - panelWidth * 0.5f,
            centerY - panelHeight * 0.5f,
            centerX + panelWidth * 0.5f,
            centerY + panelHeight * 0.5f
        )
    }

    fun projectWorld(
        eyeLeft: Float, eyeTop: Float, eyeWidth: Float, eyeHeight: Float,
        camera: WorldCameraPose,
        anchorX: Float, anchorY: Float, anchorZ: Float,
        scale: Float, leftEye: Boolean
    ): SpatialWindowRect {
        val dx = anchorX - camera.x
        val dy = anchorY - camera.y
        val dz = anchorZ - camera.z
        val forward = camera.forward
        val right = camera.right
        val up = camera.up
        val depth = dx * forward.x + dy * forward.y + dz * forward.z
        if (!depth.isFinite() || depth <= 0.05f) return SpatialWindowRect(-100000f, -100000f, -99999f, -99999f)
        val localX = dx * right.x + dy * right.y + dz * right.z
        val localY = dx * up.x + dy * up.y + dz * up.z
        val safeScale = scale.coerceIn(0.45f, 2.4f)
        val halfWidth = REFERENCE_DISTANCE * 0.31f / HORIZONTAL_FOV_FACTOR * safeScale
        val halfHeight = REFERENCE_DISTANCE * 0.174375f / VERTICAL_FOV_FACTOR * safeScale
        val centerX = eyeLeft + eyeWidth * 0.5f + (localX / depth) * eyeWidth * HORIZONTAL_FOV_FACTOR +
            (if (leftEye) -1f else 1f) * eyeWidth * EYE_BASELINE_FACTOR * (REFERENCE_DISTANCE / depth)
        val centerY = eyeTop + eyeHeight * 0.5f - (localY / depth) * eyeHeight * VERTICAL_FOV_FACTOR
        val halfWidthPx = halfWidth / depth * eyeWidth * HORIZONTAL_FOV_FACTOR
        val halfHeightPx = halfHeight / depth * eyeHeight * VERTICAL_FOV_FACTOR
        return SpatialWindowRect(centerX - halfWidthPx, centerY - halfHeightPx, centerX + halfWidthPx, centerY + halfHeightPx)
    }

    /** Project one fixed point in the AR world onto one eye's image plane. */
    fun projectWorldPoint(
        eyeLeft: Float, eyeTop: Float, eyeWidth: Float, eyeHeight: Float,
        camera: WorldCameraPose,
        point: WorldCursorPoint,
        leftEye: Boolean
    ): Pair<Float, Float>? {
        if (!point.isFinite()) return null
        val dx = point.x - camera.x
        val dy = point.y - camera.y
        val dz = point.z - camera.z
        val forward = camera.forward
        val right = camera.right
        val up = camera.up
        val depth = dx * forward.x + dy * forward.y + dz * forward.z
        if (!depth.isFinite() || depth <= 0.05f) return null
        val localX = dx * right.x + dy * right.y + dz * right.z
        val localY = dx * up.x + dy * up.y + dz * up.z
        val x = eyeLeft + eyeWidth * 0.5f + (localX / depth) * eyeWidth * HORIZONTAL_FOV_FACTOR +
            (if (leftEye) -1f else 1f) * eyeWidth * EYE_BASELINE_FACTOR * (REFERENCE_DISTANCE / depth)
        val y = eyeTop + eyeHeight * 0.5f - (localY / depth) * eyeHeight * VERTICAL_FOV_FACTOR
        return x to y
    }

    /** Mesh vertices for a gently bowed screen. Android drawBitmapMesh expects row-major x/y pairs. */
    fun curvedMesh(
        rect: SpatialWindowRect,
        curvatureRadians: Float,
        columns: Int = 20,
        reuse: FloatArray? = null
    ): FloatArray {
        val safeColumns = columns.coerceAtLeast(2)
        val curve = curvatureRadians.coerceIn(0f, 0.75f)
        val requiredSize = (safeColumns + 1) * 2 * 2
        val result = reuse?.takeIf { it.size == requiredSize } ?: FloatArray(requiredSize)
        var offset = 0
        for (row in 0..1) {
            for (column in 0..safeColumns) {
                val t = column.toFloat() / safeColumns
                val angle = (t - 0.5f) * curve
                val x = if (curve < 0.001f) {
                    rect.left + rect.width * t
                } else {
                    rect.centerX + (rect.width / curve) * sin(angle)
                }
                val verticalScale = if (curve < 0.001f) 1f else cos(angle)
                val y = if (row == 0) {
                    rect.centerY - rect.height * 0.5f * verticalScale
                } else {
                    rect.centerY + rect.height * 0.5f * verticalScale
                }
                result[offset++] = x
                result[offset++] = y
            }
        }
        return result
    }

    fun shortestAngle(angle: Float): Float {
        var result = angle
        while (result > 180f) result -= 360f
        while (result < -180f) result += 360f
        return result
    }
}
