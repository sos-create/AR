package com.soscreate.ar

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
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
    val handSide: String = "",
    val worldRay: WorldRay? = null,
    /** Negative drives page-down; zero means no left-fist scrolling. */
    val leftFistScrollDelta: Float = 0f
)

class HandGestureEngine(
    context: Context,
    private val onInput: (HandInput) -> Unit,
    private val onStatus: (String) -> Unit,
    private val headPoseAt: (Long) -> WorldAim? = { null },
    private val worldPoseAt: (Long) -> WorldCameraPose? = { null }
) {
    companion object {
        private const val MIN_MODEL_BYTES = 1_000_000L
        private const val OWNER_MATCH_THRESHOLD = 0.45f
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
    private val pinchCursorAnchor = PinchCursorAnchor()
    private val indexCursorFilter = HandCursorFilter()
    private val thumbCursorFilter = HandCursorFilter()
    private var activeHandSide = ""
    private var lastMediaPipeTimestampMs = 0L
    private var processedFrameIndex = 0L
    private val gestureConfidenceFilter = HandGestureConfidence(
        capacity = 5,
        minSwitchWeight = 1.45f,
        strongThreshold = 0.92f,
        emptyFramesToRelease = 2
    )
    private val pinchRatioFilter = PinchRatioFilter()
    private val pinchButtonController = PinchButtonController()
    private val contactClickController = ContactClickController()
    private val leftFistScrollController = LeftFistScrollController()
    private val leftFistPoseGate = PoseActivationGate(
        targetGesture = "Closed_Fist",
        enterFramesRequired = 2,
        releaseFramesRequired = 2,
        immediateReleaseGestures = setOf("Open_Palm"),
        minConfidence = 0.68f
    )
    private val quickMenuHoldDetector = QuickMenuHoldDetector(3_000L, 180L)

    private var calibrationActive = ARSettings.isOwnerHandCalibrationRequested(appContext)
    private var calibrationFrames = 0
    private var lastCalibrationStatus = 0L
    private var lastOwnerStatusAt = 0L
    private val calibrationWristBySide = mutableMapOf<String, Pair<Float, Float>>()
    private val lastOwnerWristBySide = mutableMapOf<String, Pair<Float, Float>>()
    private val lastOwnerWristFrameBySide = mutableMapOf<String, Long>()
    private val calibrationSamples = mutableMapOf<String, MutableList<FloatArray>>()

    init {
        if (calibrationActive) {
            onStatus("Калибровка профиля рук · управление уже доступно")
        }
        Thread({ initialize() }, "AR-Gesture-Model").apply {
            isDaemon = true
            start()
        }
    }

    private fun initialize() {
        try {
            onStatus("Загрузка модели распознавания рук…")
            val bytes = obtainModel()
            if (closed) return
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
            onStatus(
                if (calibrationActive) "Модель жестов готова · профиль калибруется"
                else "Модель жестов готова · управление активно"
            )
        } catch (error: Exception) {
            onStatus("Жесты недоступны: " + (error.message ?: "ошибка модели"))
        }
    }

    /** The gesture model is packaged inside the APK; runtime network access is not required. */
    private fun obtainModel(): ByteArray =
        appContext.assets.open("gesture_recognizer.task").use { input ->
            val bytes = input.readBytes()
            if (bytes.size < MIN_MODEL_BYTES) {
                throw IllegalStateException("Встроенная модель жестов повреждена или неполная")
            }
            bytes
        }

    fun process(bitmap: Bitmap) = process(bitmap, SystemClock.elapsedRealtime())

    fun process(bitmap: Bitmap, capturedAtMs: Long) {
        val current = recognizer
        if (current == null || closed || bitmap.isRecycled) return
        processedFrameIndex++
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
            if (calibrationActive) collectOwnerCalibration(rawHands, handedness, worldHands)
            if (rawHands.isEmpty()) {
                publishNoHands()
                return
            }
            val ownerProfiles = mapOf(
                "Left" to ARSettings.ownerHandProfile(appContext, "Left"),
                "Right" to ARSettings.ownerHandProfile(appContext, "Right")
            )
            val labels = rawHands.indices.map { index ->
                handedness.getOrNull(index)?.firstOrNull()
                    ?.takeIf { it.score() >= 0.20f }
                    ?.categoryName()
                    .orEmpty()
            }
            val fingerprints = rawHands.indices.map { index ->
                val worldFingerprint = worldHands.getOrNull(index)?.let { points ->
                    HandOwnerFingerprint.create(
                        points.map { point -> HandVectorPoint(point.x(), point.y(), point.z()) }
                    )
                }
                // The image-space fallback is used only when world landmarks are
                // unavailable or degenerate; it keeps first acquisition possible.
                worldFingerprint ?: rawHands.getOrNull(index)?.let { points ->
                    HandOwnerFingerprint.create(
                        points.map { point -> HandVectorPoint(point.x(), point.y(), point.z()) }
                    )
                }
            }
            val wristPositions = rawHands.map { hand ->
                hand.firstOrNull()?.let { wrist -> wrist.x() to wrist.y() }
            }
            val activeWristTracks = lastOwnerWristBySide.filter { (side, _) ->
                processedFrameIndex - (lastOwnerWristFrameBySide[side] ?: Long.MIN_VALUE) <= 15L
            }
            val actionIndices = OwnerHandSelection.selectIndices(
                handednessLabels = labels,
                candidateFingerprints = fingerprints,
                ownerProfiles = ownerProfiles,
                maximumDifference = OWNER_MATCH_THRESHOLD,
                candidateWristPositions = wristPositions,
                previousWristBySide = activeWristTracks,
                continuityRadius = 0.36f
            )
            actionIndices.forEach { index ->
                val side = labels.getOrNull(index).orEmpty()
                wristPositions.getOrNull(index)?.let { wrist ->
                    if (side.isNotBlank()) {
                        lastOwnerWristBySide[side] = wrist
                        lastOwnerWristFrameBySide[side] = processedFrameIndex
                    }
                }
            }
            if (actionIndices.isEmpty()) {
                publishNoHands()
                return
            }
            if (calibrationActive) {
                // Keep the live skeleton visible during calibration, but do not trigger UI actions.
                publishHands(
                    bitmap = bitmap,
                    allHands = rawHands,
                    hands = actionIndices.map { rawHands[it] },
                    categories = rawCategories,
                    handedness = handedness,
                    worldHands = worldHands,
                    originalIndices = actionIndices,
                    allowActions = false,
                    capturedAtMs = capturedAtMs
                )
                return
            }
            if (ownerProfiles.values.none { it != null }) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastOwnerStatusAt >= 2_500L) {
                    lastOwnerStatusAt = now
                    onStatus("Профиль владельца не задан · распознавание работает без калибровки")
                }
            }
            publishHands(
                bitmap = bitmap,
                allHands = rawHands,
                hands = actionIndices.map { rawHands[it] },
                categories = rawCategories,
                handedness = handedness,
                worldHands = worldHands,
                originalIndices = actionIndices,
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
        listOf("Left", "Right").forEach { side ->
            val candidates = hands.indices.filter { index ->
                val category = handedness.getOrNull(index)?.firstOrNull()
                category != null && category.score() >= 0.20f && category.categoryName() == side
            }
            if (candidates.isEmpty()) return@forEach
            val previousWrist = calibrationWristBySide[side]
            val selectedIndex = if (previousWrist == null) {
                candidates.first()
            } else {
                candidates.minByOrNull { index ->
                    val wrist = hands[index].firstOrNull()
                    if (wrist == null) Float.POSITIVE_INFINITY else {
                        kotlin.math.hypot(wrist.x() - previousWrist.first, wrist.y() - previousWrist.second)
                    }
                }?.takeIf { index ->
                    val wrist = hands[index].firstOrNull() ?: return@takeIf false
                    kotlin.math.hypot(wrist.x() - previousWrist.first, wrist.y() - previousWrist.second) <= 0.28f
                } ?: return@forEach
            }
            val wrist = hands[selectedIndex].firstOrNull() ?: return@forEach
            calibrationWristBySide[side] = wrist.x() to wrist.y()
            val worldFingerprint = worldHands.getOrNull(selectedIndex)?.let { points ->
                HandOwnerFingerprint.create(
                    points.map { HandVectorPoint(it.x(), it.y(), it.z()) }
                )
            }
            val fingerprint = worldFingerprint ?: hands[selectedIndex].let { points ->
                HandOwnerFingerprint.create(
                    points.map { HandVectorPoint(it.x(), it.y(), it.z()) }
                )
            } ?: return@forEach
            calibrationSamples.getOrPut(side) { mutableListOf() }.add(fingerprint)
        }
        val leftCount = calibrationSamples["Left"]?.size ?: 0
        val rightCount = calibrationSamples["Right"]?.size ?: 0
        val now = SystemClock.elapsedRealtime()
        if (now - lastCalibrationStatus >= 650L) {
            lastCalibrationStatus = now
            onStatus("Калибровка только твоих рук: левая $leftCount · правая $rightCount. Убери остальные руки из кадра.")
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
                onStatus(if (saved == 2) "Профили твоих рук сохранены · управление активно" else "Профиль руки сохранён · управление активно")
                calibrationSamples.clear()
                calibrationWristBySide.clear()
            }
        } else if (calibrationFrames >= CALIBRATION_MAX_FRAMES && leftCount == 0 && rightCount == 0) {
            calibrationFrames = 0
            calibrationWristBySide.clear()
            onStatus("Руки не распознаны · покажи только свои ладони целиком и держи их в кадре")
        }
    }

    private fun publishHands(
        bitmap: Bitmap,
        allHands: List<List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>>,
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

        // Detect the anatomical left hand independently from the pointer-hand selection.
        // This lets the right hand keep steering the cursor while the left fist scrolls.
        val leftLocalIndex = hands.indices.firstOrNull { localIndex ->
            val label = handedness.getOrNull(originalIndices[localIndex])?.firstOrNull()?.categoryName().orEmpty()
            QuickMenuGesture.isAnatomicalLeftHand(label, unmirroredBackCamera = true)
        }
        val leftFistScrollDelta = if (allowActions && leftLocalIndex != null) {
            val originalIndex = originalIndices[leftLocalIndex]
            val leftImagePoints = hands[leftLocalIndex].map { point -> HandPoint(point.x(), point.y(), point.z()) }
            val leftWorldPoints = worldHands.getOrNull(originalIndex)?.map { point -> HandPoint(point.x(), point.y(), point.z()) }.orEmpty()
            val leftPrediction = HandPoseClassifier.classifyWithConfidence(leftWorldPoints, leftImagePoints)
                ?: HandPoseClassifier.classifyWithConfidence(leftImagePoints, leftImagePoints)
            val modelGesture = categories.getOrNull(originalIndex)?.firstOrNull()
            val modelName = modelGesture?.categoryName().orEmpty()
            val modelScore = modelGesture?.score() ?: 0f
            val modelPrediction = if (
                modelName.isNotBlank() && modelName != "None" &&
                modelScore >= HandGestureLogic.MIN_GESTURE_CONFIDENCE
            ) GesturePrediction(modelName, modelScore) else null

            // A clear open-palm result is a safe release signal. Otherwise the geometric
            // 3D pose wins, and MediaPipe is used as a fallback only when geometry is invalid.
            val leftFistEvidence = when {
                modelPrediction?.name == "Open_Palm" && modelPrediction.confidence >= 0.72f ->
                    modelPrediction
                leftPrediction != null -> leftPrediction
                modelPrediction?.name == "Closed_Fist" -> modelPrediction
                else -> null
            }
            val fistClosed = leftFistPoseGate.update(leftFistEvidence, handPresent = true)
            val palmIndices = intArrayOf(0, 5, 9, 13, 17)
            val palmY = if (palmIndices.all { it < leftImagePoints.size }) {
                val centerX = palmIndices.map { leftImagePoints[it].x }.average().toFloat()
                val centerY = palmIndices.map { leftImagePoints[it].y }.average().toFloat()
                mapToVisibleCrop(bitmap, centerX, centerY).second
            } else Float.NaN
            leftFistScrollController.update(fistClosed, palmY)
        } else {
            leftFistPoseGate.reset()
            leftFistScrollController.update(fistClosed = false, palmY = Float.NaN)
        }

        // Use the anatomical right hand as the pointer whenever it is visible.
        // The left hand remains independently available for fist-based page scrolling.
        val rightHandIndices = hands.indices.filter { localIndex ->
            val label = handedness.getOrNull(originalIndices[localIndex])
                ?.firstOrNull()?.categoryName().orEmpty()
            QuickMenuGesture.isAnatomicalRightHand(label, unmirroredBackCamera = true)
        }
        val pointerCandidates = rightHandIndices.ifEmpty { hands.indices.toList() }
        val bestHandIndex = pointerCandidates.maxByOrNull { localIndex ->
            val candidate = categories.getOrNull(originalIndices[localIndex])?.firstOrNull()
            val score = candidate?.score() ?: 0f
            val name = candidate?.categoryName().orEmpty()
            if (name.isNotBlank() && name != "None" &&
                score >= HandGestureLogic.MIN_GESTURE_CONFIDENCE
            ) score + 1f else score
        } ?: 0

        // Keep the selected anatomical hand stable while it remains in the preferred set.
        val activeHandIndex = if (activeHandSide.isNotBlank()) {
            pointerCandidates.firstOrNull { localIndex ->
                handedness.getOrNull(originalIndices[localIndex])
                    ?.firstOrNull()?.categoryName().orEmpty() == activeHandSide
            } ?: bestHandIndex
        } else bestHandIndex
        val previousHandSide = activeHandSide
        activeHandSide = handedness.getOrNull(originalIndices[activeHandIndex])
            ?.firstOrNull()?.categoryName().orEmpty()
        var forceButtonRelease = false
        if (previousHandSide.isNotBlank() && activeHandSide.isNotBlank() &&
            previousHandSide != activeHandSide
        ) {
            indexCursorFilter.reset()
            thumbCursorFilter.reset()
            pinchCursorAnchor.reset()
            pinchRatioFilter.reset()
            forceButtonRelease = pinchButtonController.reset() == PinchButtonController.Signal.UP
        }

        val pointerHandIndex = activeHandIndex
        val pointerHand = hands[pointerHandIndex]
        val pointerWorldHand = worldHands.getOrNull(originalIndices[pointerHandIndex])
            ?.map { point -> HandPoint(point.x(), point.y(), point.z()) }
            .orEmpty()
        val imageHandPoints = pointerHand.map { point ->
            HandPoint(point.x(), point.y(), point.z())
        }
        // Prefer MediaPipe's 3D world coordinates (wrist rotation independent), but
        // fall back to image landmarks if this frame's world palm geometry is degenerate.
        val pinchDistanceRatio = HandGestureLogic.pinchRatio(pointerWorldHand)
            ?: HandGestureLogic.pinchRatio(imageHandPoints)
        val indexExtensionScore = HandPoseClassifier.indexExtensionScore(pointerWorldHand)
            ?: HandPoseClassifier.indexExtensionScore(imageHandPoints)
        val indexOpened = indexExtensionScore == null || indexExtensionScore >= 0.86f

        pinchActive = if (allowActions && !indexOpened) {
            pinchRatioFilter.update(pinchDistanceRatio)
        } else {
            pinchRatioFilter.reset()
        }
        val firmHoldContact = !indexOpened && indexExtensionScore != null &&
            indexExtensionScore < 0.86f && pinchDistanceRatio != null &&
            pinchDistanceRatio <= 0.20f

        val cursorTimeMs = capturedAtMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
        val indexTip = pointerHand.getOrNull(8)
        val rawIndexCursor = mapToVisibleCrop(
            bitmap,
            indexTip?.x() ?: 0.5f,
            indexTip?.y() ?: 0.5f
        )
        val indexCursor = indexCursorFilter.update(
            rawIndexCursor.first, rawIndexCursor.second, cursorTimeMs
        )
        val thumbCursor = pointerHand.getOrNull(4)?.let { tip ->
            val previousJoint = pointerHand.getOrNull(3)
            val contactPoint = HandGestureLogic.extendThumbTip(
                tip = HandPoint(tip.x(), tip.y(), tip.z()),
                previousJoint = previousJoint?.let { HandPoint(it.x(), it.y(), it.z()) }
            )
            val raw = mapToVisibleCrop(bitmap, contactPoint.x, contactPoint.y)
            thumbCursorFilter.update(raw.first, raw.second, cursorTimeMs)
        }

        // Two short index-to-thumb contacts create one click. A single contact held
        // continuously creates DOWN/UP for move or resize.
        val trackedButtonSignal = if (allowActions) {
            pinchButtonController.update(
                contact = pinchActive,
                handPresent = true,
                nowMs = SystemClock.elapsedRealtime(),
                allowHold = firmHoldContact
            )
        } else {
            pinchCursorAnchor.reset()
            pinchButtonController.reset()
        }
        val pinchButtonSignal = if (forceButtonRelease) {
            PinchButtonController.Signal.UP
        } else {
            trackedButtonSignal
        }

        val sourceCategoryIndex = originalIndices[activeHandIndex]
        val firstCategory = categories.getOrNull(sourceCategoryIndex)?.firstOrNull()
        val categoryName = firstCategory?.categoryName().orEmpty()
        val categoryScore = firstCategory?.score() ?: 0f
        val mediaPipeGesture = categoryName.takeIf {
            it.isNotBlank() && it != "None" &&
                categoryScore >= HandGestureLogic.MIN_GESTURE_CONFIDENCE
        }.orEmpty()

        val landmarkPrediction = HandPoseClassifier.classifyWithConfidence(
            pointerWorldHand, imageHandPoints
        ) ?: HandPoseClassifier.classifyWithConfidence(imageHandPoints, imageHandPoints)
        val mediaPipePrediction = mediaPipeGesture.takeIf { it.isNotBlank() }
            ?.let { GesturePrediction(it, categoryScore.coerceIn(0f, 1f)) }
        val prediction = GesturePredictionResolver.choose(
            landmarkPrediction = landmarkPrediction,
            mediaPipePrediction = mediaPipePrediction
        )
        val stableGesture = if (allowActions) gestureConfidenceFilter.update(prediction) else {
            gestureConfidenceFilter.reset()
            ""
        }
        val gesture = stableGesture
        val gestureConfidence = prediction?.confidence ?: 0f
        // Index-to-thumb pinch controls clicks and holds. The double-tap controller emits
        // CLICK after the second release; a single sustained contact emits DOWN/UP.
        val middleRingClick = if (allowActions) {
            contactClickController.update(
                contactPose = prediction?.name == "Middle_Ring_Click",
                handPresent = true
            )
        } else {
            contactClickController.reset()
            false
        }
        val buttonSignal = when {
            forceButtonRelease -> PinchButtonController.Signal.UP
            pinchButtonSignal == PinchButtonController.Signal.UP -> PinchButtonController.Signal.UP
            pinchButtonSignal == PinchButtonController.Signal.DOWN -> PinchButtonController.Signal.DOWN
            middleRingClick -> {
                pinchCursorAnchor.reset()
                PinchButtonController.Signal.CLICK
            }
            else -> pinchButtonSignal
        }

        val cursor = pinchCursorAnchor.resolve(
            indexCursor = indexCursor,
            thumbCursor = thumbCursor,
            pinchActive = pinchActive,
            signal = buttonSignal
        )
        val cursorX = cursor.first
        val cursorY = cursor.second

        val cameraPose = worldPoseAt(capturedAtMs)
        val worldRay = cameraPose?.let { pose ->
            CameraRayGeometry.toWorldRay(
                cursorX, cursorY, pose,
                ARSettings.aimYawOffset(appContext),
                ARSettings.aimPitchOffset(appContext)
            )
        }
        val worldAim = worldRay?.toAim() ?: headPoseAt(capturedAtMs)?.let { headPose ->
            CameraRayGeometry.toWorldAim(
                cursorX, cursorY, headPose.yaw, headPose.pitch,
                ARSettings.aimYawOffset(appContext),
                ARSettings.aimPitchOffset(appContext)
            )
        }

        // Both detected hands participate in two-hand scaling even when the owner profile
        // selects only one hand as the pointer. The profile must not disable the second hand.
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
                handSide = activeHandSide,
                worldRay = worldRay,
                leftFistScrollDelta = leftFistScrollDelta
            )
        )
    }

    private fun publishNoHands() {
        pinchActive = false
        pinchCursorAnchor.reset()
        indexCursorFilter.reset()
        thumbCursorFilter.reset()
        activeHandSide = ""
        leftFistScrollController.reset()
        leftFistPoseGate.reset()
        gestureConfidenceFilter.reset()
        pinchRatioFilter.reset()
        contactClickController.reset()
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
        contactClickController.reset()
        leftFistScrollController.reset()
        leftFistPoseGate.reset()
        quickMenuHoldDetector.reset()
        runCatching { recognizer?.close() }
        recognizer = null
    }
}
