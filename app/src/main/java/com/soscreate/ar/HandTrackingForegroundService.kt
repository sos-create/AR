package com.soscreate.ar

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.lifecycle.LifecycleService

/**
 * Keeps phone-camera hand tracking alive while Android shows one of the app windows on a
 * virtual display. Started only from the visible AR Space activity, while camera permission
 * has already been granted. CameraX is bound to this service lifecycle, not the VR Activity.
 */
class HandTrackingForegroundService : LifecycleService() {

    private var tracker: HeadPoseTracker? = null
    private var cameraFeed: CameraFeed? = null
    private var started = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!started) {
            val rotation = intent?.getIntExtra(EXTRA_DISPLAY_ROTATION, android.view.Surface.ROTATION_0)
                ?: android.view.Surface.ROTATION_0
            try {
                startTrackingForeground()
                startTracking(rotation)
                started = true
            } catch (error: SecurityException) {
                ARTrackingRuntime.publishCameraStatus("Android запретил фоновую камеру: ${error.message}")
                stopSelf()
            } catch (error: Exception) {
                ARTrackingRuntime.publishCameraStatus("Не удалось запустить отслеживание рук: ${error.message}")
                stopSelf()
            }
        }
        return Service.START_STICKY
    }

    private fun startTrackingForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "AR Headset · отслеживание рук", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Камера продолжает отслеживать жесты, пока открыты VR-окна." }
            )
        }
        val open = PendingIntent.getActivity(
            this, 12, Intent(this, ARSpaceActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("AR Headset: отслеживание рук активно")
            .setContentText("Жесты работают поверх окон приложений в VR-пространстве")
            .setContentIntent(open)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startTracking(rotation: Int) {
        val head = HeadPoseTracker(this, { yaw, pitch, roll ->
            ARTrackingRuntime.publishPose(yaw, pitch, roll)
        }, displayRotationOverride = rotation)
        tracker = head
        ARTrackingRuntime.setRecenterAction { head.recenter() }
        head.start()

        cameraFeed = CameraFeed(
            context = this,
            lifecycleOwner = this,
            onFrame = ARTrackingRuntime::publishFrame,
            onHandInput = ARTrackingRuntime::publishInput,
            onStatus = ARTrackingRuntime::publishCameraStatus,
            onGestureStatus = ARTrackingRuntime::publishGestureStatus,
            headPoseAt = { timeMs -> head.poseAt(timeMs) },
            displayRotationOverride = rotation
        ).also { it.start() }
    }

    override fun onDestroy() {
        cameraFeed?.close()
        cameraFeed = null
        tracker?.stop()
        tracker = null
        ARTrackingRuntime.setRecenterAction(null)
        started = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    companion object {
        const val EXTRA_DISPLAY_ROTATION = "ar_tracking_display_rotation"
        private const val CHANNEL_ID = "ar_tracking_camera"
        private const val NOTIFICATION_ID = 4211
    }
}
