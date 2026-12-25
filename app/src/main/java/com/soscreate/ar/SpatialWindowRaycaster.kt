package com.soscreate.ar

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

data class SpatialRayHit(
    val x: Float,
    val y: Float,
    val distance: Float
)

/**
 * Perspective ray / app-panel plane intersection in the room coordinate frame.
 *
 * The same anchor angles drive drawing and hit-testing. This avoids treating a 3D window as a
 * flat rectangle glued to the camera image: when the head turns, only a world-locked window's
 * apparent position changes, while a hand ray stays anchored to the room using capture-time pose.
 */
object SpatialWindowRaycaster {
    // Matches the horizontal scale of SpatialWindowGeometry.project (0.62 wide at 2.35 m).
    private const val HALF_WIDTH_TANGENT_AT_REFERENCE = 0.31f / 0.68f
    private const val HALF_HEIGHT_TANGENT_AT_REFERENCE = 0.174375f / 0.62f
    private const val REFERENCE_DISTANCE = 2.35f
    private const val ASPECT = 16f / 9f
    private const val PARALLEL_EPSILON = 0.0001f

    fun hit(
        window: VrSpatialWindow,
        rayAim: WorldAim,
        headYaw: Float,
        headPitch: Float
    ): SpatialRayHit? {
        val anchorYaw = if (window.headLocked) headYaw + window.anchorYaw else window.anchorYaw
        val anchorPitch = if (window.headLocked) headPitch + window.anchorPitch else window.anchorPitch
        val yaw = radians(anchorYaw)
        val pitch = radians(anchorPitch)
        val rayYaw = radians(rayAim.yaw)
        val rayPitch = radians(rayAim.pitch)

        val normal = vec(
            sin(yaw) * cos(pitch),
            sin(pitch),
            -cos(yaw) * cos(pitch)
        )
        val right = vec(cos(yaw), 0f, sin(yaw))
        val up = vec(
            -sin(yaw) * sin(pitch),
            cos(pitch),
            cos(yaw) * sin(pitch)
        )
        val ray = vec(
            sin(rayYaw) * cos(rayPitch),
            sin(rayPitch),
            -cos(rayYaw) * cos(rayPitch)
        )

        val denominator = dot(ray, normal)
        if (denominator <= PARALLEL_EPSILON) return null
        val distance = window.distance.coerceIn(0.5f, 10f) / denominator
        if (!distance.isFinite() || distance <= 0f || distance > 30f) return null

        val hit = vec(ray.x * distance, ray.y * distance, ray.z * distance)
        val center = vec(
            normal.x * window.distance,
            normal.y * window.distance,
            normal.z * window.distance
        )
        val relative = vec(hit.x - center.x, hit.y - center.y, hit.z - center.z)
        val localX = dot(relative, right)
        val localY = dot(relative, up)

        // Physical panel size is fixed; its projected pixel width shrinks as distance grows.
        val physicalHalfWidth = REFERENCE_DISTANCE * HALF_WIDTH_TANGENT_AT_REFERENCE *
            window.scale.coerceIn(0.45f, 1.8f)
        val physicalHalfHeight = REFERENCE_DISTANCE * HALF_HEIGHT_TANGENT_AT_REFERENCE *
            window.scale.coerceIn(0.45f, 1.8f)
        val halfHeight = physicalHalfHeight
        if (physicalHalfWidth <= 0f || halfHeight <= 0f) return null

        val nx = 0.5f + localX / (2f * physicalHalfWidth)
        val ny = 0.5f - localY / (2f * halfHeight)
        if (nx !in 0f..1f || ny !in 0f..1f) return null
        return SpatialRayHit(nx, ny, distance)
    }

