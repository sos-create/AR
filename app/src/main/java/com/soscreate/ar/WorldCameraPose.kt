package com.soscreate.ar

import java.util.ArrayDeque
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/** Visual-inertial camera pose in ARCore's session-local world coordinate system. */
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
        val tx = 2f * (qy * vz - qz * vy)
        val ty = 2f * (qz * vx - qx * vz)
        val tz = 2f * (qx * vy - qy * vx)
        return HandPoint(
            vx + qw * tx + qy * tz - qz * ty,
            vy + qw * ty + qz * tx - qx * tz,
            vz + qw * tz + qx * ty - qy * tx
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

        /** Useful for a sensor-only fallback pose. */
        fun fromEuler(yawDegrees: Float, pitchDegrees: Float, timeMs: Long = 0L): WorldCameraPose {
            val yaw = Math.toRadians(-yawDegrees.toDouble() / 2.0)
            val pitch = Math.toRadians(pitchDegrees.toDouble() / 2.0)
            val sy = kotlin.math.sin(yaw).toFloat()
            val cy = kotlin.math.cos(yaw).toFloat()
            val sp = kotlin.math.sin(pitch).toFloat()
            val cp = kotlin.math.cos(pitch).toFloat()
            return fromQuaternion(0f, 0f, 0f, sp * cy, sy * cp, -sy * sp, cy * cp, timeMs)
        }
    }
}

/** A camera-origin ray. Translation is as important as direction for a true spatial click. */
data class WorldRay(
    val originX: Float,
    val originY: Float,
    val originZ: Float,
    val directionX: Float,
    val directionY: Float,
    val directionZ: Float
) {
    fun toAim(): WorldAim {
        val length = sqrt(directionX * directionX + directionY * directionY + directionZ * directionZ)
            .coerceAtLeast(0.000001f)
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
        return copy(directionX = direction.x, directionY = direction.y, directionZ = direction.z)
    }
}

/** Timestamped ARCore poses let delayed hand inference use the camera position of that frame. */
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
