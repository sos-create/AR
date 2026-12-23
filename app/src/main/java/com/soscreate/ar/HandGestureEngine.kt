package com.soscreate.ar

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import kotlin.math.hypot

data class HandInput(
    val x: Float,
    val y: Float,
    val gesture: String,
    val pinch: Boolean,
    val twoHandSpread: Float?
)

class HandGestureEngine(
    context: Context,
    private val onInput: (HandInput) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private val appContext = context.applicationContext

    @Volatile
    private var recognizer: GestureRecognizer? = null

    @Volatile
    private var closed = false

    init {
        Thread({ initialize() }, "AR-Gesture-Model").apply {
            isDaemon = true
            start()
        }
    }

    private fun initialize() {
        try {
            onStatus("Загрузка модели распознавания рук…")
            val model = obtainModel()
            if (closed) return

            val bytes = model.readBytes()
            val directBuffer = ByteBuffer.allocateDirect(bytes.size)
            directBuffer.put(bytes)
            directBuffer.rewind()

            val baseOptions = BaseOptions.builder()
                .setModelAssetBuffer(directBuffer)
                .build()

            val options = GestureRecognizer.GestureRecognizerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(2)
                .build()

            val created = GestureRecognizer.createFromOptions(appContext, options)
            if (closed) {
                created.close()
                return
            }
            recognizer = created
            onStatus("Распознавание рук готово")
        } catch (error: Exception) {
            onStatus("Жесты недоступны: " + (error.message ?: "ошибка модели"))
        }
    }

    private fun obtainModel(): File {
        val directory = File(appContext.filesDir, "models")
        if (!directory.exists()) directory.mkdirs()

        val model = File(directory, "gesture_recognizer.task")
        if (model.exists() && model.length() > 1_000_000L) return model

        val temporary = File(directory, "gesture_recognizer.download")
        val connection = URL(
            "https://storage.googleapis.com/mediapipe-models/gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task"
        ).openConnection() as HttpURLConnection

        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.setRequestProperty("User-Agent", "ARHeadset-Android")
        connection.connect()

        try {
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    input.copyTo(output)
                }
            }
            if (temporary.length() < 1_000_000L) {
                throw IllegalStateException("Скачанный файл модели слишком мал")
            }
            if (model.exists()) model.delete()
            if (!temporary.renameTo(model)) {
                temporary.copyTo(model, overwrite = true)
                temporary.delete()
            }
        } finally {
            connection.disconnect()
        }
        return model
    }

    fun process(bitmap: Bitmap) {
        val current = recognizer ?: return
        if (closed || bitmap.isRecycled) return

        var mpImage: com.google.mediapipe.framework.image.MPImage? = null
        try {
            mpImage = BitmapImageBuilder(bitmap).build()
            val result = current.recognize(mpImage)
            val hands = result.landmarks()
            val classes = result.gestures()

            val firstHand = hands.firstOrNull()
            val indexTip = firstHand?.getOrNull(8)
            val thumbTip = firstHand?.getOrNull(4)

            val x = indexTip?.x() ?: 0.5f
            val y = indexTip?.y() ?: 0.5f
            val pinch = if (indexTip != null && thumbTip != null) {
                hypot(indexTip.x() - thumbTip.x(), indexTip.y() - thumbTip.y()) < 0.055f
            } else {
                false
            }

            val gesture = classes.firstOrNull()
                ?.firstOrNull()
                ?.categoryName()
                ?.takeIf { it != "None" }
                ?: ""

            val spread = if (hands.size >= 2) {
                val a = hands[0].firstOrNull()
                val b = hands[1].firstOrNull()
                if (a != null && b != null) {
                    hypot(a.x() - b.x(), a.y() - b.y()).coerceIn(0.05f, 1.5f)
                } else {
                    null
                }
            } else {
                null
            }

            if (firstHand != null) {
                onInput(HandInput(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), gesture, pinch, spread))
            } else {
                // Explicitly clear the previous gesture when the hand leaves the camera frame.
                onInput(HandInput(0.5f, 0.5f, "", false, null))
            }
        } catch (_: Exception) {
            // A dropped camera frame must not stop the camera analyzer.
        } finally {
            mpImage?.close()
        }
    }

    fun close() {
        closed = true
        runCatching { recognizer?.close() }
        recognizer = null
    }
}