    /**
     * Intersects a tracked hand ray with a fixed room-space panel plane.
     * The caller may keep the plane origin fixed during a grab so camera translation
     * moves the panel without introducing cumulative drift.
     */
    fun intersectWorldPlane(
        ray: WorldRay,
        centerX: Float,
        centerY: Float,
        centerZ: Float,
        yawDegrees: Float,
        pitchDegrees: Float
    ): FloatArray? {
        val yaw = radians(yawDegrees)
        val pitch = radians(pitchDegrees)
        val normal = vec(sin(yaw) * cos(pitch), sin(pitch), -cos(yaw) * cos(pitch))
        val origin = vec(ray.originX, ray.originY, ray.originZ)
        val direction = vec(ray.directionX, ray.directionY, ray.directionZ)
        val center = vec(centerX, centerY, centerZ)
        val denominator = dot(direction, normal)
        if (kotlin.math.abs(denominator) <= PARALLEL_EPSILON) return null
        val distance = dot(subtract(center, origin), normal) / denominator
        if (!distance.isFinite() || distance <= 0f || distance > 30f) return null
        val point = add(origin, multiply(direction, distance))
        return floatArrayOf(point.x, point.y, point.z).takeIf { it.all(Float::isFinite) }
    }

    fun hitWorld(window: VrSpatialWindow, ray: WorldRay): SpatialRayHit? {
        if (!window.worldAnchored || !window.anchorX.isFinite() || !window.anchorY.isFinite() || !window.anchorZ.isFinite()) return null
        val yaw = radians(window.anchorYaw)
        val pitch = radians(window.anchorPitch)
        val normal = vec(sin(yaw) * cos(pitch), sin(pitch), -cos(yaw) * cos(pitch))
        val right = vec(cos(yaw), 0f, sin(yaw))
        val up = vec(-sin(yaw) * sin(pitch), cos(pitch), cos(yaw) * sin(pitch))
        val origin = vec(ray.originX, ray.originY, ray.originZ)
        val direction = vec(ray.directionX, ray.directionY, ray.directionZ)
        val center = vec(window.anchorX, window.anchorY, window.anchorZ)
        val denominator = dot(direction, normal)
        if (denominator <= PARALLEL_EPSILON) return null
        val distance = dot(subtract(center, origin), normal) / denominator
        if (!distance.isFinite() || distance <= 0f || distance > 30f) return null
        val point = add(origin, multiply(direction, distance))
        val relative = subtract(point, center)
        val scale = window.scale.coerceIn(0.45f, 2.4f)
        val halfWidth = REFERENCE_DISTANCE * HALF_WIDTH_TANGENT_AT_REFERENCE * scale
        val halfHeight = REFERENCE_DISTANCE * HALF_HEIGHT_TANGENT_AT_REFERENCE * scale
        val nx = 0.5f + dot(relative, right) / (2f * halfWidth)
        val ny = 0.5f - dot(relative, up) / (2f * halfHeight)
        if (nx !in 0f..1f || ny !in 0f..1f) return null
        return SpatialRayHit(nx, ny, distance)
    }

    fun nearestWorld(windows: List<VrSpatialWindow>, ray: WorldRay): Pair<VrSpatialWindow, SpatialRayHit>? =
        windows.asSequence().filter { it.worldAnchored }
            .mapNotNull { window -> hitWorld(window, ray)?.let { window to it } }
            .minByOrNull { it.second.distance }

    /** Nearest panel wins when two curved panels overlap in the same line of sight. */
    fun nearest(
        windows: List<VrSpatialWindow>,
        rayAim: WorldAim,
        headYaw: Float,
        headPitch: Float
    ): Pair<VrSpatialWindow, SpatialRayHit>? {
        return windows.mapNotNull { window ->
            hit(window, rayAim, headYaw, headPitch)?.let { window to it }
        }.minByOrNull { it.second.distance }
    }

    private data class Vec(val x: Float, val y: Float, val z: Float)
    private fun vec(x: Float, y: Float, z: Float) = Vec(x, y, z)
    private fun dot(a: Vec, b: Vec) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun subtract(a: Vec, b: Vec) = Vec(a.x - b.x, a.y - b.y, a.z - b.z)
    private fun add(a: Vec, b: Vec) = Vec(a.x + b.x, a.y + b.y, a.z + b.z)
    private fun multiply(a: Vec, value: Float) = Vec(a.x * value, a.y * value, a.z * value)
    private fun radians(degrees: Float) = degrees * Math.PI.toFloat() / 180f
}
