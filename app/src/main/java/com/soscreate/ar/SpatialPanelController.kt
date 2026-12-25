package com.soscreate.ar

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import java.util.concurrent.CopyOnWriteArrayList

/** Hosts apps on trusted shell-owned virtual displays and publishes their frames to the SBS renderer. */
object SpatialPanelController {
    const val PANEL_WIDTH = 1280
    const val PANEL_HEIGHT = 720
    const val MAX_WINDOWS = 3

    private data class RuntimePanel(
        val window: VrSpatialWindow,
        val reader: ImageReader,
        val bridge: IVrPanelHost,
        @Volatile var lastFrameNs: Long = 0L,
        @Volatile var touchDownTimeMs: Long = 0L
    )

    private val main = Handler(Looper.getMainLooper())
    private val panels = LinkedHashMap<Int, RuntimePanel>()
    private val pendingPoseSaves = HashMap<Int, Runnable>()
    private val frameListeners = CopyOnWriteArrayList<(List<VrSpatialWindow>) -> Unit>()
    @Volatile private var focusedDisplayId: Int? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null
    @Volatile private var context: Context? = null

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
            onStatus("Для пространственных окон нужен Android 11 или новее")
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
        val component = launchIntent?.component
        if (launchIntent == null || component == null) {
            onStatus("Android не предоставил стартовую Activity для этого приложения")
            return
        }

