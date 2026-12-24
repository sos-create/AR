package com.soscreate.ar

import android.graphics.Bitmap

/** A third-party Android app hosted on a trusted virtual display and drawn in both VR eyes. */
data class VrSpatialWindow(
    var displayId: Int,
    val packageName: String,
    val title: String,
    var bitmap: Bitmap?,
    var anchorYaw: Float,
    var anchorPitch: Float,
    var scale: Float = 1f,
    val distance: Float = 2.35f,
    val curvature: Float = 0.34f,
    var headLocked: Boolean = false,
    var worldAnchored: Boolean = false,
    var anchorX: Float = Float.NaN,
    var anchorY: Float = Float.NaN,
    var anchorZ: Float = Float.NaN
)
