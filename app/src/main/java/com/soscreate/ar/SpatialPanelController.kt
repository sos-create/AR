package com.soscreate.ar

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import rikka.shizuku.Shizuku
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Hosts apps on trusted virtual displays and publishes their latest frames to the phone's SBS renderer. */
object SpatialPanelController {
    const val PANEL_WIDTH = 960
    const val PANEL_HEIGHT = 540
    const val MAX_WINDOWS = 3
    private const val SHIZUKU_PERMISSION_REQUEST = 8314
    private const val SERVICE_VERSION = 1

    private data class PendingOpen(
        val activity: WeakReference<Activity>,
        val packageName: String,
        val title: String,
        val activityName: String,
        val headYaw: Float,
        val headPitch: Float,
        val onStatus: (String) -> Unit
    )

    private data class RuntimePanel(
        val window: VrSpatialWindow,
        val reader: ImageReader,
        @Volatile var lastFrameNs: Long = 0L
    )

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "VR-Panel-IPC").apply { isDaemon = true } }
    private val panels = LinkedHashMap<Int, RuntimePanel>()
    private val frameListeners = CopyOnWriteArrayList<(List<VrSpatialWindow>) -> Unit>()
    private val touchDownTimes = ConcurrentHashMap<Int, Long>()
    private var context: Context? = null
    @Volatile private var host: IVrPanelHost? = null
    private var serviceBound = false
    private var listenersRegistered = false
    @Volatile private var focusedDisplayId: Int? = null
    private var pendingOpen: PendingOpen? = null
    private var pendingReady: (() -> Unit)? = null
    private var pendingError: ((String) -> Unit)? = null
    private var imageThread: HandlerThread? = null
    private var imageHandler: Handler? = null

    private val serviceArgs: Shizuku.UserServiceArgs
        get() = Shizuku.UserServiceArgs(ComponentName(context!!, VrPanelHostService::class.java))
            .tag("com.soscreate.ar.spatial-panels")
            .version(SERVICE_VERSION)
            .daemon(true)
            .processNameSuffix("vrpanels")

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service ?: run {
                failPending("Shizuku подключился без системного сервиса окон")
                return
            }
            host = IVrPanelHost.Stub.asInterface(binder)
            val ready = pendingReady
            pendingReady = null
            pendingError = null
            main.post { ready?.invoke() }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            host = null
            serviceBound = false
            failPending("Системный сервис пространственных окон остановился. Перезапусти Shizuku.")
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_PERMISSION_REQUEST) {
            if (grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                bindService()
            } else {
                failPending("Разрешение Shizuku не выдано. Без него Android не разрешит запускать сторонние приложения на виртуальных экранах.")
            }
        }
    }

    private val binderListener = Shizuku.OnBinderReceivedListener {
        if (pendingOpen != null && pendingReady != null) main.post { bindService() }
    }

    private fun registerListeners() {
        if (listenersRegistered) return
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
            listenersRegistered = true
        }
    }

    fun addFrameListener(listener: (List<VrSpatialWindow>) -> Unit) {
        frameListeners += listener
        main.post { listener(snapshot()) }
    }

    fun removeFrameListener(listener: (List<VrSpatialWindow>) -> Unit) {
        frameListeners -= listener
    }

    fun connect(activity: Activity, onReady: () -> Unit, onError: (String) -> Unit) {
        context = activity.applicationContext
        registerListeners()
        if (host?.asBinder()?.isBinderAlive == true) {
            onReady()
            return
        }
        pendingReady = onReady
        pendingError = onError

        if (Build.VERSION.SDK_INT < 30 || runCatching { Shizuku.isPreV11() }.getOrDefault(true)) {
            failPending("Пространственные приложения требуют Android 11 или новее.")
            return
        }
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            failPending("Shizuku не запущен. Установи Shizuku, включи «Отладка по Wi-Fi» и запусти службу.")
            return
        }
        val permission = runCatching { Shizuku.checkSelfPermission() }
            .getOrDefault(android.content.pm.PackageManager.PERMISSION_DENIED)
        if (permission != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            runCatching { Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST) }
                .onFailure { failPending("Не удалось запросить разрешение Shizuku: ${it.message}") }
            return
        }
        bindService()
    }

    private fun bindService() {
        val ctx = context ?: return
        if (host?.asBinder()?.isBinderAlive == true) {
            val ready = pendingReady
            pendingReady = null
            pendingError = null
            main.post { ready?.invoke() }
            return
        }
        if (serviceBound) return
        try {
            serviceBound = true
            Shizuku.bindUserService(serviceArgs, connection)
        } catch (e: Throwable) {
            serviceBound = false
            failPending("Не удалось подключить службу окон Shizuku: ${e.message}")
        }
    }

    private fun failPending(message: String) {
        val callback = pendingError
        pendingReady = null
        pendingError = null
        main.post { callback?.invoke(message) }
    }

    fun openApp(
        activity: Activity,
        packageName: String,
        title: String,
        headYaw: Float,
        headPitch: Float,
        onStatus: (String) -> Unit
    ) {
        if (synchronized(panels) { panels.values.any { it.window.packageName == packageName } }) {
            onStatus("Это приложение уже открыто в VR-пространстве")
            return
        }
        if (synchronized(panels) { panels.size } >= MAX_WINDOWS) {
            onStatus("Лимит одновременно открытых окон — $MAX_WINDOWS. Закрой одно окно крестиком.")
            return
        }
        val component = activity.packageManager.getLaunchIntentForPackage(packageName)?.component
        if (component == null) {
            onStatus("Не удалось найти стартовый экран приложения")
            return
        }
        val pending = PendingOpen(
            WeakReference(activity), packageName, title, component.className,
            headYaw, headPitch, onStatus
        )
        pendingOpen = pending
        connect(activity, { pendingOpen?.let { openPending(it) } }, { message ->
            pendingOpen = null
            onStatus(message)
        })
    }

    private fun openPending(pending: PendingOpen) {
        val activity = pending.activity.get()
        val remote = host
        if (activity == null || remote?.asBinder()?.isBinderAlive != true) {
            pending.onStatus("Служба виртуальных экранов недоступна")
            return
        }
        pendingOpen = null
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

        val prefs = activity.getSharedPreferences("spatial_window_poses", Context.MODE_PRIVATE)
        val pose = prefs.getString("pose_${pending.packageName}", null)?.split(',')
        val savedYaw = pose?.getOrNull(0)?.toFloatOrNull()
        val savedPitch = pose?.getOrNull(1)?.toFloatOrNull()
        val savedScale = pose?.getOrNull(2)?.toFloatOrNull()
        val savedHeadLocked = pose?.getOrNull(3)?.toBooleanStrictOrNull() ?: false
        val spread = when (currentCount) {
            0 -> 0f
            1 -> 18f
            else -> -18f
        }
        val window = VrSpatialWindow(
            displayId = -1,
            packageName = pending.packageName,
            title = pending.title,
            bitmap = null,
            anchorYaw = savedYaw ?: (pending.headYaw + spread),
            anchorPitch = savedPitch ?: pending.headPitch,
            scale = (savedScale ?: 1f).coerceIn(0.55f, 1.6f),
            distance = if (currentCount == 0) 2.25f else 2.45f,
            headLocked = savedHeadLocked
        )

        io.execute {
            val displayId = runCatching {
                remote.createDisplay("AR-${pending.packageName.takeLast(24)}", PANEL_WIDTH, PANEL_HEIGHT, 220, reader.surface)
            }.getOrDefault(-1)

            if (displayId < 0) {
                val message = runCatching { remote.lastError() }.getOrDefault("Android отказал в создании дисплея")
                main.post {
                    reader.close()
                    pending.onStatus("Виртуальный экран не создан: $message")
                }
                return@execute
            }

            window.displayId = displayId
            val runtime = RuntimePanel(window, reader)
            synchronized(panels) { panels[displayId] = runtime }
            reader.setOnImageAvailableListener({ source ->
                val now = SystemClock.elapsedRealtimeNanos()
                val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    if (now - runtime.lastFrameNs < 33_000_000L) return@setOnImageAvailableListener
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

            val launchError = runCatching { remote.launch(displayId, pending.packageName, pending.activityName) }
                .getOrElse { "${it.javaClass.simpleName}: ${it.message}" }

            if (launchError.isNotBlank()) {
                main.post {
                    closeWindow(displayId)
                    pending.onStatus("Не удалось открыть приложение в VR: $launchError")
                }
            } else {
                val focusError = runCatching { remote.focusDisplay(displayId) }
                    .getOrElse { "${it.javaClass.simpleName}: ${it.message}" }
                focusedDisplayId = displayId
                main.post {
                    publish()
                    pending.onStatus(
                        if (focusError.isBlank()) "Окно «${pending.title}» открыто в VR-пространстве"
                        else "Окно открыто, но Android не подтвердил фокус виртуального экрана: $focusError"
                    )
                }
            }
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

    fun updatePose(displayId: Int, yaw: Float, pitch: Float, scale: Float, headLocked: Boolean) {
        val runtime = synchronized(panels) { panels[displayId] } ?: return
        runtime.window.anchorYaw = yaw
        runtime.window.anchorPitch = pitch
        runtime.window.scale = scale.coerceIn(0.55f, 1.6f)
        runtime.window.headLocked = headLocked
        context?.getSharedPreferences("spatial_window_poses", Context.MODE_PRIVATE)
            ?.edit()
            ?.putString("pose_${runtime.window.packageName}", "$yaw,$pitch,${runtime.window.scale},$headLocked")
            ?.apply()
        publish()
    }

    fun focusDisplay(displayId: Int, onResult: ((String?) -> Unit)? = null) {
        val remote = host
        if (remote == null) {
            onResult?.invoke("Служба виртуальных экранов недоступна")
            return
        }
        io.execute {
            val result = runCatching { remote.focusDisplay(displayId) }
                .getOrElse { "${it.javaClass.simpleName}: ${it.message}" }
            if (result.isBlank()) focusedDisplayId = displayId
            main.post { onResult?.invoke(result.takeIf { it.isNotBlank() }) }
        }
    }

    fun focusedDisplay(): Int? = focusedDisplayId

    fun injectTouch(displayId: Int, action: Int, normalizedX: Float, normalizedY: Float) {
        val remote = host ?: return
        io.execute {
            if (action == MotionEvent.ACTION_DOWN && focusedDisplayId != displayId) {
                val focusError = runCatching { remote.focusDisplay(displayId) }.getOrNull()
                if (focusError.isNullOrBlank()) focusedDisplayId = displayId
            }
            val now = SystemClock.uptimeMillis()
            val downTime = if (action == MotionEvent.ACTION_DOWN) now.also { touchDownTimes[displayId] = it }
                else touchDownTimes[displayId] ?: now
            runCatching {
                remote.injectTouch(
                    displayId, action,
                    normalizedX.coerceIn(0f, 1f) * (PANEL_WIDTH - 1),
                    normalizedY.coerceIn(0f, 1f) * (PANEL_HEIGHT - 1),
                    downTime
                )
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touchDownTimes.remove(displayId)
        }
    }

    fun tap(displayId: Int, normalizedX: Float, normalizedY: Float) {
        val remote = host ?: return
        io.execute {
            val focusError = if (focusedDisplayId != displayId) {
                runCatching { remote.focusDisplay(displayId) }.getOrNull()
            } else null
            if (focusError.isNullOrBlank()) focusedDisplayId = displayId
            val downTime = SystemClock.uptimeMillis()
            val x = normalizedX.coerceIn(0f, 1f) * (PANEL_WIDTH - 1)
            val y = normalizedY.coerceIn(0f, 1f) * (PANEL_HEIGHT - 1)
            runCatching {
                remote.injectTouch(displayId, MotionEvent.ACTION_DOWN, x, y, downTime)
                remote.injectTouch(displayId, MotionEvent.ACTION_UP, x, y, downTime)
            }
        }
    }

    fun sendText(displayId: Int, text: String) {
        if (text.isEmpty()) return
        val remote = host ?: return
        io.execute {
            if (focusedDisplayId != displayId) {
                val error = runCatching { remote.focusDisplay(displayId) }.getOrNull()
                if (!error.isNullOrBlank()) return@execute
                focusedDisplayId = displayId
            }
            runCatching { remote.injectText(displayId, text) }
        }
    }

    fun sendKey(displayId: Int, keyCode: Int, metaState: Int = 0) {
        val remote = host ?: return
        io.execute {
            if (focusedDisplayId != displayId) {
                val error = runCatching { remote.focusDisplay(displayId) }.getOrNull()
                if (!error.isNullOrBlank()) return@execute
                focusedDisplayId = displayId
            }
            val downTime = SystemClock.uptimeMillis()
            runCatching {
                remote.injectKey(displayId, MotionEvent.ACTION_DOWN, keyCode, metaState, 0, downTime)
                remote.injectKey(displayId, MotionEvent.ACTION_UP, keyCode, metaState, 0, downTime)
            }
        }
    }

    fun closeWindow(displayId: Int) {
        val runtime = synchronized(panels) { panels.remove(displayId) } ?: return
        touchDownTimes.remove(displayId)
        runtime.reader.setOnImageAvailableListener(null, null)
        io.execute {
            runCatching { host?.releaseDisplay(displayId) }
            if (focusedDisplayId == displayId) {
                val next = synchronized(panels) { panels.keys.lastOrNull() }
                focusedDisplayId = next
                if (next != null) runCatching { host?.focusDisplay(next) }
            }
        }
        runCatching { runtime.reader.close() }
        runtime.window.bitmap?.let { if (!it.isRecycled) it.recycle() }
        runtime.window.bitmap = null
        publish()
    }

    fun closeAll() {
        val ids = synchronized(panels) { panels.keys.toList() }
        ids.forEach { closeWindow(it) }
        imageThread?.quitSafely()
        imageThread = null
        imageHandler = null
    }

    private fun snapshot(): List<VrSpatialWindow> = synchronized(panels) { panels.values.map { it.window } }

    private fun publish() {
        val current = snapshot()
        main.post { frameListeners.forEach { listener -> runCatching { listener(current) } } }
    }
}
