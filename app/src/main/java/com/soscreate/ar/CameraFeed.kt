package com.soscreate.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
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

class CameraFeed(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val onFrame: (Bitmap) -> Unit,
    private val onHandInput: (HandInput) -> Unit,
    private val onStatus: (String) -> Unit,
    private val onGestureStatus: (String) -> Unit
) {
    private val displayContext = context
    private val appContext = context.applicationContext
    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val gestureEngine = HandGestureEngine(appContext, onHandInput, onGestureStatus)

    @Volatile
    private var started = false

    private var cameraProvider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var lastFrameTime = 0L

    @Suppress("DEPRECATION")
    private fun displayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            displayContext.display?.rotation ?: Surface.ROTATION_0
        } else {
            (displayContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                .defaultDisplay.rotation
        }
    }

    fun start() {
        if (started) return
        started = true

        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener({
            if (!started) return@addListener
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
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastFrameTime >= 66L) {
                            lastFrameTime = now
                            val bitmap = image.toBitmap()
                            if (bitmap != null) {
                                // Run inference before publishing the bitmap; the UI may recycle
                                // an older frame as soon as the next one is posted.
                                gestureEngine.process(bitmap)
                                onFrame(bitmap)
                            }
                        }
                    } catch (error: Exception) {
                        onStatus("Ошибка кадра камеры: " + (error.message ?: "неизвестно"))
                    } finally {
                        image.close()
                    }
                }

                val selector = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }

                analysis = analyzer
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, analyzer)
                onStatus("Камера работает")
            } catch (error: Exception) {
                started = false
                onStatus("Не удалось открыть камеру: " + (error.message ?: "ошибка"))
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    fun stop() {
        started = false
        analysis?.clearAnalyzer()
        analysis = null
        runCatching { cameraProvider?.unbindAll() }
    }

    fun close() {
        stop()
        // Close MediaPipe after any currently running analyzer frame has completed.
        // Closing the native recognizer concurrently with recognize() can crash on some devices.
        runCatching {
            analyzerExecutor.execute { gestureEngine.close() }
            analyzerExecutor.shutdown()
        }.onFailure {
            gestureEngine.close()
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

        val colors = IntArray(frameWidth * frameHeight)
        var output = 0

        for (row in 0 until frameHeight) {
            val yRow = yBase + row * yRowStride
            val chromaRow = row / 2
            val uRow = uBase + chromaRow * uRowStride
            val vRow = vBase + chromaRow * vRowStride

            for (column in 0 until frameWidth) {
                val y = (yBuffer.get(yRow + column * yPixelStride).toInt() and 0xFF) - 16
                val chromaColumn = column / 2
                val u = (uBuffer.get(uRow + chromaColumn * uPixelStride).toInt() and 0xFF) - 128
                val v = (vBuffer.get(vRow + chromaColumn * vPixelStride).toInt() and 0xFF) - 128

                val luminance = (y.coerceAtLeast(0) * 298)
                val red = ((luminance + 409 * v + 128) shr 8).coerceIn(0, 255)
                val green = ((luminance - 100 * u - 208 * v + 128) shr 8).coerceIn(0, 255)
                val blue = ((luminance + 516 * u + 128) shr 8).coerceIn(0, 255)
                colors[output++] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }

        val bitmap = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(colors, 0, frameWidth, 0, 0, frameWidth, frameHeight)

        val rotation = imageInfo.rotationDegrees
        if (rotation == 0) return bitmap

        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
