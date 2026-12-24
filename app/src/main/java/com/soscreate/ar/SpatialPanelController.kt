package com.soscreate.ar

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.content.pm.PackageManager
import android.view.MotionEvent
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/** Hosts apps on app-owned public virtual displays and publishes their frames to the SBS renderer. */
object SpatialPanelController {
    const val PANEL_WIDTH = 1280
    const val PANEL_HEIGHT = 720
    const val MAX_WINDOWS = 3

    private data class PendingOpen(
        val activity: WeakReference<Activity>,
        val packageName: String,
        val title: String,
        val launchIntent: Intent,
        val onStatus: (String) -> Unit
    )

    private data class RuntimePanel(
        val window: VrSpatialWindow,
        val reader: ImageReader,
        val display: VirtualDisplay,
        @Volatile var lastFrameNs: Long = 0L
    )

    private val main = Handler(Looper.getMainLooper())
    private val panels = LinkedHashMap<Int, RuntimePanel>()
    private val frameListeners = CopyOnWriteArrayList<(List<VrSpatialWindow>) -> Unit>()
    @Volatile private var focusedDisplayId: Int? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null

    fun addFrameListener(listener: (List<VrSpatialWindow>) -> Unit) {
        frameListeners += listener
        main.post { listener(snapshot()) }
    }

    fun removeFrameListener(listener: (List<VrSpatialWindow>) -> Unit) {
        frameListeners -= listener
    }

