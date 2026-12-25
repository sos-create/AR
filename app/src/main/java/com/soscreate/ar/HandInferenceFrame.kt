package com.soscreate.ar

import android.graphics.Bitmap
import kotlin.math.roundToInt

/**
 * MediaPipe gets a 640-pixel long edge so small fingertips keep enough image detail.
 * The camera stream is still capped and inference remains latest-frame-only.
 */
object HandInferenceFrame {
    private const val MAX_DIMENSION = 640

    fun copyForModel(source: Bitmap): Bitmap? {
        if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
        val longest = maxOf(source.width, source.height)
        if (longest <= MAX_DIMENSION) {
            return runCatching { source.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
        }
        val scale = MAX_DIMENSION.toFloat() / longest.toFloat()
        val width = (source.width * scale).roundToInt().coerceAtLeast(1)
        val height = (source.height * scale).roundToInt().coerceAtLeast(1)
        return runCatching {
            Bitmap.createScaledBitmap(source, width, height, true)
        }.getOrNull()
    }
}
