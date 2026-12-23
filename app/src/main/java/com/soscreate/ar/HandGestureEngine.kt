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
import kotlin.math.min

data class HandPoint(
    val x: Float,
    val y: Float
)

data class HandInput(
    /** Coordinates normalized to the exact square camera crop visible through the lenses. */
    val x: Float,
    val y: Float,
    /** Stable MediaPipe canned gesture name, or empty string when no pose is classified. */
    val gesture: String,
    val pinch: Boolean,
    /** Distance between the two wrist landmarks, normalized to the shorter frame dimension. */
    val twoHandSpread: Float?,
    val handCount: Int = 0,
    val confidence: Float = 0f,
    val landmarks: List<List<HandPoint>> = emptyList()
)

class HandGestureEngine(
    context: Context,
    private val onInput: (HandInput) -> Unit,
    private val onStatus: (String) -> Unit
) {
    companion object {
        private const val MODEL_URL =
            "https://storage.googleapis.com/mediapipe-models/gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task"
        private const val MIN_MODEL_BYTES = 1_000_000L
        private const val CAMERA_CROP_SCALE = 0.82f
        private const val MIN_GESTURE_CONFIDENCE = 0.58f
        private const val MIN_PINCH_ENTER = 0.060f
        private const val MIN_PINCH_EXIT = 0.085f
    }

    private val appContext = context.applicationContext

    @Volatile
    private var recognizer: GestureRecognizer? = null

    @Volatile
    private var closed = false

    private var pinchActive = false
    private var candidateGesture = ""
    private var candidateFrames = 0
    private var stableGesture = ""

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

            val options = GestureRecognizer.GestureRecognizerOptions.builder()
                .setBaseOptions(
                    BaseOptions.builder()
                        .setModelAssetBuffer(directBuffer)
                        .build()
                )
                .setRunningMode(RunningMode.IMAGE)
                .setNumHands(2)
                .setMinHandDetectionConfidence(0.45f)
                .setMinHandPresenceConfidence(0.45f)
                .setMinTrackingConfidence(0.45f)
                .build()

            val created = GestureRecognizer.createFromOptions(appContext, options)
            if (closed) {
                created.close()
                return
            }
            recognizer = created
            onStatus("Распознавание рук готово · максимум 2 руки")
        } catch (error: Exception) {
            onStatus("Жесты недоступны: " + (error.message ?: "ошибка модели"))
        }
    }

    private fun obtainModel(): File {
        val directory = File(appContext.filesDir, "models")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Не удалось создать папку модели")
        }

        val model = File(directory, "gesture_recognizer.task")
        if (model.exists() && model.length() >= MIN_MODEL_BYTES) return model

        val temporary = File(directory, "gesture_recognizer.download")
        if (temporary.exists()) temporary.delete()

        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ARHeadset-Android")
        }

        try {
            connection.connect()
            val response = connection.responseCode
            if (response !in 200..299) {
                throw IllegalStateException("Сервер модели ответил HTTP $response")
            }

            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }

            if (temporary.length() < MIN_MODEL_BYTES) {
                throw IllegalStateException("Скачанный файл модели неполный")
            }

            if (model.exists() && !model.delete()) {
                throw IllegalStateException("Не удалось заменить старую модель")
            }
            if (!temporary.renameTo(model)) {
                temporary.copyTo(model, overwrite = true)
                temporary.delete()
            }
        } catch (error: Exception) {
            temporary.delete()
            throw error
        } finally {
            connection.disconnect()
        }

        return model
    }

    fun process(bitmap: Bitmap) {
        val current = recognizer
        if (current == null || closed || bitmap.isRecycled) return

        var mpImage: com.google.mediapipe.framework.image.MPImage? = null
        try {
            mpImage = BitmapImageBuilder(bitmap).build()
            val result = current.recognize(mpImage)
            val hands = result.landmarks()
            val categories = result.gestures()

            if (hands.isEmpty()) {
                pinchActive = false
                candidateGesture = ""
                candidateFrames = 0
                stableGesture = ""
                onInput(
                    HandInput(
                        x = 0.5f,
                        y = 0.5f,
                        gesture = "",
                        pinch = false,
                        twoHandSpread = null,
                        handCount = 0,
                        confidence = 0f
                    )
                )
                return
            }

            val firstHand = hands.first()
            val indexTip = firstHand.getOrNull(8)
            val thumbTip = firstHand.getOrNull(4)

            val sourceX = indexTip?.x() ?: 0.5f
            val sourceY = indexTip?.y() ?: 0.5f
            val (cursorX, cursorY) = mapToVisibleCrop(bitmap, sourceX, sourceY)

            if (indexTip != null && thumbTip != null) {
                val dx = (indexTip.x() - thumbTip.x()) * bitmap.width
                val dy = (indexTip.y() - thumbTip.y()) * bitmap.height
                val distance = hypot(dx, dy) / min(bitmap.width, bitmap.height).toFloat()
                pinchActive = if (pinchActive) {
                    distance < MIN_PINCH_EXIT
                } else {
                    distance < MIN_PINCH_ENTER
                }
            } else {
                pinchActive = false
            }

            val firstCategory = categories.getOrNull(0)?.firstOrNull()
            val categoryName = firstCategory?.categoryName().orEmpty()
            val categoryScore = firstCategory?.score() ?: 0f
            val rawGesture = categoryName
                .takeIf {
                    it.isNotBlank() &&
                        it != "None" &&
                        categoryScore >= MIN_GESTURE_CONFIDENCE
                }
                .orEmpty()
            val gesture = stabilizeGesture(rawGesture)

            val twoHandSpread = if (hands.size >= 2) {
                val wristA = hands[0].firstOrNull()
                val wristB = hands[1].firstOrNull()
                if (wristA != null && wristB != null) {
                    val dx = (wristA.x() - wristB.x()) * bitmap.width
                    val dy = (wristA.y() - wristB.y()) * bitmap.height
                    (hypot(dx, dy) / min(bitmap.width, bitmap.height))
                        .coerceIn(0.05, 2.0)
                        .toFloat()
                } else {
                    null
                }
            } else {
                null
            }

            val debugLandmarks = hands.take(2).map { hand ->
                hand.map { point ->
                    val (x, y) = mapToVisibleCrop(bitmap, point.x(), point.y())
                    HandPoint(x, y)
                }
            }

            onInput(
                HandInput(
                    x = cursorX,
                    y = cursorY,
                    gesture = gesture,
                    pinch = pinchActive,
                    twoHandSpread = twoHandSpread,
                    handCount = hands.size.coerceAtMost(2),
                    confidence = categoryScore.coerceIn(0f, 1f),
                    landmarks = debugLandmarks
                )
            )
        } catch (error: Exception) {
            // Keep the camera analyzer alive, but expose a useful error in the live HUD.
            onStatus("Ошибка распознавания рук: " + (error.message ?: "неизвестно"))
        } finally {
            mpImage?.close()
        }
    }

    /**
     * The camera background is drawn from a square 82% crop, not the entire 4:3 frame.
     * Remap landmarks into that same crop, otherwise the cursor and click point drift away
     * from the visible hand.
     */
    private fun mapToVisibleCrop(bitmap: Bitmap, x: Float, y: Float): Pair<Float, Float> {
        val side = min(bitmap.width, bitmap.height) * CAMERA_CROP_SCALE
        val maxX = bitmap.width - side
        val maxY = bitmap.height - side
        val left = maxX / 2f
        val top = maxY * ARSettings.cropY(appContext)
        val mappedX = ((x * bitmap.width - left) / side).coerceIn(0f, 1f)
        val mappedY = ((y * bitmap.height - top) / side).coerceIn(0f, 1f)
        return mappedX to mappedY
    }

    private fun stabilizeGesture(raw: String): String {
        if (raw == candidateGesture) {
            candidateFrames++
        } else {
            candidateGesture = raw
            candidateFrames = 1
        }

        if (candidateFrames >= 2) {
            stableGesture = candidateGesture
        }
        return stableGesture
    }

    fun close() {
        closed = true
        runCatching { recognizer?.close() }
        recognizer = null
    }
}
