package com.soscreate.ar

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.PI

class HeadPoseTracker(
    context: Context,
    private val onPose: (yaw: Float, pitch: Float, roll: Float) -> Unit
) : SensorEventListener {

    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationVector = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gyroscope = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)

    private var initialized = false
    private var baseYaw = 0f
    private var basePitch = 0f
    private var baseRoll = 0f

    private var yaw = 0f
    private var pitch = 0f
    private var roll = 0f
    private var lastGyroTimestamp = 0L

    fun start() {
        initialized = false
        lastGyroTimestamp = 0L
        val sensor = rotationVector ?: gyroscope
        if (sensor != null) {
            manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        } else {
            onPose(0f, 0f, 0f)
        }
    }

    fun stop() {
        manager.unregisterListener(this)
    }

    fun recenter() {
        baseYaw = yaw
        basePitch = pitch
        baseRoll = roll
        initialized = true
        onPose(0f, 0f, 0f)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientation)
                yaw = radiansToDegrees(orientation[0])
                pitch = radiansToDegrees(orientation[1])
                roll = radiansToDegrees(orientation[2])
                publishPose()
            }
            Sensor.TYPE_GYROSCOPE -> {
                val previous = lastGyroTimestamp
                lastGyroTimestamp = event.timestamp
                if (previous != 0L) {
                    val dt = ((event.timestamp - previous).toDouble() / 1_000_000_000.0)
                        .coerceIn(0.0, 0.05)
                    yaw += radiansToDegrees((event.values[2] * dt).toFloat())
                    pitch += radiansToDegrees((event.values[1] * dt).toFloat())
                    roll += radiansToDegrees((event.values[0] * dt).toFloat())
                    publishPose()
                }
            }
        }
    }

    private fun publishPose() {
        if (!initialized) {
            baseYaw = yaw
            basePitch = pitch
            baseRoll = roll
            initialized = true
        }

        onPose(
            normalizeAngle(yaw - baseYaw),
            normalizeAngle(pitch - basePitch),
            normalizeAngle(roll - baseRoll)
        )
    }

    private fun radiansToDegrees(value: Float): Float =
        value * 180f / PI.toFloat()

    private fun normalizeAngle(value: Float): Float {
        var result = value
        while (result > 180f) result -= 360f
        while (result < -180f) result += 360f
        return result
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
