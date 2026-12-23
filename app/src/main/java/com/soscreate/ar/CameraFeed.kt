package com.soscreate.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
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
import java.io.ByteArrayOutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class CameraFeed(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val onFrame: (Bitmap) -> Unit,
    private val onHandInput: (HandInput) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private val displayContext = context
    private val appContext = context.applicationContext
    private val analyzerExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val gestureEngine = HandGestureEngine(appContext, onHandInput, onStatus)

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
                                // Process landmarks before publishing the frame so a later UI
                                // frame can never recycle this bitmap while inference is reading it.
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
        gestureEngine.close()
        analyzerExecutor.shutdown()
    }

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

        val nv21 = ByteArray(frameWidth * frameHeight + frameWidth * frameHeight / 2)
        var output = 0

        for (row in 0 until frameHeight) {
            val rowStart = row * yPlane.rowStride
            for (column in 0 until frameWidth) {
                nv21[output++] = yBuffer.get(rowStart + column * yPlane.pixelStride)
            }
        }

        for (row in 0 until frameHeight / 2) {
            val uRow = row * uPlane.rowStride
            val vRow = row * vPlane.rowStride
            for (column in 0 until frameWidth / 2) {
                nv21[output++] = vBuffer.get(vRow + column * vPlane.pixelStride)
                nv21[output++] = uBuffer.get(uRow + column * uPlane.pixelStride)
            }
        }

        val jpeg = ByteArrayOutputStream()
        val yuv = YuvImage(nv21, ImageFormat.NV21, frameWidth, frameHeight, null)
        if (!yuv.compressToJpeg(Rect(0, 0, frameWidth, frameHeight), 76, jpeg)) return null

        val decoded = BitmapFactory.decodeByteArray(jpeg.toByteArray(), 0, jpeg.size()) ?: return null
        val rotation = imageInfo.rotationDegrees
        if (rotation == 0) return decoded

        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }
}