        // The old implementation bypassed the already-implemented shell bridge and
        // tried launching third-party apps on an untrusted app-owned virtual display.
        VrBridgeManager.ensureStarted(activity) { bridgeError ->
            if (bridgeError != null) {
                onStatus("Сначала подключи встроенный системный мост Android. " + bridgeError)
                return@ensureStarted
            }
            val binder = VrBridgeProvider.currentBinder()
            val bridge = binder?.takeIf { it.isBinderAlive }?.let(IVrPanelHost.Stub::asInterface)
            if (bridge == null || !bridge.asBinder().isBinderAlive) {
                onStatus("Системный мост потерял соединение. Подключи его заново в настройках AR.")
                return@ensureStarted
            }
            openAppOnBridge(
                activity, bridge, packageName, title, component.className,
                headYaw, headPitch, cameraPose, onStatus
            )
        }
    }

    private fun openAppOnBridge(
        activity: Activity,
        bridge: IVrPanelHost,
        packageName: String,
        title: String,
        activityName: String,
        headYaw: Float,
        headPitch: Float,
        cameraPose: WorldCameraPose?,
        onStatus: (String) -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            onStatus("Экран AR уже закрыт")
            return
        }
        val currentCount = synchronized(panels) { panels.size }
        if (currentCount >= MAX_WINDOWS) {
            onStatus("Лимит одновременно открытых окон — $MAX_WINDOWS")
            return
        }
        if (synchronized(panels) { panels.values.any { it.window.packageName == packageName } }) {
            onStatus("Это приложение уже открыто в VR-пространстве")
            return
        }

        ensureImageThread()
        val reader = try {
            ImageReader.newInstance(PANEL_WIDTH, PANEL_HEIGHT, PixelFormat.RGBA_8888, 3)
        } catch (error: Throwable) {
            onStatus("Не удалось создать буфер окна: " + (error.message ?: error.javaClass.simpleName))
            return
        }

        val displayId = try {
            bridge.createDisplay(
                "AR-" + packageName.takeLast(24),
                PANEL_WIDTH,
                PANEL_HEIGHT,
                220,
                reader.surface
            )
        } catch (error: Throwable) {
            reader.close()
            onStatus("Системный мост не смог создать VR-экран: " + (error.message ?: error.javaClass.simpleName))
            return
        }
        if (displayId < 0) {
            val detail = runCatching { bridge.lastError() }.getOrNull().orEmpty()
            reader.close()
            onStatus("Android отказал в создании доверенного дисплея: " + detail.ifBlank { "неизвестная ошибка" })
            return
        }

        val prefs = activity.getSharedPreferences("spatial_window_poses", Context.MODE_PRIVATE)
        val savedPose = prefs.getString("pose_" + packageName, null)?.split(',')
        val savedScale = savedPose?.getOrNull(2)?.toFloatOrNull()
        val spread = when (currentCount) {
            0 -> 0f
            1 -> 18f
            else -> -18f
        }
        val distance = if (currentCount == 0) 2.25f else 2.45f
        val localDirection = CameraRayGeometry.direction(WorldAim(spread, 0f))
        val worldDirection = cameraPose?.rotate(localDirection)
        val window = VrSpatialWindow(
            displayId = displayId,
            packageName = packageName,
            title = title,
            bitmap = null,
            anchorYaw = if (cameraPose != null) cameraPose.yaw + spread else headYaw + spread,
            anchorPitch = if (cameraPose != null) cameraPose.pitch else headPitch,
            scale = (savedScale ?: 1f).coerceIn(0.55f, 1.6f),
            distance = distance,
            headLocked = cameraPose == null,
            worldAnchored = cameraPose != null,
            anchorX = if (cameraPose != null && worldDirection != null) cameraPose.x + worldDirection.x * distance else Float.NaN,
            anchorY = if (cameraPose != null && worldDirection != null) cameraPose.y + worldDirection.y * distance else Float.NaN,
            anchorZ = if (cameraPose != null && worldDirection != null) cameraPose.z + worldDirection.z * distance else Float.NaN
        )
        val runtime = RuntimePanel(window, reader, bridge)
        synchronized(panels) { panels[displayId] = runtime }

        reader.setOnImageAvailableListener({ source ->
            val image = runCatching { source.acquireLatestImage() }.getOrNull()
                ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.elapsedRealtimeNanos()
                if (now - runtime.lastFrameNs < 50_000_000L) return@setOnImageAvailableListener
                val bitmap = imageToBitmap(image) ?: return@setOnImageAvailableListener
                runtime.lastFrameNs = now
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

        val launchError = try {
            bridge.launch(displayId, packageName, activityName).orEmpty()
        } catch (error: Throwable) {
            error.message ?: error.javaClass.simpleName
        }
        if (launchError.isNotBlank()) {
            closeWindow(displayId)
            onStatus("Android не запустил приложение на VR-экране: " + launchError)
            return
        }

        focusedDisplayId = displayId
        runCatching { bridge.focusDisplay(displayId) }
        publish()
        onStatus("Запрос передан Android. Проверяю появление изображения приложения…")
        main.postDelayed({
            val stillOpen = synchronized(panels) { panels[displayId] === runtime }
            if (!stillOpen) return@postDelayed
            if (runtime.lastFrameNs == 0L) {
                onStatus("Android принял запуск, но VR-экран пока не отдаёт кадры. Возможно, прошивка или само приложение блокирует дополнительные дисплеи.")
            } else {
                onStatus("Кадры окна «" + title + "» поступают в VR-пространство.")
            }
        }, 2800L)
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
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { updatePose(displayId,yaw,pitch,scale,headLocked,anchorX,anchorY,anchorZ) }
            return
        }
        val runtime = synchronized(panels) { panels[displayId] } ?: return
        runtime.window.anchorYaw=yaw
        runtime.window.anchorPitch=SpatialAnchorLogic.clampAnchorPitch(pitch)
        runtime.window.scale=scale.coerceIn(0.55f,1.6f)
        runtime.window.headLocked=headLocked
        if(anchorX.isFinite()&&anchorY.isFinite()&&anchorZ.isFinite()&&!headLocked){
            runtime.window.anchorX=anchorX;runtime.window.anchorY=anchorY;runtime.window.anchorZ=anchorZ
            runtime.window.worldAnchored=true
        }else{
            runtime.window.worldAnchored=false
            runtime.window.anchorX=Float.NaN;runtime.window.anchorY=Float.NaN;runtime.window.anchorZ=Float.NaN
        }
        schedulePoseSave(runtime)
    }

    private fun schedulePoseSave(runtime: RuntimePanel) {
        val id=runtime.window.displayId
        pendingPoseSaves.remove(id)?.let(main::removeCallbacks)
        val task=Runnable {
            if(synchronized(panels){panels[id]===runtime}) persistPose(runtime)
            pendingPoseSaves.remove(id)
        }
        pendingPoseSaves[id]=task
        main.postDelayed(task,350L)
    }

    private fun persistPose(runtime: RuntimePanel) {
        val w=runtime.window
        context?.getSharedPreferences("spatial_window_poses",Context.MODE_PRIVATE)?.edit()
            ?.putString("pose_"+w.packageName,w.anchorYaw.toString()+","+w.anchorPitch+","+w.scale+","+w.headLocked)
            ?.apply()
    }

    fun focusDisplay(displayId: Int, onResult: ((String?) -> Unit)? = null) {
        val runtime = synchronized(panels) { panels[displayId] }
        val error = runtime?.let { runCatching { it.bridge.focusDisplay(displayId) }.getOrNull() }
        focusedDisplayId = displayId
        onResult?.invoke(error?.takeIf { it.isNotBlank() })
    }

    fun focusedDisplay(): Int? = focusedDisplayId

    fun injectTouch(displayId: Int, action: Int, normalizedX: Float, normalizedY: Float) {
        val runtime = synchronized(panels) { panels[displayId] } ?: return
        val x = normalizedX.coerceIn(0f, 1f) * (PANEL_WIDTH - 1)
        val y = normalizedY.coerceIn(0f, 1f) * (PANEL_HEIGHT - 1)
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) runtime.touchDownTimeMs = now
        val downTime = runtime.touchDownTimeMs.takeIf { it > 0L } ?: now
        val result = runCatching {
            runtime.bridge.injectTouch(displayId, action, x, y, downTime)
        }.getOrElse { it.message ?: "ошибка системного ввода" }
        if (result.isNotBlank()) {
            ARAccessibilityService.injectTouch(displayId, action, x, y)
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            runtime.touchDownTimeMs = 0L
        }
    }

    fun tap(displayId: Int, normalizedX: Float, normalizedY: Float) {
        focusedDisplayId = displayId
        injectTouch(displayId, MotionEvent.ACTION_DOWN, normalizedX, normalizedY)
        main.postDelayed({
            injectTouch(displayId, MotionEvent.ACTION_UP, normalizedX, normalizedY)
        }, 45L)
    }

    fun sendText(displayId: Int, text: String) {
        if (text.isEmpty()) return
        val runtime = synchronized(panels) { panels[displayId] } ?: return
        val result = text.chunked(200).firstNotNullOfOrNull { part ->
            runCatching { runtime.bridge.injectText(displayId, part) }
                .getOrElse { it.message ?: "ошибка ввода текста" }
                .takeIf { it.isNotBlank() }
        }
        if (result != null) ARAccessibilityService.sendText(displayId, text)
    }

    fun sendKey(displayId: Int, keyCode: Int, metaState: Int = 0) {
        val runtime = synchronized(panels) { panels[displayId] } ?: return
        val now = SystemClock.uptimeMillis()
        val down = runCatching {
            runtime.bridge.injectKey(displayId, KeyEvent.ACTION_DOWN, keyCode, metaState, 0, now)
        }.getOrElse { it.message ?: "ошибка клавиши" }
        if (down.isBlank()) {
            runCatching {
                runtime.bridge.injectKey(displayId, KeyEvent.ACTION_UP, keyCode, metaState, 0, now)
            }
        } else {
            ARAccessibilityService.sendKey(displayId, keyCode)
        }
    }

    fun closeWindow(displayId: Int) {
        val runtime = synchronized(panels) { panels.remove(displayId) } ?: return
        pendingPoseSaves.remove(displayId)?.let { task ->
            main.removeCallbacks(task)
            persistPose(runtime)
        }
        runtime.reader.setOnImageAvailableListener(null, null)
        runCatching { runtime.bridge.releaseDisplay(displayId) }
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

    private fun snapshot(): List<VrSpatialWindow> = synchronized(panels) {
        panels.values.map { it.window }
    }

    private fun publish() {
        val current = snapshot()
        main.post { frameListeners.forEach { listener -> runCatching { listener(current) } } }
    }
}
