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
    private var baseRoll = 0f

    private var yaw = 0f
    private var pitch = 0f
    private var roll = 0f
    private var lastGyroTimestamp = 0L

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            displayContext.display?.rotation ?: Surface.ROTATION_0
        } else {
            (displayContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.rotation
        }
    }

    private fun displayAxes(): Pair<Int, Int> {
        return when (displayRotation()) {
            Surface.ROTATION_90 ->
                SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 ->
                SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 ->
                SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else ->
                SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
    }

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
                val (xAxis, yAxis) = displayAxes()
                SensorManager.remapCoordinateSystem(
                    rotationMatrix,
                    xAxis,
                    yAxis,
                    displayRotationMatrix
                )
                SensorManager.getOrientation(displayRotationMatrix, orientation)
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
                    val x = event.values[0]
                    val y = event.values[1]
                    val (displayX, displayY) = when (displayRotation()) {
                        Surface.ROTATION_90 -> y to -x
                        Surface.ROTATION_180 -> -x to -y
                        Surface.ROTATION_270 -> -y to x
                        else -> x to y
                    }
                    yaw += radiansToDegrees((event.values[2] * dt).toFloat())
                    pitch += radiansToDegrees((displayX * dt).toFloat())
                    roll += radiansToDegrees((displayY * dt).toFloat())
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
