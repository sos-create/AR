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
