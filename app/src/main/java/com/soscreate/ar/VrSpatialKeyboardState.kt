package com.soscreate.ar

data class VrSpatialKeyboardState(
    val displayId: Int,
    var anchorYaw: Float,
    var anchorPitch: Float,
    var distance: Float,
    var scale: Float,
    var headLocked: Boolean,
    var language: String = "ru",
    var symbols: Boolean = false,
    var shifted: Boolean = false,
    var worldAnchored: Boolean = false,
    var anchorX: Float = Float.NaN,
    var anchorY: Float = Float.NaN,
    var anchorZ: Float = Float.NaN,
    var independentlyPositioned: Boolean = false
)

/** Computes a room-space keyboard center below a parent panel, parallel to its surface. */
object SpatialKeyboardAnchor {
    fun below(parent: VrSpatialWindow, verticalOffset: Float = 0.72f): FloatArray? {
        if (!parent.worldAnchored || parent.headLocked ||
            !parent.anchorX.isFinite() || !parent.anchorY.isFinite() || !parent.anchorZ.isFinite() ||
            !verticalOffset.isFinite() || verticalOffset < 0f
        ) return null
        val yaw = Math.toRadians(parent.anchorYaw.toDouble())
        val pitch = Math.toRadians(parent.anchorPitch.toDouble())
        val upX = -kotlin.math.sin(yaw) * kotlin.math.sin(pitch)
        val upY = kotlin.math.cos(pitch)
        val upZ = kotlin.math.cos(yaw) * kotlin.math.sin(pitch)
        return floatArrayOf(
            parent.anchorX - upX.toFloat() * verticalOffset,
            parent.anchorY - upY.toFloat() * verticalOffset,
            parent.anchorZ - upZ.toFloat() * verticalOffset
        ).takeIf { it.all(Float::isFinite) }
    }
}
