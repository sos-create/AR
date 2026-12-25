package com.soscreate.ar

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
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
    /** One-frame direct index-finger poke event. */
    val pokePressed: Boolean = false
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
    private val palmCursorFilter = HandCursorFilter()
    private var activeHandSide = ""
    private var lastMediaPipeTimestampMs = 0L
    private var processedFrameIndex = 0L
    private val pinchRatioFilter = PinchRatioFilter()
    private val pinchButtonController = PinchButtonController()
    private val palmGrabLatch = StablePoseLatch(2, 2)
    private val pokeDetector = IndexPokeDetector()
    private val quickMenuHoldDetector = QuickMenuHoldDetector(900L, 120L)
    private val pointerSelector = HandPointerSelector()
    private val handSmoothers = HashMap<String, HandLandmarkSmoother>()
    private var palmPinchWasActive = false
    private var lastTwoHandSpread: Float? = null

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

    private fun createRecognizer(bytes: ByteArray, delegate: Delegate?): GestureRecognizer {
        val buffer = ByteBuffer.allocateDirect(bytes.size)
        buffer.put(bytes)
        buffer.rewind()
        val base = BaseOptions.builder().setModelAssetBuffer(buffer)
        if (delegate != null) base.setDelegate(delegate)
        val options = GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(base.build())
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.35f)
            .setMinHandPresenceConfidence(0.40f)
            .setMinTrackingConfidence(0.35f)
            .build()
        return GestureRecognizer.createFromOptions(appContext, options)
    }

    private fun initialize() {
        try {
            onStatus("Загрузка модели рук · подготовка GPU…")
            val bytes = obtainModel()
            if (closed) return
            val pair = try {
                createRecognizer(bytes, Delegate.GPU) to "GPU"
            } catch (gpuError: Throwable) {
                onStatus("GPU недоступен · включаю CPU-режим распознавания")
                createRecognizer(bytes, null) to "CPU"
            }
            val created = pair.first
            val backend = pair.second
            if (closed) { created.close(); return }
            synchronized(this) { if (closed) { created.close(); return }; recognizer = created }
            onStatus(if (calibrationActive) "Руки отслеживаются · $backend · профиль калибруется"
                else "Отслеживание рук активно · $backend · до 2 рук")
        } catch (error: Throwable) {
            onStatus("Жесты недоступны: " + (error.message ?: error.javaClass.simpleName))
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

    @Synchronized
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
                hands = actionIndices.map { rawHands[it] },
                categories = rawCategories,
                handedness = handedness,
                worldHands = worldHands,
                originalIndices = actionIndices,
                allowActions = true,
                capturedAtMs = capturedAtMs
            )
        } catch (error: Throwable) {
            // MediaPipe may surface native/runtime failures as Error subclasses as well as
            // Exceptions. Keep a single bad frame from killing the inference worker.
            publishNoHands()
            onStatus("Ошибка распознавания рук: " + (error.message ?: error.javaClass.simpleName))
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
        hands: List<List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>>,
        categories: List<List<com.google.mediapipe.tasks.components.containers.Category>>,
        handedness: List<List<com.google.mediapipe.tasks.components.containers.Category>>,
        worldHands: List<List<com.google.mediapipe.tasks.components.containers.Landmark>>,
        originalIndices: List<Int>,
        allowActions: Boolean,
        capturedAtMs: Long
    ) {
        if (hands.isEmpty()) { publishNoHands(); return }

        // Do not identify a physical hand by MediaPipe's Left/Right class alone. That label
        // can flip when a rear-camera hand rolls or fingers become occluded. Track the wrist
        // across frames instead, and only reset a grab when the tracked wrist is actually lost.
        val candidates = hands.mapIndexed { localIndex, hand ->
            val originalIndex = originalIndices[localIndex]
            val wrist = hand.firstOrNull()
            val label = handedness.getOrNull(originalIndex)?.firstOrNull()?.categoryName().orEmpty()
            val categoryScore = categories.getOrNull(originalIndex)?.firstOrNull()?.score() ?: 0f
            HandPointerCandidate(
                wristX = wrist?.x() ?: Float.NaN,
                wristY = wrist?.y() ?: Float.NaN,
                preferred = QuickMenuGesture.isAnatomicalRightHand(label, true),
                confidence = categoryScore
            )
        }
        val selection = pointerSelector.select(candidates)
        if (selection == null) { publishNoHands(); return }
        val activeIndex = selection.index

        var forceRelease = false
        if (selection.switched) {
            indexCursorFilter.reset()
            thumbCursorFilter.reset()
            palmCursorFilter.reset()
            pinchCursorAnchor.reset()
            pinchRatioFilter.reset()
            palmGrabLatch.reset()
            pokeDetector.reset()
            palmPinchWasActive = false
            handSmoothers.clear()
            forceRelease = pinchButtonController.reset() == PinchButtonController.Signal.UP
        }

        // Stable smoothing channels ("pointer" and "secondary") survive handedness label
        // changes and MediaPipe output-order changes. The pointer track is kept independent.
        val smoothed = hands.mapIndexed { localIndex, hand ->
            val originalIndex = originalIndices[localIndex]
            val image = hand.map { HandPoint(it.x(), it.y(), it.z()) }
            val modelWorld = worldHands.getOrNull(originalIndex)
                ?.map { HandPoint(it.x(), it.y(), it.z()) }.orEmpty()
            val world = if (modelWorld.size >= 21) modelWorld else image
            val key = if (localIndex == activeIndex) "pointer" else "secondary"
            handSmoothers.getOrPut(key) { HandLandmarkSmoother() }
                .update(image, world, capturedAtMs)
        }
        val imageHands = smoothed.map { it.image }
        val worldHandsFiltered = smoothed.map { it.world }

        val sourceIndex = originalIndices[activeIndex]
        activeHandSide = handedness.getOrNull(sourceIndex)?.firstOrNull()?.categoryName().orEmpty()
        val pointerHand = imageHands[activeIndex]
        val pointerWorld = worldHandsFiltered[activeIndex].takeIf { it.size >= 21 } ?: pointerHand

        val pinchDistanceRatio = HandGestureLogic.pinchRatio(pointerWorld)
            ?: HandGestureLogic.pinchRatio(pointerHand)
        pinchActive = if (allowActions) pinchRatioFilter.update(pinchDistanceRatio)
            else pinchRatioFilter.reset()

        val category = categories.getOrNull(sourceIndex)?.firstOrNull()
        val categoryName = category?.categoryName().orEmpty()
        val categoryScore = (category?.score() ?: 0f).coerceIn(0f, 1f)

        // Palm grab uses the model's stable closed-fist class and steers from the palm centre,
        // not from the curled index fingertip.
        val palmGrabPose = categoryName == "Closed_Fist" && categoryScore >= 0.52f
        val palmGrab = if (allowActions) palmGrabLatch.update(palmGrabPose)
            else { palmGrabLatch.reset(); false }

        val cursorTimeMs = capturedAtMs.takeIf { it > 0L } ?: SystemClock.elapsedRealtime()
        val indexTip = pointerHand.getOrNull(8)
        val rawIndex = mapToVisibleCrop(bitmap, indexTip?.x ?: 0.5f, indexTip?.y ?: 0.5f)
        val filteredIndex = indexCursorFilter.update(rawIndex.first, rawIndex.second, cursorTimeMs)

        val thumbCursor = pointerHand.getOrNull(4)?.let { tip ->
            val contact = HandGestureLogic.extendThumbTip(tip, pointerHand.getOrNull(3))
            val raw = mapToVisibleCrop(bitmap, contact.x, contact.y)
            thumbCursorFilter.update(raw.first, raw.second, cursorTimeMs)
        }

        val palmCentre = if (pointerHand.size >= 21) {
            val indices = intArrayOf(0, 5, 9, 13, 17)
            val centreX = indices.map { pointerHand[it].x }.average().toFloat()
            val centreY = indices.map { pointerHand[it].y }.average().toFloat()
            mapToVisibleCrop(bitmap, centreX, centreY)
        } else filteredIndex
        val filteredPalm = palmCursorFilter.update(palmCentre.first, palmCentre.second, cursorTimeMs)
        val indexCursor = if (palmGrab) filteredPalm else filteredIndex

        val palmFacingCamera = QuickMenuGesture.isPalmFacingCamera(pointerWorld)
        val palmPinch = allowActions && pinchActive && palmFacingCamera
        val nowMs = SystemClock.elapsedRealtime()
        val menuOpened = if (allowActions) quickMenuHoldDetector.update(palmPinch, nowMs)
            else { quickMenuHoldDetector.reset(); false }
        val wasPalmPinch = palmPinchWasActive
        palmPinchWasActive = palmPinch
        val suppressNormalPinch = palmPinch || (wasPalmPinch && !palmPinch)

        val trackedSignal = if (allowActions && !suppressNormalPinch) {
            pinchButtonController.update(
                contact = pinchActive || palmGrab,
                handPresent = true,
                nowMs = nowMs,
                allowHold = true,
                clickOnRelease = pinchActive
            )
        } else {
            pinchButtonController.reset()
        }
        val buttonSignal = if (forceRelease) PinchButtonController.Signal.UP else trackedSignal

        // Direct poke uses the index fingertip's depth relative to the index knuckle.
        val indexProtrusion = if (pointerWorld.size >= 21) {
            val dx = pointerWorld[5].x - pointerWorld[17].x
            val dy = pointerWorld[5].y - pointerWorld[17].y
            val dz = pointerWorld[5].z - pointerWorld[17].z
            val palmWidth = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.0001f)
            (pointerWorld[5].z - pointerWorld[8].z) / palmWidth
        } else null
        val isPointing = categoryName == "Pointing_Up" && categoryScore >= 0.58f
        val pokePressed = if (allowActions && !pinchActive && !palmGrab && !palmPinch) {
            pokeDetector.update(isPointing, indexProtrusion)
        } else {
            pokeDetector.reset()
            false
        }

        val cursor = pinchCursorAnchor.resolve(
            indexCursor = indexCursor,
            thumbCursor = thumbCursor,
            pinchActive = pinchActive,
            signal = buttonSignal
        )
        val cameraPose = worldPoseAt(capturedAtMs)
        val worldRay = cameraPose?.let { pose ->
            CameraRayGeometry.toWorldRay(
                cursor.first, cursor.second, pose,
                ARSettings.aimYawOffset(appContext),
                ARSettings.aimPitchOffset(appContext)
            )
        }
        val worldAim = worldRay?.toAim() ?: headPoseAt(capturedAtMs)?.let { headPose ->
            CameraRayGeometry.toWorldAim(
                cursor.first, cursor.second, headPose.yaw, headPose.pitch,
                ARSettings.aimYawOffset(appContext),
                ARSettings.aimPitchOffset(appContext)
            )
        }

        val twoHandSpread = if (hands.size >= 2 && allowActions) {
            val wristA = imageHands[0].firstOrNull()
            val wristB = imageHands[1].firstOrNull()
            if (wristA != null && wristB != null) {
                val dx = (wristA.x - wristB.x) * bitmap.width
                val dy = (wristA.y - wristB.y) * bitmap.height
                val raw = (hypot(dx, dy) / min(bitmap.width, bitmap.height).toFloat())
                    .coerceIn(0.05f, 2.0f)
                (lastTwoHandSpread?.let { it + (raw - it) * 0.42f } ?: raw).also {
                    lastTwoHandSpread = it
                }
            } else null
        } else {
            lastTwoHandSpread = null
            null
        }

        val debugLandmarks = imageHands.take(2).map { hand ->
            hand.map { point ->
                val (x, y) = HandGestureLogic.mapToVisibleCropUnclamped(
                    bitmap.width, bitmap.height, point.x, point.y, ARSettings.cropY(appContext)
                )
                HandPoint(x, y, point.z)
            }
        }
        val interaction = when {
            palmPinch -> "PALM_PINCH"
            palmGrab && pinchButtonController.isHeld -> "PALM_GRAB"
            pinchButtonController.isHeld -> "PINCH_DRAG"
            palmGrab -> "PALM_GRAB"
            pinchActive -> "PINCH"
            pokePressed -> "POKE"
            hands.size >= 2 -> "TWO_HAND"
            else -> "RAY"
        }
        onInput(
            HandInput(
                x = cursor.first, y = cursor.second, gesture = interaction, pinch = pinchActive,
                twoHandSpread = twoHandSpread, handCount = hands.size.coerceAtMost(2),
                confidence = categoryScore, landmarks = debugLandmarks,
                buttonSignal = buttonSignal.name, buttonHeld = pinchButtonController.isHeld,
                quickMenuOpened = menuOpened,
                quickMenuProgress = if (allowActions) quickMenuHoldDetector.progress(nowMs) else 0f,
                worldYaw = worldAim?.yaw, worldPitch = worldAim?.pitch,
                capturedAtMs = capturedAtMs, handSide = activeHandSide,
                worldRay = worldRay, pokePressed = pokePressed
            )
        )
    }

    private fun publishNoHands() {
        pinchActive=false
        pinchCursorAnchor.reset()
        indexCursorFilter.reset()
        thumbCursorFilter.reset()
        palmCursorFilter.reset()
        pointerSelector.reset()
        activeHandSide=""
        handSmoothers.values.forEach{it.reset()}
        handSmoothers.clear()
        palmGrabLatch.reset()
        pokeDetector.reset()
        palmPinchWasActive=false
        lastTwoHandSpread=null
        quickMenuHoldDetector.reset()
        val signal=pinchButtonController.update(false,false,SystemClock.elapsedRealtime())
        onInput(HandInput(
            x=0.5f,y=0.5f,gesture="",pinch=false,twoHandSpread=null,
            handCount=0,confidence=0f,buttonSignal=signal.name,buttonHeld=false
        ))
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

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        pinchButtonController.reset()
        pinchRatioFilter.reset()
        palmGrabLatch.reset()
        pokeDetector.reset()
        quickMenuHoldDetector.reset()
        handSmoothers.clear()
        palmPinchWasActive = false
        runCatching { recognizer?.close() }
        recognizer = null
    }
}
