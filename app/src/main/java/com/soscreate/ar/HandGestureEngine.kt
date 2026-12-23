package com.soscreate.ar

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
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
    }

    private val appContext = context.applicationContext

    @Volatile
    private var recognizer: GestureRecognizer? = null

    @Volatile
    private var closed = false

    private var pinchActive = false
    private val gestureStabilizer = GestureStabilizer(framesRequired = 2)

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
                .setRunningMode(RunningMode.VIDEO)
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
            val result = current.recognizeForVideo(mpImage, SystemClock.elapsedRealtime())
            val hands = result.landmarks()
            val categories = result.gestures()

            if (hands.isEmpty()) {
                pinchActive = false
                gestureStabilizer.reset()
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

            // Prefer the hand whose gesture classifier is most confident. This keeps the
            // pointer attached to the same clearly posed hand when both hands are visible.
            val activeHandIndex = hands.indices.maxByOrNull { index ->
                val candidate = categories.getOrNull(index)?.firstOrNull()
                val name = candidate?.categoryName().orEmpty()
                val score = candidate?.score() ?: 0f
                if (name.isNotBlank() && name != "None" &&
                    score >= HandGestureLogic.MIN_GESTURE_CONFIDENCE
                ) {
                    score + 1f
                } else {
                    score
                }
            } ?: 0

            // A pinch may be made with either hand. Do not bind it only to the hand
            // whose canned gesture label happens to have the highest classifier score.
            val pinchCandidate = hands.mapIndexedNotNull { index, hand ->
                val indexLandmark = hand.getOrNull(8)
                val thumbLandmark = hand.getOrNull(4)
                if (indexLandmark == null || thumbLandmark == null) {
                    null
                } else {
                    val dx = (indexLandmark.x() - thumbLandmark.x()) * bitmap.width
                    val dy = (indexLandmark.y() - thumbLandmark.y()) * bitmap.height
                    val distance = hypot(dx, dy) / min(bitmap.width, bitmap.height).toFloat()
                    index to distance
                }
            }.minByOrNull { it.second }

            pinchActive = pinchCandidate?.let {
                HandGestureLogic.isPinching(it.second, pinchActive)
            } ?: false

            val pointerHandIndex = if (pinchActive) {
                pinchCandidate?.first ?: activeHandIndex
            } else {
                activeHandIndex
            }
            val firstHand = hands[pointerHandIndex]
            val indexTip = firstHand.getOrNull(8)

            val sourceX = indexTip?.x() ?: 0.5f
            val sourceY = indexTip?.y() ?: 0.5f
            val (cursorX, cursorY) = mapToVisibleCrop(bitmap, sourceX, sourceY)

            val firstCategory = categories.getOrNull(activeHandIndex)?.firstOrNull()
            val categoryName = firstCategory?.categoryName().orEmpty()
            val categoryScore = firstCategory?.score() ?: 0f
            val rawGesture = categoryName
                .takeIf {
                    it.isNotBlank() &&
                        it != "None" &&
                        categoryScore >= HandGestureLogic.MIN_GESTURE_CONFIDENCE
                }
                .orEmpty()
            val gesture = stabilizeGesture(rawGesture)

            val twoHandSpread = if (hands.size >= 2) {
                val wristA = hands[0].firstOrNull()
                val wristB = hands[1].firstOrNull()
                if (wristA != null && wristB != null) {
                    val dx = (wristA.x() - wristB.x()) * bitmap.width
                    val dy = (wristA.y() - wristB.y()) * bitmap.height
                    (hypot(dx, dy) / min(bitmap.width, bitmap.height).toFloat())
                        .coerceIn(0.05f, 2.0f)
                } else {
                    null
                }
            } else {
                null
            }

            val debugLandmarks = hands.take(2).map { hand ->
                hand.map { point ->
                    val (x, y) = HandGestureLogic.mapToVisibleCropUnclamped(
                        bitmap.width,
                        bitmap.height,
                        point.x(),
                        point.y(),
                        ARSettings.cropY(appContext)
                    )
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
                    confidence = if (rawGesture.isNotBlank()) categoryScore.coerceIn(0f, 1f) else 0f,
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
    private fun mapToVisibleCrop(bitmap: Bitmap, x: Float, y: Float): Pair<Float, Float> =
        HandGestureLogic.mapToVisibleCrop(
            bitmap.width,
            bitmap.height,
            x,
            y,
            ARSettings.cropY(appContext)
        )

    private fun stabilizeGesture(raw: String): String = gestureStabilizer.update(raw)

    fun close() {
        closed = true
        runCatching { recognizer?.close() }
        recognizer = null
    }
}
