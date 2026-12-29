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
    private const val KEY_OWNER_LEFT = "owner_hand_left"
    private const val KEY_OWNER_RIGHT = "owner_hand_right"
    private const val KEY_OWNER_CALIBRATION = "owner_hand_calibration_requested"
    private const val KEY_PANEL_HEAD_LOCKED = "panel_head_locked"
    private const val KEY_AIM_YAW_OFFSET = "aim_yaw_offset"
    private const val KEY_AIM_PITCH_OFFSET = "aim_pitch_offset"
    private const val KEY_KEYBOARD_PITCH_SENSITIVITY = "keyboard_pitch_sensitivity"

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

    /** Fine adjustment from the rear camera's sight line to the headset's optical centre. */
    fun aimYawOffset(context: Context): Float =
        prefs(context).getFloat(KEY_AIM_YAW_OFFSET, 0f).coerceIn(-12f, 12f)

    fun setAimYawOffset(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_AIM_YAW_OFFSET, value.coerceIn(-12f, 12f)).apply()
    }

    fun aimPitchOffset(context: Context): Float =
        prefs(context).getFloat(KEY_AIM_PITCH_OFFSET, 0f).coerceIn(-12f, 12f)

    fun setAimPitchOffset(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_AIM_PITCH_OFFSET, value.coerceIn(-12f, 12f)).apply()
    }

    fun keyboardPitchSensitivity(context: Context): Float =
        prefs(context).getFloat(KEY_KEYBOARD_PITCH_SENSITIVITY, 1.0f).coerceIn(0.35f, 2.0f)

    fun setKeyboardPitchSensitivity(context: Context, value: Float) {
        prefs(context).edit()
            .putFloat(KEY_KEYBOARD_PITCH_SENSITIVITY, value.coerceIn(0.35f, 2.0f))
            .apply()
    }

    fun backgroundUri(context: Context): String? =
        prefs(context).getString(KEY_BACKGROUND_URI, null)

    fun setBackgroundUri(context: Context, uri: String?) {
        prefs(context).edit().putString(KEY_BACKGROUND_URI, uri).apply()
    }
    fun requestOwnerHandCalibration(context: Context) {
        prefs(context).edit()
            .remove(KEY_OWNER_LEFT)
            .remove(KEY_OWNER_RIGHT)
            .putBoolean(KEY_OWNER_CALIBRATION, true)
            .apply()
    }

    fun isOwnerHandCalibrationRequested(context: Context): Boolean =
        prefs(context).getBoolean(KEY_OWNER_CALIBRATION, false)

    fun saveOwnerHandProfile(context: Context, handedness: String, values: FloatArray) {
        val key = when (handedness) {
            "Left" -> KEY_OWNER_LEFT
            "Right" -> KEY_OWNER_RIGHT
            else -> return
        }
        prefs(context).edit()
            .putString(key, values.joinToString(",") { it.toString() })
            .apply()
    }

    fun ownerHandProfile(context: Context, handedness: String): FloatArray? {
        val key = when (handedness) {
            "Left" -> KEY_OWNER_LEFT
            "Right" -> KEY_OWNER_RIGHT
            else -> return null
        }
        val raw = prefs(context).getString(key, null) ?: return null
        val values = raw.split(",").mapNotNull { it.toFloatOrNull() }
        return values.takeIf { it.size == 19 }?.toFloatArray()
    }

    fun hasOwnerHandProfiles(context: Context): Boolean =
        ownerHandProfile(context, "Left") != null ||
            ownerHandProfile(context, "Right") != null

    fun isPanelHeadLocked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PANEL_HEAD_LOCKED, false)

    fun setPanelHeadLocked(context: Context, locked: Boolean) {
        prefs(context).edit().putBoolean(KEY_PANEL_HEAD_LOCKED, locked).apply()
    }

    fun finishOwnerHandCalibration(context: Context) {
        prefs(context).edit().putBoolean(KEY_OWNER_CALIBRATION, false).apply()
    }

    fun ownerHandCalibrationInProgress(context: Context): Boolean =
        isOwnerHandCalibrationRequested(context)

}
