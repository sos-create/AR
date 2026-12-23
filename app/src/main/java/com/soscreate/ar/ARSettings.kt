package com.soscreate.ar

import android.content.Context

enum class BackgroundMode {
    CAMERA, DARK, STARS, BLUE, IMAGE
}

object ARSettings {
    private const val PREFS = "ar_headset_settings"
    private const val KEY_BACKGROUND = "background_mode"
    private const val KEY_LENS_SCALE = "lens_scale"
    private const val KEY_LENS_SPACING = "lens_spacing"
    private const val KEY_EYE_SHIFT = "eye_shift"
    private const val KEY_CROP_Y = "crop_y"
    private const val KEY_BACKGROUND_URI = "background_uri"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun backgroundMode(context: Context): BackgroundMode {
        val raw = prefs(context).getString(KEY_BACKGROUND, BackgroundMode.CAMERA.name)
        return runCatching { BackgroundMode.valueOf(raw ?: BackgroundMode.CAMERA.name) }
            .getOrDefault(BackgroundMode.CAMERA)
    }

    fun setBackgroundMode(context: Context, mode: BackgroundMode) {
        prefs(context).edit().putString(KEY_BACKGROUND, mode.name).apply()
    }

    fun lensScale(context: Context): Float =
        prefs(context).getFloat(KEY_LENS_SCALE, 0.96f).coerceIn(0.70f, 1.15f)

    fun setLensScale(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_LENS_SCALE, value.coerceIn(0.70f, 1.15f)).apply()
    }

    fun lensSpacing(context: Context): Float =
        prefs(context).getFloat(KEY_LENS_SPACING, 0.50f).coerceIn(0.44f, 0.56f)

    fun setLensSpacing(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_LENS_SPACING, value.coerceIn(0.44f, 0.56f)).apply()
    }

    fun eyeShift(context: Context): Float =
        prefs(context).getFloat(KEY_EYE_SHIFT, 0.025f).coerceIn(0f, 0.09f)

    fun setEyeShift(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_EYE_SHIFT, value.coerceIn(0f, 0.09f)).apply()
    }

    fun cropY(context: Context): Float =
        prefs(context).getFloat(KEY_CROP_Y, 0.68f).coerceIn(0f, 1f)

    fun setCropY(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_CROP_Y, value.coerceIn(0f, 1f)).apply()
    }

    fun backgroundUri(context: Context): String? =
        prefs(context).getString(KEY_BACKGROUND_URI, null)

    fun setBackgroundUri(context: Context, uri: String?) {
        prefs(context).edit().putString(KEY_BACKGROUND_URI, uri).apply()
    }
}
