package com.soscreate.ar

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import kotlin.math.PI

/** Full 3DoF inertial fallback plus a timestamped history for camera-to-room hand rays. */
class HeadPoseTracker(
    context: Context,
    private val onPose: (yaw: Float, pitch: Float, roll: Float) -> Unit,
    private val displayRotationOverride: Int? = null
) : SensorEventListener {

    private data class TimedPose(val timeMs: Long, val yaw: Float, val pitch: Float)

    private val displayContext = context
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    // Pitch-only tracking does not need magnetometer-based absolute yaw. Prefer the
    // game rotation vector (gyro + accelerometer) to avoid magnetic-field disturbances;
    // fall back to the full rotation vector on devices without it.
    private val rotationVector = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        ?: manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gyroscope = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val rotationMatrix = FloatArray(9)
    private val displayRotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private val poseHistory = ArrayDeque<TimedPose>()

    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private var initialized = false
    private var baseYaw = 0f
    private var basePitch = 0f
    private var baseRoll = 0f
    private var filteredYaw = 0f
    private var filteredPitch = 0f
    private var filteredRoll = 0f
    private var yaw = 0f
    private var pitch = 0f
    private var roll = 0f
    private var lastTimestamp = 0L
    private var usingGyroscopeFallback = false
    @Volatile private var pitchTrackingEnabled = false
    @Volatile private var fullTrackingEnabled = false

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int = displayRotationOverride ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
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

    @Synchronized
    fun poseAt(captureTimeMs: Long): WorldAim? {
        if (poseHistory.isEmpty()) return null
        val first = poseHistory.first()
        val last = poseHistory.last()
        if (captureTimeMs <= first.timeMs) {
            return if (first.timeMs - captureTimeMs <= MAX_HISTORY_EDGE_MS) {
                WorldAim(first.yaw, first.pitch)
            } else null
        }
        if (captureTimeMs >= last.timeMs) {
            return if (captureTimeMs - last.timeMs <= MAX_EXTRAPOLATION_MS) {
                WorldAim(last.yaw, last.pitch)
            } else null
        }

        var before = first
        for (after in poseHistory) {
            if (after.timeMs >= captureTimeMs) {
                val span = (after.timeMs - before.timeMs).coerceAtLeast(1L).toFloat()
                val weight = ((captureTimeMs - before.timeMs).toFloat() / span).coerceIn(0f, 1f)
                return WorldAim(
                    normalizeAngle(before.yaw + shortestAngle(after.yaw - before.yaw) * weight),
                    before.pitch + (after.pitch - before.pitch) * weight
                )
            }
            before = after
        }
        return WorldAim(last.yaw, last.pitch)
    }

    fun start() {
        manager.unregisterListener(this)
        sensorThread?.quitSafely()
        sensorThread = HandlerThread("AR-HeadPitch-Sensors").apply { start() }
        sensorHandler = Handler(sensorThread!!.looper)
        initialized = false
        lastTimestamp = 0L
        synchronized(this) { poseHistory.clear() }
        if (fullTrackingEnabled || pitchTrackingEnabled) registerSensors()
        else {
            onPose(0f, 0f, 0f)
            addPose(SystemClock.elapsedRealtime())
        }
    }

    /** Enables the complete inertial head orientation used while ARCore is unavailable. */
    fun setFullTrackingEnabled(enabled: Boolean) {
        if (fullTrackingEnabled == enabled) return
        fullTrackingEnabled = enabled
        val change = Runnable { refreshSensorRegistration() }
        val handler = sensorHandler
        if (handler != null) handler.post(change) else change.run()
    }

    /** The keyboard can request pitch tracking, but it does not disable full 3DoF tracking. */
    fun setPitchTrackingEnabled(enabled: Boolean) {
        if (pitchTrackingEnabled == enabled) return
        pitchTrackingEnabled = enabled
        if (fullTrackingEnabled) return
        val change = Runnable { refreshSensorRegistration() }
        val handler = sensorHandler
        if (handler != null) handler.post(change) else change.run()
    }

    private fun refreshSensorRegistration() {
        manager.unregisterListener(this)
        initialized = false
        lastTimestamp = 0L
        synchronized(this) { poseHistory.clear() }
        if (fullTrackingEnabled || pitchTrackingEnabled) {
            registerSensors()
        } else {
            filteredYaw = 0f
            filteredPitch = 0f
            filteredRoll = 0f
            baseYaw = 0f
            basePitch = 0f
            baseRoll = 0f
            yaw = 0f
            pitch = 0f
            roll = 0f
            addPose(SystemClock.elapsedRealtime())
            onPose(0f, 0f, 0f)
        }
    }

    private fun registerSensors() {
        val handler = sensorHandler ?: return
        usingGyroscopeFallback = rotationVector == null
        val primary = rotationVector ?: gyroscope
        val registered = primary?.let {
            manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
        } ?: false

        if (!registered && primary != gyroscope && gyroscope != null) {
            usingGyroscopeFallback = true
            manager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME, handler)
        } else if (!registered) {
            onPose(0f, 0f, 0f)
            addPose(SystemClock.elapsedRealtime())
        }
    }

    fun stop() {
        manager.unregisterListener(this)
        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null
        lastTimestamp = 0L
    }

    fun recenter() {
        if (fullTrackingEnabled) {
            baseYaw = filteredYaw
            basePitch = filteredPitch
            baseRoll = filteredRoll
            initialized = true
        } else if (pitchTrackingEnabled) {
            basePitch = filteredPitch
            initialized = true
        }
        synchronized(this) { poseHistory.clear() }
        publishPose(SystemClock.elapsedRealtimeNanos())
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!fullTrackingEnabled && !pitchTrackingEnabled) return

        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR ||
            event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR
        ) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            val (xAxis, yAxis) = displayAxes()
            SensorManager.remapCoordinateSystem(rotationMatrix, xAxis, yAxis, displayRotationMatrix)
            SensorManager.getOrientation(displayRotationMatrix, orientation)
            if (fullTrackingEnabled) {
                updateFullPose(
                    radiansToDegrees(orientation[0]),
                    radiansToDegrees(orientation[1]),
                    radiansToDegrees(orientation[2]),
                    event.timestamp
                )
            } else {
                updatePitchOnly(radiansToDegrees(orientation[1]), event.timestamp)
            }
        } else if (event.sensor.type == Sensor.TYPE_GYROSCOPE && usingGyroscopeFallback) {
            val previous = lastTimestamp
            if (previous == 0L) {
                lastTimestamp = event.timestamp
                return
            }
            val dt = ((event.timestamp - previous).toDouble() / 1_000_000_000.0)
                .coerceIn(0.0, 0.035).toFloat()
            val verticalAxis = when (displayRotation()) {
                Surface.ROTATION_90 -> event.values[1]
                Surface.ROTATION_180 -> -event.values[0]
                Surface.ROTATION_270 -> -event.values[1]
                else -> event.values[0]
            }
            updatePitchOnly(
                filteredPitch + radiansToDegrees(verticalAxis * dt),
                event.timestamp,
                alreadyIntegrated = true
            )
        }
    }

    private fun updateFullPose(targetYaw: Float, targetPitch: Float, targetRoll: Float, timestamp: Long) {
        val normalizedYaw = normalizeAngle(targetYaw)
        val normalizedRoll = normalizeAngle(targetRoll)
        val previous = lastTimestamp
        lastTimestamp = timestamp
        if (!initialized || previous == 0L) {
            filteredYaw = normalizedYaw
            filteredPitch = targetPitch
            filteredRoll = normalizedRoll
            baseYaw = normalizedYaw
            basePitch = targetPitch
            baseRoll = normalizedRoll
            initialized = true
            publishPose(timestamp)
            return
        }

        val dt = ((timestamp - previous).toDouble() / 1_000_000_000.0)
            .coerceIn(0.001, 0.08).toFloat()
        val alpha = (dt / (0.055f + dt)).coerceIn(0.10f, 0.72f)
        val yawDelta = HeadPoseStability.stabilizeDelta(
            shortestAngle(normalizedYaw - filteredYaw),
            dt,
            deadbandDegrees = 0.12f,
            maximumDegreesPerSecond = 480f
        )
        val pitchDelta = HeadPoseStability.stabilizeDelta(
            targetPitch - filteredPitch,
            dt,
            deadbandDegrees = 0.16f,
            maximumDegreesPerSecond = 320f
        )
        val rollDelta = HeadPoseStability.stabilizeDelta(
            shortestAngle(normalizedRoll - filteredRoll),
            dt,
            deadbandDegrees = 0.14f,
            maximumDegreesPerSecond = 360f
        )
        filteredYaw = normalizeAngle(filteredYaw + yawDelta * alpha)
        filteredPitch += pitchDelta * alpha
        filteredRoll = normalizeAngle(filteredRoll + rollDelta * alpha)
        publishPose(timestamp)
    }

    private fun updatePitchOnly(
        targetPitch: Float,
        timestamp: Long,
        alreadyIntegrated: Boolean = false
    ) {
        val previous = lastTimestamp
        lastTimestamp = timestamp
        if (!initialized || previous == 0L) {
            filteredPitch = targetPitch
            basePitch = targetPitch
            initialized = true
            publishPose(timestamp)
            return
        }

        val dt = ((timestamp - previous).toDouble() / 1_000_000_000.0)
            .coerceIn(0.001, 0.08).toFloat()
        val alpha = if (alreadyIntegrated) 0.34f
            else (dt / (0.075f + dt)).coerceIn(0.08f, 0.65f)
        val delta = HeadPoseStability.stabilizeDelta(
            targetPitch - filteredPitch,
            dt,
            deadbandDegrees = 0.18f,
            maximumDegreesPerSecond = 260f
        )
        filteredPitch += delta * alpha
        publishPose(timestamp)
    }

    private fun publishPose(timestampNs: Long) {
        if (fullTrackingEnabled) {
            yaw = shortestAngle(filteredYaw - baseYaw)
            pitch = (filteredPitch - basePitch).coerceIn(-85f, 85f)
            roll = shortestAngle(filteredRoll - baseRoll)
        } else {
            yaw = 0f
            pitch = if (pitchTrackingEnabled) (filteredPitch - basePitch).coerceIn(-75f, 75f) else 0f
            roll = 0f
        }
        addPose(timestampNs / 1_000_000L)
        onPose(yaw, pitch, roll)
    }

    @Synchronized
    private fun addPose(timeMs: Long) {
        if (poseHistory.lastOrNull()?.timeMs == timeMs) {
            poseHistory.removeLast()
        }
        poseHistory.addLast(TimedPose(timeMs, yaw, pitch))
        while (poseHistory.size > MAX_HISTORY_SAMPLES ||
            (poseHistory.isNotEmpty() && timeMs - poseHistory.first().timeMs > MAX_HISTORY_MS)
        ) {
            poseHistory.removeFirst()
        }
    }

    private fun radiansToDegrees(value: Float): Float = value * 180f / PI.toFloat()
    private fun shortestAngle(value: Float): Float = normalizeAngle(value)

    private fun normalizeAngle(value: Float): Float {
        var result = value
        while (result > 180f) result -= 360f
        while (result < -180f) result += 360f
        return result
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val MAX_HISTORY_MS = 850L
        const val MAX_EXTRAPOLATION_MS = 120L
        const val MAX_HISTORY_EDGE_MS = 100L
        const val MAX_HISTORY_SAMPLES = 160
    }
}