    fun openApp(
        activity: Activity,
        packageName: String,
        title: String,
        headYaw: Float,
        headPitch: Float,
        cameraPose: WorldCameraPose? = null,
        onStatus: (String) -> Unit
    ) {
        context = activity.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onStatus("Окна без ADB поддерживаются начиная с Android 11")
            return
        }
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS)) {
            onStatus(
                "Прошивка телефона не поддерживает запуск Activity на дополнительных дисплеях. " +
                    "На этом устройстве произвольные приложения нельзя поместить в VR-окно без системных прав."
            )
            return
        }
        if (ARAccessibilityService.connectedService() == null) {
            onStatus(
                "Сначала один раз включи встроенную службу AR Headset Control в Настройки → " +
                    "Специальные возможности. Скачивать или подключать ADB-мост не нужно."
            )
            return
        }
        if (synchronized(panels) { panels.values.any { it.window.packageName == packageName } }) {
            onStatus("Это приложение уже открыто в VR-пространстве")
            return
        }
        if (synchronized(panels) { panels.size } >= MAX_WINDOWS) {
            onStatus("Лимит одновременно открытых окон — $MAX_WINDOWS. Закрой одно окно крестиком.")
            return
        }

        val launchIntent = activity.packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent == null) {
            onStatus("Не удалось найти стартовый экран приложения")
            return
        }
        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        )
        openPending(
            PendingOpen(WeakReference(activity), packageName, title, launchIntent, onStatus)
        )
    }

    private fun openPending(pending: PendingOpen) {
        val activity = pending.activity.get()
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            pending.onStatus("Экран AR уже закрыт")
            return
        }
        val currentCount = synchronized(panels) { panels.size }
        if (currentCount >= MAX_WINDOWS) {
            pending.onStatus("Лимит одновременно открытых окон — $MAX_WINDOWS")
            return
        }

        ensureImageThread()
        val reader = try {
            ImageReader.newInstance(PANEL_WIDTH, PANEL_HEIGHT, PixelFormat.RGBA_8888, 3)
        } catch (e: Throwable) {
            pending.onStatus("Не удалось создать буфер окна: ${e.message}")
            return
        }

        val displayManager = activity.getSystemService(DisplayManager::class.java)
        if (displayManager == null) {
            reader.close()
            pending.onStatus("Android не предоставляет службу виртуальных дисплеев")
            return
        }

        // PUBLIC + OWN_CONTENT_ONLY is intentionally untrusted and app-owned:
        // it does not mirror the phone screen and does not request privileged display flags.
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
            FLAG_SUPPORTS_TOUCH or
            FLAG_DESTROY_CONTENT_ON_REMOVAL

        val display = try {
            displayManager.createVirtualDisplay(
                "AR-${pending.packageName.takeLast(24)}",
                PANEL_WIDTH,
                PANEL_HEIGHT,
                220,
                reader.surface,
                flags
            )
        } catch (e: Throwable) {
            reader.close()
            pending.onStatus("Android отказал в создании виртуального экрана: ${e.message}")
            return
        }

        if (display == null) {
            reader.close()
            pending.onStatus("Android не создал виртуальный экран")
            return
        }

        val displayId = display.display.displayId
        val prefs = activity.getSharedPreferences("spatial_window_poses", Context.MODE_PRIVATE)
        val pose = prefs.getString("pose_${pending.packageName}", null)?.split(',')
        val savedScale = pose?.getOrNull(2)?.toFloatOrNull()
        val spread = when (currentCount) {
            0 -> 0f
            1 -> 18f
            else -> -18f
        }
        val window = VrSpatialWindow(
            displayId = displayId,
            packageName = pending.packageName,
            title = pending.title,
            bitmap = null,
            anchorYaw = spread,
            anchorPitch = 0f,
            scale = (savedScale ?: 1f).coerceIn(0.55f, 1.6f),
            distance = if (currentCount == 0) 2.25f else 2.45f,
            headLocked = true,
            worldAnchored = false
        )
        val runtime = RuntimePanel(window, reader, display)
        synchronized(panels) { panels[displayId] = runtime }

        reader.setOnImageAvailableListener({ source ->
            val now = SystemClock.elapsedRealtimeNanos()
            val image = runCatching { source.acquireLatestImage() }.getOrNull()
                ?: return@setOnImageAvailableListener
            try {
                if (now - runtime.lastFrameNs < 50_000_000L) {
                    return@setOnImageAvailableListener
                }
                runtime.lastFrameNs = now
                val bitmap = imageToBitmap(image) ?: return@setOnImageAvailableListener
                main.post {
                    val stillOpen = synchronized(panels) { panels[displayId] === runtime }
                    if (stillOpen) {
                        val old = runtime.window.bitmap
                        runtime.window.bitmap = bitmap
                        old?.takeIf { it !== bitmap && !it.isRecycled }?.recycle()
                        publish()
                    } else {
                        bitmap.recycle()
                    }
                }
            } finally {
                image.close()
            }
        }, imageHandler)

        try {
            val options = ActivityOptions.makeBasic().apply {
                setLaunchDisplayId(displayId)
            }
            activity.startActivity(pending.launchIntent, options.toBundle())
            focusedDisplayId = displayId
            publish()
            pending.onStatus("Окно «${pending.title}» запущено без ADB-моста")
        } catch (error: Throwable) {
            closeWindow(displayId)
            pending.onStatus(
                "Android не разрешил открыть это приложение на дополнительном экране: " +
                    (error.message ?: error.javaClass.simpleName)
            )
        }
    }

    private fun ensureImageThread() {
        if (imageThread?.isAlive == true) return
        imageThread = HandlerThread("AR-VR-Panel-Frames").apply { start() }
        imageHandler = Handler(imageThread!!.looper)
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        return try {
            val plane = image.planes.firstOrNull() ?: return null
            val pixelStride = plane.pixelStride.coerceAtLeast(4)
            val paddedWidth = (plane.rowStride / pixelStride).coerceAtLeast(image.width)
            val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            val buffer = plane.buffer.duplicate()
            buffer.rewind()
            padded.copyPixelsFromBuffer(buffer)
            if (paddedWidth == image.width) padded
            else Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
        } catch (_: Throwable) {
            null
        }
    }

    fun updatePose(displayId: Int, yaw: Float, pitch: Float, scale: Float, headLocked: Boolean,
        anchorX: Float = Float.NaN, anchorY: Float = Float.NaN, anchorZ: Float = Float.NaN) {
        val runtime = synchronized(panels) { panels[displayId] } ?: return
        runtime.window.anchorYaw = yaw
        runtime.window.anchorPitch = SpatialAnchorLogic.clampAnchorPitch(pitch)
        runtime.window.scale = scale.coerceIn(0.55f, 1.6f)
        runtime.window.headLocked = headLocked
        if (anchorX.isFinite() && anchorY.isFinite() && anchorZ.isFinite()) {
            runtime.window.anchorX = anchorX
            runtime.window.anchorY = anchorY
            runtime.window.anchorZ = anchorZ
            runtime.window.worldAnchored = !headLocked
        } else {
            runtime.window.worldAnchored = false
            runtime.window.anchorX = Float.NaN
            runtime.window.anchorY = Float.NaN
            runtime.window.anchorZ = Float.NaN
        }
        context?.getSharedPreferences("spatial_window_poses", Context.MODE_PRIVATE)
            ?.edit()
            ?.putString("pose_${runtime.window.packageName}", "$yaw,${runtime.window.anchorPitch},${runtime.window.scale},$headLocked")
            ?.apply()
        publish()
    }

    private var context: Context? = null

    fun focusDisplay(displayId: Int, onResult: ((String?) -> Unit)? = null) {
        focusedDisplayId = displayId
        onResult?.invoke(null)
    }

    fun focusedDisplay(): Int? = focusedDisplayId

    fun injectTouch(displayId: Int, action: Int, normalizedX: Float, normalizedY: Float) {
        val x = normalizedX.coerceIn(0f, 1f) * (PANEL_WIDTH - 1)
        val y = normalizedY.coerceIn(0f, 1f) * (PANEL_HEIGHT - 1)
        ARAccessibilityService.injectTouch(displayId, action, x, y)
    }

    fun tap(displayId: Int, normalizedX: Float, normalizedY: Float) {
        focusedDisplayId = displayId
        val x = normalizedX.coerceIn(0f, 1f) * (PANEL_WIDTH - 1)
        val y = normalizedY.coerceIn(0f, 1f) * (PANEL_HEIGHT - 1)
        ARAccessibilityService.dispatchTap(displayId, x, y)
    }

    fun sendText(displayId: Int, text: String) {
        if (text.isEmpty()) return
        ARAccessibilityService.sendText(displayId, text)
    }

    fun sendKey(displayId: Int, keyCode: Int, metaState: Int = 0) {
        ARAccessibilityService.sendKey(displayId, keyCode)
    }

    fun closeWindow(displayId: Int) {
        val runtime = synchronized(panels) { panels.remove(displayId) } ?: return
        runtime.reader.setOnImageAvailableListener(null, null)
        runCatching { runtime.display.release() }
        runCatching { runtime.reader.close() }
        runtime.window.bitmap?.let { if (!it.isRecycled) it.recycle() }
        runtime.window.bitmap = null
        if (focusedDisplayId == displayId) {
            focusedDisplayId = synchronized(panels) { panels.keys.lastOrNull() }
        }
        publish()
    }

    fun closeAll() {
        val ids = synchronized(panels) { panels.keys.toList() }
        ids.forEach { closeWindow(it) }
        imageThread?.quitSafely()
        imageThread = null
        imageHandler = null
    }

    private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
    private const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8

    private fun snapshot(): List<VrSpatialWindow> = synchronized(panels) {
        panels.values.map { it.window }
    }

    private fun publish() {
        val current = snapshot()
        main.post { frameListeners.forEach { listener -> runCatching { listener(current) } } }
    }
}
