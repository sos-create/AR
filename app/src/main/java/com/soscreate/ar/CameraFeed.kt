package com.soscreate.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class CameraFeed(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val onFrame: (Bitmap) -> Unit,
    private val onHandInput: (HandInput) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onGestureStatus: (String) -> Unit,
    private val headPoseAt: (Long) -> WorldAim? = { null },
    private val displayRotationOverride: Int? = null
) {
    private val displayContext = context
    private val appContext = context.applicationContext

    // Camera conversion/rendering must never wait for neural-network inference.
    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val inferenceExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val inferenceBusy = AtomicBoolean(false)
    private val inferenceFrameGate = InferenceFrameGate(skipEvery = 1)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val gestureEngine = HandGestureEngine(appContext, onHandInput, onGestureStatus, headPoseAt)

    @Volatile
    private var started = false

    @Volatile
    private var closed = false

    @Volatile
    private var lastFrameTime = 0L

    private var cameraProvider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var lastFrameErrorTime = 0L
    private var firstFrameReported = false
    private var frameWatchdog: Runnable? = null
    @Volatile private var cameraClockOffsetMs: Long? = null

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int {
        return displayRotationOverride ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            displayContext.display?.rotation ?: Surface.ROTATION_0
        } else {
            (displayContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.rotation
        }
    }

    fun start() {
        if (started || closed) return
        started = true
        firstFrameReported = false
        lastFrameTime = 0L

        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener({
            if (!started || closed) return@addListener
            try {
                val provider = future.get()
                cameraProvider = provider

                val analyzer = ImageAnalysis.Builder()
                    .setTargetResolution(Size(640, 480))
                    .setTargetRotation(displayRotation())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analyzer.setAnalyzer(analyzerExecutor) { image ->
                    try {
                        if (started && !closed) {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastFrameTime >= 33L) {
                                val bitmap = image.toBitmap()
                                if (bitmap != null) {
                                    lastFrameTime = now

                                    // Copy the source bitmap for MediaPipe BEFORE publishing it.
                                    // publishFrame transfers ownership to an asynchronous latest-frame
                                    // queue which may recycle a replaced bitmap as soon as the UI lags.
                                    val capturedAtMs = captureTimeMs(image.imageInfo.timestamp)
                                    submitInference(bitmap, capturedAtMs)
                                    onFrame(bitmap)

                                    if (!firstFrameReported) {
                                        firstFrameReported = true
                                        mainHandler.post {
                                            frameWatchdog?.let(mainHandler::removeCallbacks)
                                            frameWatchdog = null
                                            if (started && !closed) {
                                                onStatus("Камера передаёт изображение")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } catch (error: Exception) {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastFrameErrorTime >= 2_000L) {
                            lastFrameErrorTime = now
                            onStatus("Ошибка кадра камеры: " + (error.message ?: "неизвестно"))
                        }
                    } finally {
                        image.close()
                    }
                }

                val selectors = listOf(
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    CameraSelector.DEFAULT_FRONT_CAMERA
                ).filter { selector ->
                    runCatching { provider.hasCamera(selector) }.getOrDefault(false)
                }

                var bound = false
                var lastBindError: Exception? = null
                for (selector in selectors) {
                    try {
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, selector, analyzer)
                        bound = true
                        lastBindError = null
                        break
                    } catch (error: Exception) {
                        lastBindError = error
                        runCatching { provider.unbindAll() }
                    }
                }

                if (!bound) {
                    throw lastBindError ?: IllegalStateException("Не найдена доступная камера")
                }

                analysis = analyzer
                onStatus("Камера подключена, ожидаю первый видеокадр…")
                val bindTime = SystemClock.elapsedRealtime()
                frameWatchdog?.let(mainHandler::removeCallbacks)
                frameWatchdog = Runnable {
                    if (started && !closed && !firstFrameReported && lastFrameTime < bindTime) {
                        onStatus(
                            "Камера открыта, но кадры не поступают. Проверь системный переключатель «Доступ к камере»."
                        )
                    }
                }
                mainHandler.postDelayed(frameWatchdog!!, 2_500L)
            } catch (error: Exception) {
                started = false
                analysis?.clearAnalyzer()
                analysis = null
                runCatching { cameraProvider?.unbindAll() }
                onStatus("Не удалось открыть камеру: " + (error.message ?: "ошибка"))
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    /**
     * Inference gets its own immutable copy and runs on a separate queue. If an inference
     * is already running, that frame is skipped instead of accumulating latency or RAM use.
     */
    private fun captureTimeMs(cameraTimestampNs: Long): Long {
        val cameraTimeMs = cameraTimestampNs / 1_000_000L
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val ageNs = nowNs - cameraTimestampNs
        // CameraX normally uses the elapsed-realtime clock. Keep a slowly adjusted offset for
        // OEM cameras with a small clock-domain difference; fall back to receive time on outliers.
        if (ageNs in 0L..1_000_000_000L) {
            val measuredOffset = (nowNs / 1_000_000L) - cameraTimeMs
            val previous = cameraClockOffsetMs
            cameraClockOffsetMs = if (previous == null) measuredOffset
                else (previous + (measuredOffset - previous) / 16L)
            return cameraTimeMs + (cameraClockOffsetMs ?: measuredOffset)
        }
        cameraClockOffsetMs = null
        return SystemClock.elapsedRealtime()
    }

    private fun submitInference(displayBitmap: Bitmap, capturedAtMs: Long) {
        // Try every camera frame. Only one inference may run at a time; frames arriving
        // during inference are discarded instead of queued, so gesture input never trails
        // behind the user's current hand position.
        if (closed || !inferenceFrameGate.shouldInfer()) return
        if (!inferenceBusy.compareAndSet(false, true)) return
        val inferenceBitmap = HandInferenceFrame.copyForModel(displayBitmap)

        if (inferenceBitmap == null) {
            inferenceBusy.set(false)
            return
        }

        try {
            inferenceExecutor.execute {
                try {
                    if (!closed && !inferenceBitmap.isRecycled) {
                        gestureEngine.process(inferenceBitmap, capturedAtMs)
                    }
                } catch (error: Exception) {
                    onGestureStatus("Ошибка обработки руки: " + (error.message ?: "неизвестно"))
                } finally {
                    if (!inferenceBitmap.isRecycled) inferenceBitmap.recycle()
                    inferenceBusy.set(false)
                }
            }
        } catch (error: Exception) {
            if (!inferenceBitmap.isRecycled) inferenceBitmap.recycle()
            inferenceBusy.set(false)
        }
    }

    fun stop() {
        started = false
        frameWatchdog?.let(mainHandler::removeCallbacks)
        frameWatchdog = null
        analysis?.clearAnalyzer()
        analysis = null
        runCatching { cameraProvider?.unbindAll() }
    }

    fun close() {
        if (closed) return
        stop()
        closed = true

        // Serialize shutdown after camera analysis and any active inference. This avoids
        // closing MediaPipe native state while recognizeForVideo() is still executing.
        try {
            analyzerExecutor.execute {
                try {
                    inferenceExecutor.execute {
                        runCatching { gestureEngine.close() }
                        inferenceExecutor.shutdown()
                    }
                } catch (_: Exception) {
                    runCatching { gestureEngine.close() }
                    inferenceExecutor.shutdown()
                }
            }
            analyzerExecutor.shutdown()
        } catch (_: Exception) {
            runCatching { gestureEngine.close() }
            inferenceExecutor.shutdown()
            analyzerExecutor.shutdown()
        }
    }

    /**
     * Convert YUV_420_888 directly into ARGB. The previous JPEG encode/decode path added
     * needless compression latency to every camera frame and increased memory churn.
     */
    private fun ImageProxy.toBitmap(): Bitmap? {
        val frameWidth = width
        val frameHeight = height
        if (planes.size < 3 || frameWidth <= 0 || frameHeight <= 0) return null

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]

        val yBuffer = yPlane.buffer.duplicate()
        val uBuffer = uPlane.buffer.duplicate()
        val vBuffer = vPlane.buffer.duplicate()

        val yBase = yBuffer.position()
        val uBase = uBuffer.position()
        val vBase = vBuffer.position()

        val yRowStride = yPlane.rowStride
        val uRowStride = uPlane.rowStride
        val vRowStride = vPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uPixelStride = uPlane.pixelStride
        val vPixelStride = vPlane.pixelStride

        // Sample only what is needed for the headset feed. Some camera HALs ignore the
        // requested 320x240 size and still return 640x480 or larger YUV buffers.
        val sampleStep = maxOf(1, kotlin.math.ceil(
            maxOf(frameWidth, frameHeight) / 640f
        ).toInt())
        val outputWidth = (frameWidth + sampleStep - 1) / sampleStep
        val outputHeight = (frameHeight + sampleStep - 1) / sampleStep
        val colors = IntArray(outputWidth * outputHeight)
        var output = 0

        for (row in 0 until outputHeight) {
            val sourceRow = row * sampleStep
            val yRow = yBase + sourceRow * yRowStride
            val chromaRow = sourceRow / 2
            val uRow = uBase + chromaRow * uRowStride
            val vRow = vBase + chromaRow * vRowStride

            for (column in 0 until outputWidth) {
                val sourceColumn = column * sampleStep
                val y = (yBuffer.get(yRow + sourceColumn * yPixelStride).toInt() and 0xFF) - 16
                val chromaColumn = sourceColumn / 2
                val u = (uBuffer.get(uRow + chromaColumn * uPixelStride).toInt() and 0xFF) - 128
                val v = (vBuffer.get(vRow + chromaColumn * vPixelStride).toInt() and 0xFF) - 128

                val luminance = (y.coerceAtLeast(0) * 298)
                val red = ((luminance + 409 * v + 128) shr 8).coerceIn(0, 255)
                val green = ((luminance - 100 * u - 208 * v + 128) shr 8).coerceIn(0, 255)
                val blue = ((luminance + 516 * u + 128) shr 8).coerceIn(0, 255)
                colors[output++] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }

        val bitmap = Bitmap.createBitmap(outputWidth, outputHeight, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(colors, 0, outputWidth, 0, 0, outputWidth, outputHeight)

        val rotation = imageInfo.rotationDegrees
        if (rotation == 0) return bitmap

        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
