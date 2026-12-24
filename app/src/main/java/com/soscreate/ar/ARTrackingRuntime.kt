package com.soscreate.ar

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.core.content.ContextCompat
import java.util.concurrent.CopyOnWriteArrayList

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
        lastWorldPose = null
        lastPose = WorldAim(yaw, pitch)
        main.post { listeners.forEach { it.onTrackingPose(yaw, pitch, roll) } }
    }

    fun currentPose(): WorldAim = lastPose

    fun currentWorldPose(): WorldCameraPose? = lastWorldPose

    /**
     * ARCore may still provide world rays to the hand recognizer, but the visible scene
     * deliberately does not follow its yaw/roll or full room pose.
     */
    fun publishWorldPose(pose: WorldCameraPose) {
        lastWorldPose = null
        lastPose = WorldAim(0f, 0f)
    }

    fun publishFrame(bitmap: android.graphics.Bitmap) {
        main.post {
            val recipients = listeners.toList()
            if (recipients.isEmpty()) {
                if (!bitmap.isRecycled) bitmap.recycle()
            } else {
                recipients.forEach { it.onTrackingFrame(bitmap) }
            }
        }
    }

    fun publishInput(input: HandInput) {
        main.post { listeners.forEach { it.onTrackingInput(input) } }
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
        lastWorldPose = null
        context.stopService(Intent(context, HandTrackingForegroundService::class.java))
    }
}
