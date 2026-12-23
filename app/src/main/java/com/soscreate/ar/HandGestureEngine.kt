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

data class HandPoint(val x: Float, val y: Float, val z: Float = 0f)

data class HandInput(
    /** Coordinates normalized to the exact square camera crop visible through the lenses. */
    val x: Float,
    val y: Float,
    val gesture: String,
    val pinch: Boolean,
    val twoHandSpread: Float?,
    val handCount: Int = 0,
    val confidence: Float = 0f,
    val landmarks: List<List<HandPoint>> = emptyList(),
    /** PinchButtonController.Signal name: NONE, CLICK, DOWN or UP. */
    val buttonSignal: String = "NONE",
    val buttonHeld: Boolean = false,
    val quickMenuOpened: Boolean = false,
    val quickMenuProgress: Float = 0f,
    val worldYaw: Float? = null,
    val worldPitch: Float? = null,
    val capturedAtMs: Long = 0L,
    val handSide: String = ""
)

class HandGestureEngine(
    context: Context,
    private val onInput: (HandInput) -> Unit,
    private val onStatus: (String) -> Unit,
    private val headPoseAt: (Long) -> WorldAim? = { null }
) {
    companion object {
        private const val MODEL_URL =
            "https://storage.googleapis.com/mediapipe-models/gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task"
        private const val MIN_MODEL_BYTES = 1_000_000L
        private const val OWNER_MATCH_THRESHOLD = 0.20f
        private const val CALIBRATION_MIN_SAMPLES = 12
        private const val CALIBRATION_MIN_FRAMES = 32
        private const val CALIBRATION_MAX_FRAMES = 78
    }

    private val appContext = context.applicationContext

    @Volatile
    private var recognizer: GestureRecognizer? = null

    @Volatile
    private var closed = false

    private var pinchActive = false
    private var activeHandSide = ""
    private var lastMediaPipeTimestampMs = 0L
    private val gestureConfidenceFilter = HandGestureConfidence()
    private val pinchRatioFilter = PinchRatioFilter()
    private val pinchButtonController = PinchButtonController()
    private val quickMenuHoldDetector = QuickMenuHoldDetector(3_000L, 180L)

    private var calibrationActive = ARSettings.isOwnerHandCalibrationRequested(appContext)
    private var calibrationFrames = 0
    private var lastCalibrationStatus = 0L
    private var lastOwnerMismatchStatus = 0L
    private val calibrationSamples = mutableMapOf<String, MutableList<FloatArray>>()

    init {
        if (calibrationActive) {
            onStatus("Калибровка рук владельца: покажи обе руки перед камерой")
        } else if (!ARSettings.hasOwnerHandProfiles(appContext)) {
            onStatus("Руки заблокированы до калибровки владельца в настройках")
        }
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
                .setMinHandDetectionConfidence(0.50f)
                .setMinHandPresenceConfidence(0.50f)
                .setMinTrackingConfidence(0.50f)
                .build()

            val created = GestureRecognizer.createFromOptions(appContext, options)
            if (closed) {
                created.close()
                return
            }
            recognizer = created
            onStatus(
                if (calibrationActive) "Модель готова · выполняется калибровка рук"
                else if (ARSettings.hasOwnerHandProfiles(appContext)) "Распознавание готово · фильтр владельца активен"
                else "Распознавание готово · требуется калибровка владельца"
            )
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

    fun process(bitmap: Bitmap) = process(bitmap, SystemClock.elapsedRealtime())

    fun process(bitmap: Bitmap, capturedAtMs: Long) {
        val current = recognizer
        if (current == null || closed || bitmap.isRecycled) return

        val frameTimestamp = if (capturedAtMs > lastMediaPipeTimestampMs) capturedAtMs else lastMediaPipeTimestampMs + 1L
        lastMediaPipeTimestampMs = frameTimestamp
        var mpImage: com.google.mediapipe.framework.image.MPImage? = null
        try {
            mpImage = BitmapImageBuilder(bitmap).build()
            val result = current.recognizeForVideo(mpImage, frameTimestamp)
            val rawHands = result.landmarks()
            val rawCategories = result.gestures()
            val handedness = result.handedness()
            val worldHands = result.worldLandmarks()

            if (calibrationActive) {
                collectOwnerCalibration(rawHands, handedness, worldHands)
                if (calibrationActive) {
                    publishHands(
                        bitmap = bitmap,
                        hands = rawHands,
                        categories = rawCategories,
                        handedness = handedness,
                        worldHands = worldHands,
                        originalIndices = rawHands.indices.toList(),
                        allowActions = false,
                        capturedAtMs = capturedAtMs
                    )
                    return
                }
            }

            val ownerIndices = rawHands.indices.filter { index ->
                val side = handedness.getOrNull(index)?.firstOrNull()?.categoryName().orEmpty()
                val reference = ARSettings.ownerHandProfile(appContext, side)
                val candidate = worldHands.getOrNull(index)?.let { points ->
                    HandOwnerFingerprint.create(
                        points.map { point ->
                            HandVectorPoint(point.x(), point.y(), point.z())
                        }
                    )
                }
                reference != null && candidate != null &&
                    HandOwnerFingerprint.matches(
                        reference,
                        candidate,
                        OWNER_MATCH_THRESHOLD
                    )
            }

            if (ownerIndices.isEmpty()) {
                if (rawHands.isNotEmpty()) {
                    // Keep the visual tracker alive even when the saved owner profile no
                    // longer matches this hand pose. Actions remain disabled until calibration
                    // matches, so another person cannot operate the interface by this fallback.
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastOwnerMismatchStatus >= 2_000L) {
                        lastOwnerMismatchStatus = now
                        onStatus(
                            if (ARSettings.hasOwnerHandProfiles(appContext)) {
                                "Рука обнаружена, но профиль владельца не совпал · повтори калибровку"
                            } else {
                                "Рука обнаружена · для управления нужна калибровка владельца"
                            }
                        )
                    }
                    publishHands(
                        bitmap = bitmap,
                        hands = rawHands,
                        categories = rawCategories,
                        handedness = handedness,
                        worldHands = worldHands,
                        originalIndices = rawHands.indices.toList(),
                        allowActions = false,
                        capturedAtMs = capturedAtMs
                    )
                } else {
                    publishNoHands()
                }
                return
            }

            publishHands(
                bitmap = bitmap,
                hands = ownerIndices.map { rawHands[it] },
                categories = rawCategories,
                handedness = handedness,
                worldHands = worldHands,
                originalIndices = ownerIndices,
                allowActions = true,
                capturedAtMs = capturedAtMs
            )
        } catch (error: Exception) {
            publishNoHands()
            onStatus("Ошибка распознавания рук: " + (error.message ?: "неизвестно"))
        } finally {
            mpImage?.close()
        }
    }

    private fun collectOwnerCalibration(
        hands: List<List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>>,
        handedness: List<List<com.google.mediapipe.tasks.components.containers.Category>>,
        worldHands: List<List<com.google.mediapipe.tasks.components.containers.Landmark>>
    ) {
        calibrationFrames++
        hands.indices.forEach { index ->
            val side = handedness.getOrNull(index)?.firstOrNull()?.categoryName().orEmpty()
            if (side != "Left" && side != "Right") return@forEach
            val points = worldHands.getOrNull(index) ?: return@forEach
            val fingerprint = HandOwnerFingerprint.create(
                points.map { HandVectorPoint(it.x(), it.y(), it.z()) }
            ) ?: return@forEach
            calibrationSamples.getOrPut(side) { mutableListOf() }.add(fingerprint)
        }

        val leftCount = calibrationSamples["Left"]?.size ?: 0
        val rightCount = calibrationSamples["Right"]?.size ?: 0
        val now = SystemClock.elapsedRealtime()
        if (now - lastCalibrationStatus >= 650L) {
            lastCalibrationStatus = now
            onStatus("Калибровка владельца: левая $leftCount · правая $rightCount")
        }

        val bothReady = leftCount >= CALIBRATION_MIN_SAMPLES &&
            rightCount >= CALIBRATION_MIN_SAMPLES &&
            calibrationFrames >= CALIBRATION_MIN_FRAMES
        val partialReady = calibrationFrames >= CALIBRATION_MAX_FRAMES &&
            (leftCount >= CALIBRATION_MIN_SAMPLES || rightCount >= CALIBRATION_MIN_SAMPLES)

        if (bothReady || partialReady) {
            var saved = 0
            listOf("Left", "Right").forEach { side ->
                val samples = calibrationSamples[side].orEmpty()
                val average = HandOwnerFingerprint.average(samples)
                if (average != null && samples.size >= CALIBRATION_MIN_SAMPLES) {
                    ARSettings.saveOwnerHandProfile(appContext, side, average)
                    saved++
                }
            }
            if (saved > 0) {
                ARSettings.finishOwnerHandCalibration(appContext)
                calibrationActive = false
                onStatus(
                    if (saved == 2) "Калибровка завершена · распознаются только две руки владельца"
                    else "Калибровка завершена для одной руки · для управления двумя руками повтори калибровку"
                )
                calibrationSamples.clear()
            }
        } else if (calibrationFrames >= CALIBRATION_MAX_FRAMES && leftCount == 0 && rightCount == 0) {
            calibrationFrames = 0
            onStatus("Руки не распознаны · покажи ладони целиком и держи их в кадре")
        }
    }

    private fun publishHands(
        bitmap: Bitmap,
        hands: List<List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>>,
        categories: List<List<com.google.mediapipe.tasks.components.containers.Category>>,
        handedness: List<List<com.google.mediapipe.tasks.components.containers.Category>>,
        worldHands: List<List<com.google.mediapipe.tasks.components.containers.Landmark>>,
        originalIndices: List<Int>,
        allowActions: Boolean,
        capturedAtMs: Long
    ) {
        if (hands.isEmpty()) {
            publishNoHands()
            return
        }

        val bestHandIndex = hands.indices.maxByOrNull { localIndex ->
            val candidate = categories.getOrNull(originalIndices[localIndex])?.firstOrNull()
            val score = candidate?.score() ?: 0f
            val name = candidate?.categoryName().orEmpty()
            if (name.isNotBlank() && name != "None" &&
                score >= HandGestureLogic.MIN_GESTURE_CONFIDENCE
            ) score + 1f else score
        } ?: 0

        // Keep one anatomical hand as the pointer while it remains visible.
        val activeHandIndex = if (activeHandSide.isNotBlank()) {
            hands.indices.firstOrNull { localIndex ->
                handedness.getOrNull(originalIndices[localIndex])
                    ?.firstOrNull()?.categoryName().orEmpty() == activeHandSide
            } ?: bestHandIndex
        } else bestHandIndex
        activeHandSide = handedness.getOrNull(originalIndices[activeHandIndex])
            ?.firstOrNull()?.categoryName().orEmpty()

        val pointerHandIndex = activeHandIndex
        val pointerHand = hands[pointerHandIndex]
        val pointerWorldHand = worldHands.getOrNull(originalIndices[pointerHandIndex])
            ?.map { point -> HandPoint(point.x(), point.y(), point.z()) }
            .orEmpty()
        val imageHandPoints = pointerHand.map { point ->
            HandPoint(point.x(), point.y(), point.z())
        }
        val pinchDistanceRatio = HandGestureLogic.pinchRatio(
            pointerWorldHand.ifEmpty { imageHandPoints }
        )

        pinchActive = if (allowActions) {
            pinchRatioFilter.update(pinchDistanceRatio, pinchButtonController.isHeld)
        } else {
            pinchRatioFilter.reset()
        }

        val indexTip = pointerHand.getOrNull(8)
        val thumbTip = pointerHand.getOrNull(4)

        val sourceX: Float
        val sourceY: Float
        if (pinchActive && thumbTip != null) {
            // During a pinch, anchor the cursor to the visible thumb tip (not the
            // midpoint between fingertips), so the virtual click lands where the thumb touches.
            sourceX = thumbTip.x()
            sourceY = thumbTip.y()
        } else {
            // Pointing mode: the index fingertip is the cursor.
            sourceX = indexTip?.x() ?: 0.5f
            sourceY = indexTip?.y() ?: 0.5f
        }
        val (cursorX, cursorY) = mapToVisibleCrop(bitmap, sourceX, sourceY)

        val sourceCategoryIndex = originalIndices[activeHandIndex]
        val firstCategory = categories.getOrNull(sourceCategoryIndex)?.firstOrNull()
        val categoryName = firstCategory?.categoryName().orEmpty()
        val categoryScore = firstCategory?.score() ?: 0f
        val mediaPipeGesture = categoryName.takeIf {
            it.isNotBlank() && it != "None" &&
                categoryScore >= HandGestureLogic.MIN_GESTURE_CONFIDENCE
        }.orEmpty()

        val landmarkPrediction = HandPoseClassifier.classifyWithConfidence(
            pointerWorldHand.ifEmpty { imageHandPoints },
            imageHandPoints
        )
        val mediaPipePrediction = mediaPipeGesture.takeIf { it.isNotBlank() }
            ?.let { GesturePrediction(it, categoryScore.coerceIn(0f, 1f)) }
        val prediction = when {
            landmarkPrediction != null && landmarkPrediction.confidence >= 0.56f -> landmarkPrediction
            mediaPipePrediction != null -> mediaPipePrediction
            else -> landmarkPrediction
        }
        val gesture = if (allowActions) gestureConfidenceFilter.update(prediction) else {
            gestureConfidenceFilter.reset()
            ""
        }
        val gestureConfidence = prediction?.confidence ?: 0f
        val worldAim = headPoseAt(capturedAtMs)?.let { headPose ->
            CameraRayGeometry.toWorldAim(
                cursorX, cursorY, headPose.yaw, headPose.pitch,
                ARSettings.aimYawOffset(appContext),
                ARSettings.aimPitchOffset(appContext)
            )
        }

        val twoHandSpread = if (hands.size >= 2 && allowActions) {
            val wristA = hands[0].firstOrNull()
            val wristB = hands[1].firstOrNull()
            if (wristA != null && wristB != null) {
                val dx = (wristA.x() - wristB.x()) * bitmap.width
                val dy = (wristA.y() - wristB.y()) * bitmap.height
                (hypot(dx, dy) / min(bitmap.width, bitmap.height).toFloat())
                    .coerceIn(0.05f, 2.0f)
            } else null
        } else null

        val quickMenuPoseVisible = allowActions && hands.indices.any { localIndex ->
            val categoryIndex = originalIndices[localIndex]
            val mediaPipeSide = handedness.getOrNull(categoryIndex)
                ?.firstOrNull()?.categoryName().orEmpty()
            val points = hands[localIndex].map { point ->
                HandPoint(point.x(), point.y(), point.z())
            }
            val worldPoints = worldHands.getOrNull(categoryIndex)?.map { point ->
                HandPoint(point.x(), point.y(), point.z())
            }.orEmpty()
            QuickMenuGesture.matchesRightHandPose(
                mediaPipeLabel = mediaPipeSide,
                points = points,
                unmirroredBackCamera = true,
                worldPoints = worldPoints.ifEmpty { points }
            )
        }
        val nowMs = SystemClock.elapsedRealtime()
        val quickMenuOpened = if (allowActions) {
            quickMenuHoldDetector.update(quickMenuPoseVisible, nowMs)
        } else {
            quickMenuHoldDetector.reset()
            false
        }
        val quickMenuProgress = if (allowActions) {
            quickMenuHoldDetector.progress(nowMs)
        } else {
            0f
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
                HandPoint(x, y, point.z())
            }
        }

        val buttonSignal = if (allowActions) {
            pinchButtonController.update(
                contact = pinchActive,
                handPresent = true,
                nowMs = SystemClock.elapsedRealtime()
            )
        } else {
            pinchButtonController.reset()
        }

        onInput(
            HandInput(
                x = cursorX,
                y = cursorY,
                gesture = gesture,
                pinch = pinchActive,
                twoHandSpread = twoHandSpread,
                handCount = hands.size.coerceAtMost(2),
                confidence = gestureConfidence,
                landmarks = debugLandmarks,
                buttonSignal = buttonSignal.name,
                buttonHeld = pinchButtonController.isHeld,
                quickMenuOpened = quickMenuOpened,
                quickMenuProgress = quickMenuProgress,
                worldYaw = worldAim?.yaw,
                worldPitch = worldAim?.pitch,
                capturedAtMs = capturedAtMs,
                handSide = activeHandSide
            )
        )
    }

    private fun publishNoHands() {
        pinchActive = false
        activeHandSide = ""
        gestureConfidenceFilter.reset()
        pinchRatioFilter.reset()
        quickMenuHoldDetector.update(false, SystemClock.elapsedRealtime())
        val buttonSignal = pinchButtonController.update(
            contact = false,
            handPresent = false,
            nowMs = SystemClock.elapsedRealtime()
        )
        onInput(
            HandInput(
                x = 0.5f,
                y = 0.5f,
                gesture = "",
                pinch = false,
                twoHandSpread = null,
                handCount = 0,
                confidence = 0f,
                buttonSignal = buttonSignal.name,
                buttonHeld = false
            )
        )
    }

    private fun mapToVisibleCrop(
        bitmap: Bitmap,
        x: Float,
        y: Float
    ): Pair<Float, Float> = HandGestureLogic.mapToVisibleCrop(
        bitmap.width,
        bitmap.height,
        x,
        y,
        ARSettings.cropY(appContext)
    )

    fun close() {
        closed = true
        pinchButtonController.reset()
        quickMenuHoldDetector.reset()
        runCatching { recognizer?.close() }
        recognizer = null
    }
}
