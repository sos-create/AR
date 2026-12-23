package com.soscreate.ar

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import kotlin.math.PI

/**
 * Stable 3DoF head pose. Rotation Vector is preferred because it fuses the phone's
 * inertial sensors; the raw gyro is only a fallback and is integrated with a dt cap.
 * Roll is intentionally held at zero in the viewer so a noisy sensor cannot flip the scene.
 */
class HeadPoseTracker(
    context: Context,
    private val onPose: (yaw: Float, pitch: Float, roll: Float) -> Unit
) : SensorEventListener {

    private val displayContext = context
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationVector = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gyroscope = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val rotationMatrix = FloatArray(9)
    private val displayRotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    private var initialized = false
    private var baseYaw = 0f
    private var basePitch = 0f
    private var filteredYaw = 0f
    private var filteredPitch = 0f
    private var filteredRoll = 0f
    private var yaw = 0f
    private var pitch = 0f
    private var roll = 0f
    private var lastTimestamp = 0L
    private var usingGyroscopeFallback = false

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            displayContext.display?.rotation ?: Surface.ROTATION_0
        } else {
            (displayContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.rotation
        }

    private fun displayAxes(): Pair<Int, Int> = when (displayRotation()) {
        Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
    }

    fun start() {
        manager.unregisterListener(this)
        initialized = false
        lastTimestamp = 0L
        usingGyroscopeFallback = rotationVector == null
        val primary = rotationVector ?: gyroscope
        val registered = primary?.let {
            manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        } ?: false

        if (!registered && primary != gyroscope && gyroscope != null) {
            usingGyroscopeFallback = true
            manager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME)
        } else if (!registered) {
            onPose(0f, 0f, 0f)
        }
    }

    fun stop() {
        manager.unregisterListener(this)
        lastTimestamp = 0L
    }

    fun recenter() {
        baseYaw = filteredYaw
        basePitch = filteredPitch
        initialized = true
        onPose(0f, 0f, 0f)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            val (xAxis, yAxis) = displayAxes()
            SensorManager.remapCoordinateSystem(
                rotationMatrix,
                xAxis,
                yAxis,
                displayRotationMatrix
            )
            SensorManager.getOrientation(displayRotationMatrix, orientation)
            updateFiltered(
                radiansToDegrees(orientation[0]),
                radiansToDegrees(orientation[1]),
                radiansToDegrees(orientation[2]),
                event.timestamp
            )
        } else if (event.sensor.type == Sensor.TYPE_GYROSCOPE && usingGyroscopeFallback) {
            val previous = lastTimestamp
            lastTimestamp = event.timestamp
            if (previous == 0L) return
            val dt = ((event.timestamp - previous).toDouble() / 1_000_000_000.0)
                .coerceIn(0.0, 0.035).toFloat()
            val (displayX, displayY) = when (displayRotation()) {
                Surface.ROTATION_90 -> event.values[1] to -event.values[0]
                Surface.ROTATION_180 -> -event.values[0] to -event.values[1]
                Surface.ROTATION_270 -> -event.values[1] to event.values[0]
                else -> event.values[0] to event.values[1]
            }
            val gyroYaw = filteredYaw + radiansToDegrees(event.values[2] * dt)
            val gyroPitch = filteredPitch + radiansToDegrees(displayX * dt)
            val gyroRoll = filteredRoll + radiansToDegrees(displayY * dt)
            updateFiltered(gyroYaw, gyroPitch, gyroRoll, event.timestamp, alreadyFiltered = true)
        }
    }

    private fun updateFiltered(
        targetYaw: Float,
        targetPitch: Float,
        targetRoll: Float,
        timestamp: Long,
        alreadyFiltered: Boolean = false
    ) {
        val previous = lastTimestamp
        lastTimestamp = timestamp

        if (!initialized || previous == 0L) {
            filteredYaw = targetYaw
            filteredPitch = targetPitch
            filteredRoll = targetRoll
            baseYaw = filteredYaw
            basePitch = filteredPitch
            initialized = true
            publishPose()
            return
        }

        val dt = ((timestamp - previous).toDouble() / 1_000_000_000.0)
            .coerceIn(0.001, 0.08).toFloat()
        val alpha = if (alreadyFiltered) {
            0.28f
        } else {
            (dt / (SMOOTHING_SECONDS + dt)).coerceIn(0.04f, 0.42f)
        }

        filteredYaw = normalizeAngle(
            filteredYaw + shortestAngle(targetYaw - filteredYaw) * alpha
        )
        filteredPitch += (targetPitch - filteredPitch) * alpha
        filteredRoll += shortestAngle(targetRoll - filteredRoll) * alpha
        publishPose()
    }

    private fun publishPose() {
        yaw = normalizeAngle(filteredYaw - baseYaw)
        pitch = (filteredPitch - basePitch).coerceIn(-89f, 89f)
        roll = normalizeAngle(filteredRoll)
        // Do not rotate the whole canvas by a possibly noisy roll reading. It is the
        // main cause of the disorienting tilted/flipped image on some phone sensors.
        onPose(yaw, pitch, 0f)
    }

    private fun radiansToDegrees(value: Float): Float =
        value * 180f / PI.toFloat()

    private fun shortestAngle(value: Float): Float = normalizeAngle(value)

    private fun normalizeAngle(value: Float): Float {
        var result = value
        while (result > 180f) result -= 360f
        while (result < -180f) result += 360f
        return result
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val SMOOTHING_SECONDS = 0.115f
    }
}
