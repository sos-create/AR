package com.soscreate.ar

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Converts the hand cursor from the phone's rear-camera crop into a ray in the room.
 *
 * The phone camera is not an XR eye tracker: its crop is calibrated to an approximate 41 degree
 * square view, and the 3DoF head pose at the image capture timestamp rotates this local ray into
 * the room. Camera and head timestamps are aligned by CameraFeed.
 */
object CameraRayGeometry {
    const val CROPPED_HORIZONTAL_FOV_DEGREES = 41f
    const val CROPPED_VERTICAL_FOV_DEGREES = 40f

    fun toWorldAim(
        cropX: Float,
        cropY: Float,
        headYaw: Float,
        headPitch: Float,
        yawOffset: Float = 0f,
        pitchOffset: Float = 0f
    ): WorldAim {
        val localYaw = degrees(
            atan(tan(radians((cropX.coerceIn(0f, 1f) - 0.5f) * CROPPED_HORIZONTAL_FOV_DEGREES)))
        )
        val localPitch = degrees(
            atan(tan(radians((0.5f - cropY.coerceIn(0f, 1f)) * CROPPED_VERTICAL_FOV_DEGREES)))
        )
        val pitchRadians = radians(headPitch.coerceIn(-85f, 85f))
        val compensatedYaw = localYaw / cos(pitchRadians).coerceAtLeast(0.12f)
        return WorldAim(
            yaw = normalize(headYaw + compensatedYaw + yawOffset.coerceIn(-12f, 12f)),
            pitch = (headPitch + localPitch + pitchOffset.coerceIn(-12f, 12f)).coerceIn(-88f, 88f)
        )
    }

    fun toWorldRay(
        cropX: Float,
        cropY: Float,
        cameraPose: WorldCameraPose,
        yawOffset: Float = 0f,
        pitchOffset: Float = 0f
    ): WorldRay {
        val localYaw = degrees(
            atan(tan(radians((cropX.coerceIn(0f, 1f) - 0.5f) * CROPPED_HORIZONTAL_FOV_DEGREES)))
        ) + yawOffset.coerceIn(-12f, 12f)
        val localPitch = degrees(
            atan(tan(radians((0.5f - cropY.coerceIn(0f, 1f)) * CROPPED_VERTICAL_FOV_DEGREES)))
        ) + pitchOffset.coerceIn(-12f, 12f)
        val yawRadians = radians(localYaw)
        val pitchRadians = radians(localPitch)
        val cp = kotlin.math.cos(pitchRadians)
        val worldDirection = cameraPose.rotate(
            sin(yawRadians) * cp,
            sin(pitchRadians),
            -cos(yawRadians) * cp
        )
        return WorldRay(
            cameraPose.x, cameraPose.y, cameraPose.z,
            worldDirection.x, worldDirection.y, worldDirection.z
        )
    }

    fun direction(aim: WorldAim): HandPoint {
        val yaw = radians(aim.yaw)
        val pitch = radians(aim.pitch)
        val cp = kotlin.math.cos(pitch)
        return HandPoint(
            x = sin(yaw) * cp,
            y = sin(pitch),
            z = -cos(yaw) * cp
        )
    }

    private fun radians(value: Float) = value * PI.toFloat() / 180f
    private fun degrees(value: Float) = value * 180f / PI.toFloat()

    private fun normalize(value: Float): Float {
        var result = value
        while (result > 180f) result -= 360f
        while (result < -180f) result += 360f
        return result
    }
}
