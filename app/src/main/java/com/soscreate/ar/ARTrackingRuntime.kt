package com.soscreate.ar

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.core.content.ContextCompat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Main-thread fan-out from the foreground camera service to the currently visible VR scene. */
object ARTrackingRuntime {
    interface Listener {
        fun onTrackingFrame(bitmap: android.graphics.Bitmap)
        fun onTrackingInput(input: HandInput)
        fun onTrackingPose(yaw: Float, pitch: Float, roll: Float)
        fun onTrackingWorldPose(pose: WorldCameraPose) {}
        fun onTrackingCameraStatus(status: String)
        fun onTrackingGestureStatus(status: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()
    // Camera frames are disposable snapshots. Keep only the newest frame while the UI
    // thread is busy instead of queuing an unbounded stream of stale bitmaps.
    private val pendingFrame = AtomicReference<android.graphics.Bitmap?>(null)
    private val frameDispatchScheduled = AtomicBoolean(false)
    private data class PoseUpdate(val yaw: Float, val pitch: Float, val roll: Float)
    private val pendingPose = AtomicReference<PoseUpdate?>(null)
    private val poseDispatchScheduled = AtomicBoolean(false)
    private val pendingWorldPose = AtomicReference<WorldCameraPose?>(null)
    private val worldPoseDispatchScheduled = AtomicBoolean(false)
    private val pendingInput = AtomicReference<HandInput?>(null)
    private val inputDispatchScheduled = AtomicBoolean(false)

    @Volatile private var lastPose = WorldAim(0f, 0f)
    @Volatile private var lastWorldPose: WorldCameraPose? = null
    @Volatile private var recenterRequest: (() -> Unit)? = null
    @Volatile private var pitchTrackingRequest: ((Boolean) -> Unit)? = null
    @Volatile private var keyboardPitchTrackingEnabled = false

    fun addListener(listener: Listener) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun publishPose(yaw: Float, pitch: Float, roll: Float) {
        // The sensor tracker runs alongside ARCore for keyboard pitch fallback. It must
        // never overwrite a recent visual-inertial 6DoF pose, but it takes over once that
        // camera pose becomes stale.
        val currentWorld = lastWorldPose
        if (currentWorld != null) {
            if (android.os.SystemClock.elapsedRealtime() - currentWorld.timeMs <= 350L) return
            clearWorldPose()
        }
        lastPose = WorldAim(yaw, pitch)
        pendingPose.set(PoseUpdate(yaw, pitch, roll))
        dispatchLatestPose()
    }

    private fun dispatchLatestPose() {
        if (!poseDispatchScheduled.compareAndSet(false, true)) return
        val posted = main.post {
            val pose = pendingPose.getAndSet(null)
            if (pose != null) {
                if (lastWorldPose == null) {
                    listeners.forEach { it.onTrackingPose(pose.yaw, pose.pitch, pose.roll) }
                } else {
                    val world = lastWorldPose
                    if (world != null) listeners.forEach { it.onTrackingWorldPose(world) }
                }
            }
            poseDispatchScheduled.set(false)
            if (pendingPose.get() != null) dispatchLatestPose()
        }
        if (!posted) {
            poseDispatchScheduled.set(false)
            pendingPose.set(null)
        }
    }

    fun currentPose(): WorldAim = lastPose

    fun currentWorldPose(): WorldCameraPose? {
        val pose = lastWorldPose ?: return null
        if (android.os.SystemClock.elapsedRealtime() - pose.timeMs > 350L) {
            clearWorldPose()
            return null
        }
        return pose
    }

    /** Publishes full visual-inertial position and rotation for room-anchored windows. */
    fun publishWorldPose(pose: WorldCameraPose) {
        lastWorldPose = pose
        lastPose = pose.toAim()
        pendingWorldPose.set(pose)
        dispatchLatestWorldPose()
    }

    private fun dispatchLatestWorldPose() {
        if (!worldPoseDispatchScheduled.compareAndSet(false, true)) return
        val posted = main.post {
            val pose = pendingWorldPose.getAndSet(null)
            if (pose != null) listeners.forEach { it.onTrackingWorldPose(pose) }
            worldPoseDispatchScheduled.set(false)
            if (pendingWorldPose.get() != null) dispatchLatestWorldPose()
        }
        if (!posted) {
            worldPoseDispatchScheduled.set(false)
            pendingWorldPose.set(null)
        }
    }

    /** Called when ARCore loses tracking or falls back to the sensor-only camera pipeline. */
    fun clearWorldPose() {
        lastWorldPose = null
        pendingWorldPose.set(null)
        // Do not publish a fake zero-angle pose during ARCore fallback.
    }

    fun publishFrame(bitmap: android.graphics.Bitmap) {
        val replaced = pendingFrame.getAndSet(bitmap)
        if (replaced != null && replaced !== bitmap && !replaced.isRecycled) replaced.recycle()
        dispatchLatestFrame()
    }

    private fun dispatchLatestFrame() {
        if (!frameDispatchScheduled.compareAndSet(false, true)) return
        val posted = main.post {
            val bitmap = pendingFrame.getAndSet(null)
            if (bitmap != null) {
                val recipients = listeners.toList()
                if (recipients.isEmpty()) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                } else {
                    recipients.forEach { it.onTrackingFrame(bitmap) }
                }
            }
            frameDispatchScheduled.set(false)
            // A newer frame may have arrived while the previous one was being delivered.
            if (pendingFrame.get() != null) dispatchLatestFrame()
        }
        if (!posted) {
            frameDispatchScheduled.set(false)
            pendingFrame.getAndSet(null)?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    fun publishInput(input: HandInput) {
        pendingInput.set(input)
        dispatchLatestInput()
    }

    private fun dispatchLatestInput() {
        if (!inputDispatchScheduled.compareAndSet(false, true)) return
        val posted = main.post {
            val input = pendingInput.getAndSet(null)
            if (input != null) listeners.forEach { it.onTrackingInput(input) }
            inputDispatchScheduled.set(false)
            if (pendingInput.get() != null) dispatchLatestInput()
        }
        if (!posted) {
            inputDispatchScheduled.set(false)
            pendingInput.set(null)
        }
    }

    fun publishCameraStatus(status: String) {
        main.post { listeners.forEach { it.onTrackingCameraStatus(status) } }
    }

    fun publishGestureStatus(status: String) {
        main.post { listeners.forEach { it.onTrackingGestureStatus(status) } }
    }

    fun setRecenterAction(action: (() -> Unit)?) {
        recenterRequest = action
    }

    fun setPitchTrackingAction(action: ((Boolean) -> Unit)?) {
        pitchTrackingRequest = action
        // Apply the current UI state immediately when the foreground service starts.
        action?.invoke(keyboardPitchTrackingEnabled)
    }

    fun setKeyboardPitchTracking(enabled: Boolean) {
        keyboardPitchTrackingEnabled = enabled
        main.post { pitchTrackingRequest?.invoke(enabled) }
    }

    fun recenter() {
        main.post { recenterRequest?.invoke() }
    }

    fun start(context: Context, displayRotation: Int, useArCore: Boolean = false) {
        val intent = Intent(context, HandTrackingForegroundService::class.java)
            .putExtra(HandTrackingForegroundService.EXTRA_DISPLAY_ROTATION, displayRotation)
            .putExtra(HandTrackingForegroundService.EXTRA_USE_ARCORE, useArCore)
        ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
        clearWorldPose()
        context.stopService(Intent(context, HandTrackingForegroundService::class.java))
    }
}
