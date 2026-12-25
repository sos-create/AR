package com.soscreate.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.Image
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.SystemClock
import android.util.Size
import com.google.ar.core.CameraConfig
import com.google.ar.core.CameraConfigFilter
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import java.util.EnumSet
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * ARCore visual-inertial tracker. It owns the rear camera while active and publishes camera
 * translation + orientation; this is what lets virtual screens stay at fixed room coordinates.
 */
class ArCoreCameraFeed(
    context: Context,
    private val onFrame: (Bitmap) -> Unit,
    private val onHandInput: (HandInput) -> Unit,
    private val onWorldPose: (WorldCameraPose) -> Unit,
    private val onWorldPoseLost: () -> Unit,
    private val onStatus: (String) -> Unit,
    private val onGestureStatus: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val displayRotation: Int,
    private val displaySize: Size
) {
    private data class EglState(
        val display: EGLDisplay,
        val context: EGLContext,
        val surface: EGLSurface
    )

    private val appContext = context.applicationContext
    private val poseHistory = WorldCameraPoseHistory()
    private val gestureEngine = HandGestureEngine(
        appContext,
        onHandInput,
        onGestureStatus,
        headPoseAt = { timeMs -> poseHistory.at(timeMs)?.toAim() },
        worldPoseAt = poseHistory::at
    )
    private val inferenceExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ARCore-Hand-Inference").apply { isDaemon = true }
    }
    private val inferenceBusy = AtomicBoolean(false)
    private val engineCloseScheduled = AtomicBoolean(false)
    @Volatile private var running = false
    @Volatile private var closed = false
    private var worker: Thread? = null
    private var lastFrameTimeMs = 0L
    private var lastImageTimestampNs = 0L
    private var lastStatusTimeMs = 0L
    private var inferenceFrameCounter = 0
    private var worldTrackingWasActive = false

    fun start() {
        if (running || closed) return
        running = true
        worker = Thread({ runTracking() }, "ARCore-Visual-Inertial").apply {
            isDaemon = true
            start()
        }
    }

    fun close() {
        if (!closed) {
            closed = true
            running = false
            worker?.interrupt()
            if (Thread.currentThread() !== worker) runCatching { worker?.join(1_600L) }
            worker = null
            poseHistory.clear()
        }
        closeGestureEngineAfterInference()
    }

    /** Queue native recognizer close after any in-flight recognizeForVideo call. */
    private fun closeGestureEngineAfterInference() {
        if (!engineCloseScheduled.compareAndSet(false, true)) return
        try {
            inferenceExecutor.execute { runCatching { gestureEngine.close() } }
            inferenceExecutor.shutdown()
        } catch (_: Exception) {
            Thread({
                inferenceExecutor.shutdown()
                runCatching { inferenceExecutor.awaitTermination(20L, TimeUnit.SECONDS) }
                runCatching { gestureEngine.close() }
            }, "ARCore-Hand-Shutdown").apply { isDaemon = true; start() }
        }
    }

    private fun reportStatus(message: String, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (force || now - lastStatusTimeMs >= 1_500L) {
            lastStatusTimeMs = now
            onStatus(message)
        }
    }

    private fun runTracking() {
        var egl: EglState? = null
        var session: Session? = null
        var textureId = 0
        try {
            egl = createEglContext()
            val current = Session(appContext)
            session = current

            val filter = CameraConfigFilter(current).apply {
                targetFps = EnumSet.of(CameraConfig.TargetFps.TARGET_FPS_30)
                depthSensorUsage = EnumSet.of(CameraConfig.DepthSensorUsage.DO_NOT_USE)
            }
            val candidates = current.getSupportedCameraConfigs(filter)
            // Prefer the smallest 30 FPS camera stream. Picking a large 720p/1080p
            // stream and converting every pixel to RGB was overheating mid-range phones.
            val chosen = candidates
                .filter { it.imageSize.width >= 640 && it.imageSize.height >= 360 }
                .minByOrNull { it.imageSize.width.toLong() * it.imageSize.height.toLong() }
                ?: candidates.filter { it.imageSize.width >= 480 && it.imageSize.height >= 320 }
                    .minByOrNull { it.imageSize.width.toLong() * it.imageSize.height.toLong() }
                ?: candidates.minByOrNull { it.imageSize.width.toLong() * it.imageSize.height.toLong() }
            if (chosen != null) current.cameraConfig = chosen

            val config = Config(current).apply {
                updateMode = Config.UpdateMode.BLOCKING
                planeFindingMode = Config.PlaneFindingMode.DISABLED
                lightEstimationMode = Config.LightEstimationMode.DISABLED
            }
            current.configure(config)
            current.setDisplayGeometry(
                displayRotation,
                displaySize.width.coerceAtLeast(1),
                displaySize.height.coerceAtLeast(1)
            )

            textureId = createExternalTexture()
            current.setCameraTextureNames(intArrayOf(textureId))
            current.resume()
            reportStatus("ARCore запущен · ищу неподвижные детали окружения", true)

            while (running && !closed) {
                val frame = current.update()
                val timestamp = frame.timestamp
                if (timestamp == 0L || timestamp == lastImageTimestampNs) continue
                lastImageTimestampNs = timestamp
                val nowMs = SystemClock.elapsedRealtime()
                val camera = frame.camera
                if (camera.trackingState == TrackingState.TRACKING) {
                    val pose = camera.displayOrientedPose
                    val worldPose = WorldCameraPose.fromQuaternion(
                        pose.tx(), pose.ty(), pose.tz(),
                        pose.qx(), pose.qy(), pose.qz(), pose.qw(),
                        nowMs
                    )
                    poseHistory.add(worldPose)
                    worldTrackingWasActive = true
                    onWorldPose(worldPose)
                    reportStatus("ARCore: экран закреплён относительно окружения")
                } else {
                    if (worldTrackingWasActive) {
                        worldTrackingWasActive = false
                        poseHistory.clear()
                        onWorldPoseLost()
                    }
                    reportStatus("ARCore ищет детали комнаты · держи в кадре текстуры и края объектов")
                }

                if (nowMs - lastFrameTimeMs >= 33L) {
                    val image = runCatching { frame.acquireCameraImage() }.getOrNull()
                    if (image != null) {
                        val bitmap = image.use { toBitmap(it) }
                        if (bitmap != null) {
                            lastFrameTimeMs = nowMs
                            // submitInference takes its own bitmap copy synchronously. Do that
                            // before onFrame transfers this bitmap to the asynchronous UI queue.
                            submitInference(bitmap, nowMs)
                            onFrame(bitmap)
                        }
                    }
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (error: Throwable) {
            if (running && !closed) {
                onError("ARCore не запустился: " + (error.message ?: error.javaClass.simpleName))
            }
        } finally {
            running = false
            runCatching { session?.pause() }
            runCatching { session?.close() }
            if (textureId != 0) runCatching { GLES20.glDeleteTextures(1, intArrayOf(textureId), 0) }
            egl?.let(::destroyEglContext)
            closeGestureEngineAfterInference()
        }
    }

    private fun submitInference(bitmap: Bitmap, capturedAtMs: Long) {
        // Render camera at 30 FPS; run hand inference on two of every three frames.
        inferenceFrameCounter++
        if (inferenceFrameCounter % 3 == 0) return
        if (closed || !inferenceBusy.compareAndSet(false, true)) return
        val copy = HandInferenceFrame.copyForModel(bitmap)
        if (copy == null) {
            inferenceBusy.set(false)
            return
        }
        try {
            inferenceExecutor.execute {
                try {
                    if (!closed && !copy.isRecycled) gestureEngine.process(copy, capturedAtMs)
                } catch (error: Throwable) {
                    onGestureStatus("Ошибка обработки руки: " + (error.message ?: "ошибка"))
                } finally {
                    if (!copy.isRecycled) copy.recycle()
                    inferenceBusy.set(false)
                }
            }
        } catch (_: Throwable) {
            if (!copy.isRecycled) copy.recycle()
            inferenceBusy.set(false)
        }
    }

    private fun toBitmap(image: Image): Bitmap? {
        if (image.format != android.graphics.ImageFormat.YUV_420_888 || image.planes.size < 3) return null
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val y = yPlane.buffer.duplicate()
        val u = uPlane.buffer.duplicate()
        val v = vPlane.buffer.duplicate()
        val yBase = y.position()
        val uBase = u.position()
        val vBase = v.position()
        val scale = minOf(1f, 512f / maxOf(width, height).toFloat())
        val outputWidth = (width * scale).toInt().coerceAtLeast(1)
        val outputHeight = (height * scale).toInt().coerceAtLeast(1)
        val pixels = IntArray(outputWidth * outputHeight)
        var output = 0
        for (row in 0 until outputHeight) {
            val sourceRow = row * height / outputHeight
            val yRow = yBase + sourceRow * yPlane.rowStride
            val chromaRow = sourceRow / 2
            val uRow = uBase + chromaRow * uPlane.rowStride
            val vRow = vBase + chromaRow * vPlane.rowStride
            for (column in 0 until outputWidth) {
                val sourceColumn = column * width / outputWidth
                val luminance = (((y.get(yRow + sourceColumn * yPlane.pixelStride).toInt() and 0xFF) - 16)
                    .coerceAtLeast(0)) * 298
                val chromaColumn = sourceColumn / 2
                val uu = (u.get(uRow + chromaColumn * uPlane.pixelStride).toInt() and 0xFF) - 128
                val vv = (v.get(vRow + chromaColumn * vPlane.pixelStride).toInt() and 0xFF) - 128
                val red = ((luminance + 409 * vv + 128) shr 8).coerceIn(0, 255)
                val green = ((luminance - 100 * uu - 208 * vv + 128) shr 8).coerceIn(0, 255)
                val blue = ((luminance + 516 * uu + 128) shr 8).coerceIn(0, 255)
                pixels[output++] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        val bitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, outputWidth, 0, 0, outputWidth, outputHeight)
        val rotation = cameraRotationDegrees()
        if (rotation == 0) return bitmap
        val rotated = Bitmap.createBitmap(
            bitmap, 0, 0, bitmap.width, bitmap.height,
            Matrix().apply { postRotate(rotation.toFloat()) }, true
        )
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun cameraRotationDegrees(): Int {
        val manager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return 0
        val sensorOrientation = runCatching {
            manager.cameraIdList.firstNotNullOfOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                if (chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK)
                    chars.get(CameraCharacteristics.SENSOR_ORIENTATION) else null
            }
        }.getOrNull() ?: return 0
        val displayDegrees = displayRotation * 90
        return ((sensorOrientation - displayDegrees) % 360 + 360) % 360
    }

    private fun createEglContext(): EglState {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "EGL display недоступен" }
        val versions = IntArray(2)
        check(EGL14.eglInitialize(display, versions, 0, versions, 1)) { "EGL initialize не удался" }
        val attributes = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) {
            "Подходящая EGL-конфигурация не найдена"
        }
        val selected = configs[0] ?: error("EGL configuration is null")
        val contextAttributes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        val eglContext = EGL14.eglCreateContext(
            display, selected, EGL14.EGL_NO_CONTEXT, contextAttributes, 0
        )
        check(eglContext != EGL14.EGL_NO_CONTEXT) { "EGL context не создан" }
        val surfaceAttributes = intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
        val surface = EGL14.eglCreatePbufferSurface(display, selected, surfaceAttributes, 0)
        check(surface != EGL14.EGL_NO_SURFACE) { "EGL pbuffer не создан" }
        check(EGL14.eglMakeCurrent(display, surface, surface, eglContext)) { "EGL context не активирован" }
        return EglState(display, eglContext, surface)
    }

    private fun createExternalTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        check(ids[0] != 0) { "Не удалось создать camera texture" }
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun destroyEglContext(egl: EglState) {
        runCatching { EGL14.eglMakeCurrent(egl.display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT) }
        runCatching { EGL14.eglDestroySurface(egl.display, egl.surface) }
        runCatching { EGL14.eglDestroyContext(egl.display, egl.context) }
        runCatching { EGL14.eglTerminate(egl.display) }
    }
}
