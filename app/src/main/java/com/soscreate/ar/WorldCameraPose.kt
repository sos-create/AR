package com.soscreate.ar

import java.util.ArrayDeque
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/** Camera pose produced by visual-inertial tracking, expressed in ARCore world coordinates. */
data class WorldCameraPose(
    val x: Float,
    val y: Float,
    val z: Float,
    val qx: Float,
    val qy: Float,
    val qz: Float,
    val qw: Float,
    val timeMs: Long
) {
    val forward: HandPoint get() = rotate(0f, 0f, -1f)
    val right: HandPoint get() = rotate(1f, 0f, 0f)
    val up: HandPoint get() = rotate(0f, 1f, 0f)

    val yaw: Float
        get() {
            val f = forward
            return Math.toDegrees(atan2(f.x.toDouble(), -f.z.toDouble())).toFloat()
        }

    val pitch: Float
        get() = Math.toDegrees(asin(forward.y.coerceIn(-1f, 1f).toDouble())).toFloat()

    val roll: Float
        get() {
            val r = right
            val u = up
            return Math.toDegrees(atan2(-r.y.toDouble(), u.y.toDouble())).toFloat()
        }

    fun rotate(v: HandPoint): HandPoint = rotate(v.x, v.y, v.z)

    fun rotate(vx: Float, vy: Float, vz: Float): HandPoint {
        val ix = qw * vx + qy * vz - qz * vy
        val iy = qw * vy + qz * vx - qx * vz
        val iz = qw * vz + qx * vy - qy * vx
        val iw = -qx * vx - qy * vy - qz * vz
        return HandPoint(
            x = ix * qw + iw * -qx + iy * -qz - iz * -qy,
            y = iy * qw + iw * -qy + iz * -qx - ix * -qz,
            z = iz * qw + iw * -qz + ix * -qy - iy * -qx
        )
    }

    fun toAim(): WorldAim = WorldAim(yaw, pitch)

    companion object {
        fun fromQuaternion(
            x: Float, y: Float, z: Float,
            qx: Float, qy: Float, qz: Float, qw: Float,
            timeMs: Long
        ): WorldCameraPose {
            val length = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
                .coerceAtLeast(0.000001f)
            return WorldCameraPose(
                x, y, z,
                qx / length, qy / length, qz / length, qw / length,
                timeMs
            )
        }

        /** 3DoF fallback pose used when ARCore visual tracking is unavailable. */
        fun fromEuler(yawDegrees: Float, pitchDegrees: Float, timeMs: Long = 0L): WorldCameraPose {
            val yaw = Math.toRadians(-yawDegrees.toDouble() / 2.0)
            val pitch = Math.toRadians(pitchDegrees.toDouble() / 2.0)
            val sy = kotlin.math.sin(yaw).toFloat()
            val cy = kotlin.math.cos(yaw).toFloat()
            val sp = kotlin.math.sin(pitch).toFloat()
            val cp = kotlin.math.cos(pitch).toFloat()
            // q = qYaw * qPitch, roll intentionally remains zero in sensor-only mode.
            return fromQuaternion(
                0f, 0f, 0f,
                sp * cy, sy * cp, -sy * sp, cy * cp,
                timeMs
            )
        }
    }
}

/** A 3D ray whose origin moves with the tracked camera, not just its viewing direction. */
data class WorldRay(
    val originX: Float,
    val originY: Float,
    val originZ: Float,
    val directionX: Float,
    val directionY: Float,
    val directionZ: Float
) {
    fun toAim(): WorldAim {
        val length = sqrt(
            directionX * directionX + directionY * directionY + directionZ * directionZ
        ).coerceAtLeast(0.000001f)
        val x = directionX / length
        val y = directionY / length
        val z = directionZ / length
        return WorldAim(
            Math.toDegrees(atan2(x.toDouble(), -z.toDouble())).toFloat(),
            Math.toDegrees(asin(y.coerceIn(-1f, 1f).toDouble())).toFloat()
        )
    }

    fun withAim(aim: WorldAim): WorldRay {
        val direction = CameraRayGeometry.direction(aim)
        return copy(
            directionX = direction.x,
            directionY = direction.y,
            directionZ = direction.z
        )
    }
}

/** Short history lets delayed hand inference use the pose from the camera frame it analyzed. */
class WorldCameraPoseHistory(
    private val maximumAgeMs: Long = 900L,
    private val maximumLookupGapMs: Long = 260L
) {
    private val poses = ArrayDeque<WorldCameraPose>()

    @Synchronized
    fun add(pose: WorldCameraPose) {
        if (poses.peekLast()?.timeMs == pose.timeMs) poses.removeLast()
        poses.addLast(pose)
        while (poses.size > 90 || (poses.isNotEmpty() && pose.timeMs - poses.peekFirst().timeMs > maximumAgeMs)) {
            poses.removeFirst()
        }
    }

    @Synchronized
    fun at(timeMs: Long): WorldCameraPose? {
        if (poses.isEmpty()) return null
        return poses.minByOrNull { kotlin.math.abs(it.timeMs - timeMs) }
            ?.takeIf { kotlin.math.abs(it.timeMs - timeMs) <= maximumLookupGapMs }
    }

    @Synchronized
    fun clear() = poses.clear()
}
