package com.soscreate.ar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.min

enum class SceneKind { HOME, SPACE }

data class VrAppItem(
    val label: String,
    val packageName: String
)

class StereoSceneView(
    context: Context,
    private val sceneKind: SceneKind
) : View(context) {

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.4f)
        color = Color.argb(150, 182, 190, 230)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(13f)
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(22f)
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(188, 195, 220)
        textSize = dp(10f)
    }
    private val handLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(71, 220, 180)
        strokeWidth = dp(1.7f)
        style = Paint.Style.STROKE
    }
    private val handPointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val handGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(65, 60, 245, 205)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val handHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 60, 245, 205)
        style = Paint.Style.FILL
    }
    private val handJointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(115, 255, 224)
        style = Paint.Style.FILL
    }
    private val handTipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val handPalmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(52, 89, 222, 197)
        style = Paint.Style.FILL
    }
    private val handContourPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(205, 15, 52, 74)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val handSkinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 77, 194, 179)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val handHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(155, 190, 255, 242)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val handNailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(225, 214, 255, 247)
        style = Paint.Style.FILL
    }
    private val thumbAnchorRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 194, 75)
        style = Paint.Style.STROKE
        strokeWidth = dp(2.4f)
    }
    private val thumbAnchorCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val handPalmEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 145, 255, 232)
        style = Paint.Style.STROKE
        strokeWidth = dp(1.3f)
    }
    private val hudTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(10f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val hudBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 7, 12, 27)
        style = Paint.Style.FILL
    }
    private val windowClosePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(190, 48, 65)
        style = Paint.Style.FILL
    }
    private val windowCloseGlyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = dp(2.2f)
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }

    private var cameraFrame: Bitmap? = null
    private var panelFrame: Bitmap? = null
    private var spatialWindows: List<VrSpatialWindow> = emptyList()
    private val spatialMeshCache = HashMap<Int, FloatArray>()
    private val reusableWindowOutlinePath = android.graphics.Path()
    private var customBackground: Bitmap? = loadCustomBackground()

    private var yaw = 0f
    private var pitch = 0f
    private var roll = 0f
    private var rawHeadPitch = 0f
    private val headPitchGate = HeadPitchGate()
    private var keyboardPitchTrackingActive = false
    private var worldCameraPose: WorldCameraPose? = null
    private var sensorYawOffset = 0f
    private var sensorPitchOffset = 0f
    private var sensorRollOffset = 0f
    private var pointerWorldRay: WorldRay? = null
    private var browserAnchorX = Float.NaN
    private var browserAnchorY = Float.NaN
    private var browserAnchorZ = Float.NaN
    private var browserWorldAnchored = false

    private var pointerX = 0.5f
    private var pointerY = 0.5f
    private var pointerVisible = false
    private var gazeReticleEnabled = true
    private var pointerWorldAim: WorldAim? = null
    private val worldAimFilters = HashMap<String, AngularAimFilter>()
    private var activeAimHandSide = ""
    private var lastGesture = ""
    private var wasPinching = false
    private var lastHandX = 0f
    private var lastHandY = 0f

    private var panelScale = 1.12f
    private var panelOffsetX = 0f
    private var panelOffsetY = 0f
    private var panelAnchorYaw = 0f
    private var panelAnchorPitch = 0f

    private var homePage = 0
    private var homeAppsPage = 0
    private var installedApps: List<VrAppItem> = emptyList()
    private var quickMenuVisible = false
    private var quickAppsPage = 0
    private var quickMenuProgress = 0f
    private var spatialKeyboard: VrSpatialKeyboardState? = null
        set(value) {
            val wasVisible = field != null
            field = value
            val enabled = value != null
            if (enabled != wasVisible) {
                keyboardPitchTrackingActive = enabled
                pitch = rawHeadPitch
                onKeyboardPitchTrackingChanged?.invoke(enabled)
            }
        }

    private var cameraStatus = "Ожидание камеры"
    private var gestureStatus = "Модель жестов ещё не загружена"
    private var detectedHandCount = 0
    private var detectedGesture = ""
    private var gestureConfidence = 0f
    private var detectedLandmarks: List<List<HandPoint>> = emptyList()
    private var pinchDetected = false
    private var thumbContactActive = false
    private var clickMarkerUntilMs = 0L
    private var clickMarkerX = 0f
    private var clickMarkerY = 0f
    private val worldClickAnchor = WorldCursorAnchor()
    private var twoHandsDetected = false
    private var lastActionTime = 0L
    private var lastRecenterTime = 0L

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var touchMoved = false
    private var previousTouchDistance = 0f

    var onExit: (() -> Unit)? = null
    var onRecenter: (() -> Unit)? = null
    var onPanelTap: ((Float, Float) -> Unit)? = null
    var onPanelScroll: ((Float, Float) -> Unit)? = null
    var onHomeAction: ((String) -> Unit)? = null
    var onClosePanel: (() -> Unit)? = null
    var onSpatialWindowTap: ((Int, Float, Float) -> Unit)? = null
    var onSpatialWindowTouch: ((Int, Int, Float, Float) -> Unit)? = null
    var onSpatialWindowClose: ((Int) -> Unit)? = null
    var onSpatialWindowPoseChanged: ((Int, Float, Float, Float, Boolean, Float, Float, Float) -> Unit)? = null
    var onSpatialKeyboardText: ((Int, String) -> Unit)? = null
    var onKeyboardPitchTrackingChanged: ((Boolean) -> Unit)? = null

    companion object {
        const val BROWSER_KEYBOARD_DISPLAY_ID = Int.MIN_VALUE + 42
        private const val KEYBOARD_VIRTUAL_ID = Int.MIN_VALUE + 41
        // A 12-degree world-space drop lets a small downward glance bring the keyboard to eye level.
        private const val KEYBOARD_PITCH_OFFSET = 12f
        private const val KEYBOARD_DEFAULT_SCALE = 1.18f
        private const val KEYBOARD_EDGE_ZONE = 0.16f
        private const val KEY_BACKSPACE = "__BACKSPACE__"
        private const val KEY_ENTER = "__ENTER__"
    }

    init {
        isFocusable = true
        isClickable = true
        setBackgroundColor(Color.BLACK)
    }

    fun setInstalledApps(apps: List<VrAppItem>) {
        installedApps = apps
        homeAppsPage = 0
        quickAppsPage = 0
        invalidate()
    }

    fun setSpatialWindows(windows: List<VrSpatialWindow>) {
        val previousIds = spatialWindows.map { it.displayId }.toHashSet()
        val newlyOpened = windows.firstOrNull { it.displayId !in previousIds }
        spatialWindows = windows
        val liveIds = windows.map { it.displayId }.toHashSet()
        spatialMeshCache.keys.retainAll(liveIds)

        // The custom keybed is part of the spatial scene, not the Android IME window.
        // Show it as soon as a new virtual app window appears; the K title-bar control
        // can hide/show it later without depending on Android keyboard callbacks.
        if (newlyOpened != null) {
            // Keep the browser keybed independent from apps launched alongside it.
            if (spatialKeyboard?.displayId != BROWSER_KEYBOARD_DISPLAY_ID) {
                spatialKeyboard = createSpatialKeyboardState(newlyOpened)
            }
        } else {
            val keyboard = spatialKeyboard
            // Browser keybed is independent from virtual-display app windows. An empty
            // app-window update must never silently remove the browser keybed.
            if (keyboard != null && keyboard.displayId != BROWSER_KEYBOARD_DISPLAY_ID) {
                val parent = windows.firstOrNull { it.displayId == keyboard.displayId }
                if (parent == null) {
                    spatialKeyboard = null
                } else {
                    if (!keyboard.independentlyPositioned) {
                        keyboard.anchorYaw = parent.anchorYaw
                        keyboard.distance = (parent.distance * 0.90f).coerceIn(0.75f, 6f)
                        val worldAnchor = SpatialKeyboardAnchor.below(parent)
                        if (worldAnchor != null) {
                            keyboard.anchorPitch = parent.anchorPitch
                            keyboard.worldAnchored = true
                            keyboard.anchorX = worldAnchor[0]
                            keyboard.anchorY = worldAnchor[1]
                            keyboard.anchorZ = worldAnchor[2]
                        } else {
                            keyboard.anchorPitch = SpatialAnchorLogic.clampAnchorPitch(parent.anchorPitch - KEYBOARD_PITCH_OFFSET)
                            keyboard.worldAnchored = false
                            keyboard.anchorX = Float.NaN
                            keyboard.anchorY = Float.NaN
                            keyboard.anchorZ = Float.NaN
                        }
                    }
                }
            }
        }
        invalidate()
    }

    private fun worldAnchorPoint(anchorYaw: Float, anchorPitch: Float, distance: Float): FloatArray? {
        val camera = worldCameraPose ?: return null
        val direction = CameraRayGeometry.direction(WorldAim(anchorYaw, anchorPitch))
        return floatArrayOf(
            camera.x + direction.x * distance,
            camera.y + direction.y * distance,
            camera.z + direction.z * distance
        )
    }

    fun currentHeadYaw(): Float = yaw
    fun currentHeadPitch(): Float = pitch
    fun currentWorldCameraPose(): WorldCameraPose? = worldCameraPose

    fun setWorldCameraPose(pose: WorldCameraPose?) {
        worldCameraPose = pose
        if (pose != null) {
            rawHeadPitch = pose.pitch
            yaw = pose.yaw
            pitch = pose.pitch
            roll = pose.roll
        } else {
            rawHeadPitch = pitch
        }
        updateGazeAim()
        postInvalidateOnAnimation()
    }

    fun setCameraFrame(bitmap: Bitmap) {
        val update = Runnable {
            val previous = cameraFrame
            cameraFrame = bitmap
            if (previous != null && previous !== bitmap && !previous.isRecycled) previous.recycle()
            invalidate()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) update.run() else post(update)
    }

    fun setPanelFrame(bitmap: Bitmap) {
        val update = Runnable {
            val previous = panelFrame
            panelFrame = bitmap
            if (previous != null && previous !== bitmap && !previous.isRecycled) previous.recycle()
            invalidate()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) update.run() else post(update)
    }

    fun clearPanelFrame() {
        val update = Runnable {
            val previous = panelFrame
            panelFrame = null
            browserWorldAnchored = false
            if (previous != null && !previous.isRecycled) previous.recycle()
            invalidate()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) update.run() else post(update)
    }

    fun setCameraStatus(status: String) {
        post {
            cameraStatus = status
            invalidate()
        }
    }

    fun setGestureStatus(status: String) {
        post {
            gestureStatus = status
            invalidate()
        }
    }

    fun setHeadPose(newYaw: Float, newPitch: Float, newRoll: Float) {
        // ARCore and the phone IMU may have different yaw origins. Align the first IMU
        // sample with the last ARCore pose instead of snapping all world windows to zero.
        if (worldCameraPose != null) {
            sensorYawOffset = SpatialWindowGeometry.shortestAngle(yaw - newYaw)
            sensorPitchOffset = pitch - newPitch
            sensorRollOffset = roll - newRoll
        }
        worldCameraPose = null
        val alignedYaw = SpatialWindowGeometry.shortestAngle(newYaw + sensorYawOffset)
        val alignedPitch = newPitch + sensorPitchOffset
        val alignedRoll = newRoll + sensorRollOffset
        rawHeadPitch = alignedPitch
        yaw = alignedYaw
        roll = alignedRoll
        // Keep full head pitch for spatial projection; a visible keyboard must not
        // freeze the vertical component of the user's gaze.
        pitch = alignedPitch
        updateGazeAim()
        postInvalidateOnAnimation()
    }

    /**
     * Rebase a world-locked panel before the sensor reference is zeroed.
     * This preserves its angular offset when the user recenters the headset.
     */
    fun prepareForHeadRecenter() {
        if (worldCameraPose != null) return
        val currentYaw = yaw
        val currentPitch = pitch
        if (!ARSettings.isPanelHeadLocked(context)) {
            panelAnchorYaw = SpatialAnchorLogic.shortestAngle(panelAnchorYaw - currentYaw, 0f)
            panelAnchorPitch = (panelAnchorPitch - currentPitch).coerceIn(-38f, 38f)
        }

        // Rebase every world-locked Android window before the sensor origin is zeroed.
        // Without this, a recenter operation makes all saved anchors jump by the old
        // head yaw/pitch even though the windows themselves have not moved.
        spatialWindows.filterNot { it.headLocked }.forEach { window ->
            val rebasedYaw = SpatialWindowGeometry.shortestAngle(window.anchorYaw - currentYaw)
            val rebasedPitch = (window.anchorPitch - currentPitch).coerceIn(-38f, 38f)
            onSpatialWindowPoseChanged?.invoke(
                window.displayId,
                rebasedYaw,
                rebasedPitch,
                window.scale,
                false,
                Float.NaN, Float.NaN, Float.NaN
            )
        }
    }

    fun resetPanel() {
        if (ARSettings.isPanelHeadLocked(context)) {
            panelAnchorYaw = 0f
            panelAnchorPitch = 0f
            browserWorldAnchored = false
        } else {
            worldCameraPose?.let { camera ->
                val f = camera.forward
                browserAnchorX = camera.x + f.x * 2.35f
                browserAnchorY = camera.y + f.y * 2.35f
                browserAnchorZ = camera.z + f.z * 2.35f
                browserWorldAnchored = true
            }
            panelAnchorYaw = yaw
            panelAnchorPitch = SpatialAnchorLogic.clampAnchorPitch(pitch)
        }
        panelScale = 1.12f
        panelOffsetX = 0f
        panelOffsetY = 0f
        syncBrowserKeyboardAnchor()
        invalidate()
    }

    private fun togglePanelLock() {
        val wasHeadLocked = ARSettings.isPanelHeadLocked(context)
        if (wasHeadLocked) {
            panelAnchorYaw = SpatialWindowGeometry.shortestAngle(yaw + panelAnchorYaw)
            panelAnchorPitch = (pitch + panelAnchorPitch).coerceIn(-38f, 38f)
            worldAnchorPoint(panelAnchorYaw, panelAnchorPitch, 2.35f)?.let { position ->
                browserAnchorX = position[0]
                browserAnchorY = position[1]
                browserAnchorZ = position[2]
                browserWorldAnchored = true
            }
        } else {
            panelAnchorYaw = SpatialWindowGeometry.shortestAngle(panelAnchorYaw - yaw)
            panelAnchorPitch = (panelAnchorPitch - pitch).coerceIn(-38f, 38f)
            browserWorldAnchored = false
        }
        ARSettings.setPanelHeadLocked(context, !wasHeadLocked)
        syncBrowserKeyboardAnchor()
        invalidate()
    }

    private fun togglePassthrough() {
        val next = if (ARSettings.backgroundMode(context) == BackgroundMode.CAMERA) {
            BackgroundMode.STARS
        } else {
            BackgroundMode.CAMERA
        }
        ARSettings.setBackgroundMode(context, next)
        invalidate()
    }

    private enum class PanelGrabMode { NONE, MOVE, RESIZE, SCROLL }
    private enum class SpatialGrabMode { NONE, MOVE, RESIZE, TOUCH }
    private enum class KeyboardGrabMode { NONE, MOVE, RESIZE }

    private var panelGrabMode = PanelGrabMode.NONE
    private var keyboardGrabMode = KeyboardGrabMode.NONE
    private var grabbedSpatialWindowId: Int? = null
    private var spatialTouchDisplayId: Int? = null
    private var lastSpatialTouchX = 0f
    private var lastSpatialTouchY = 0f
    private var spatialGrabMode = SpatialGrabMode.NONE
    private var panelGrabLastX = 0f
    private var panelGrabLastY = 0f
    private var panelGrabLastWorldAim: WorldAim? = null
    private var panelGrabStartWorldHit: FloatArray? = null
    private var panelGrabStartWorldAnchor: FloatArray? = null
    private var panelGrabWorldPlaneYaw = 0f
    private var panelGrabWorldPlanePitch = 0f
    private var keyboardGrabStartWorldHit: FloatArray? = null
    private var keyboardGrabStartWorldAnchor: FloatArray? = null
    private var keyboardGrabWorldPlaneYaw = 0f
    private var keyboardGrabWorldPlanePitch = 0f
    private var panelGrabStartRadius = 1f
    private var panelGrabStartScale = 1f
    private val panelGrabSmoother = SpatialDragSmoother()
    private val keyboardGrabSmoother = SpatialDragSmoother()

    fun onHandInput(input: HandInput) {
        if (sceneKind == SceneKind.SPACE) {
            // In headset mode the hand is only a button; gaze always comes from the head pose.
            pointerX = 0.5f
            pointerY = 0.5f
            thumbContactActive = false
            if (input.reticleTogglePressed) {
                gazeReticleEnabled = !gazeReticleEnabled
                if (!gazeReticleEnabled) {
                    clickMarkerUntilMs = 0L
                    worldClickAnchor.clear()
                }
            }
            pointerVisible = gazeReticleEnabled
            updateGazeAim()
            if (input.buttonSignal == "CLICK" && gazeReticleEnabled) {
                val now = android.os.SystemClock.elapsedRealtime()
                clickMarkerX = 0.5f
                clickMarkerY = 0.5f
                clickMarkerUntilMs = now + 420L
                worldClickAnchor.latch(captureWorldClickPoint(), clickMarkerUntilMs)
            }
        } else {
            pointerX = input.x
            pointerY = input.y
            pointerVisible = input.handCount > 0
            thumbContactActive = input.pinch
            if (input.buttonSignal == "CLICK") {
                val now = android.os.SystemClock.elapsedRealtime()
                clickMarkerX = input.x
                clickMarkerY = input.y
                clickMarkerUntilMs = now + 420L
            }
            val rawAim = when {
                input.worldYaw != null && input.worldPitch != null -> WorldAim(input.worldYaw, input.worldPitch)
                input.worldRay != null -> input.worldRay.toAim()
                else -> null
            }
            val aimTimeMs = input.capturedAtMs.takeIf { it > 0L } ?: android.os.SystemClock.elapsedRealtime()
            pointerWorldAim = rawAim?.let { aim ->
                worldAimFilters.getOrPut("pointer") {
                    AngularAimFilter(
                        minCutoffHz = 3.0f,
                        beta = 1.15f,
                        derivativeCutoffHz = 2.2f,
                        speedFloorDegreesPerSecond = 2.5f,
                        deadZoneDegrees = 0.16f,
                        outlierJumpDegrees = 32f
                    )
                }.filter(aim, aimTimeMs)
            }
            pointerWorldRay = input.worldRay?.let { ray ->
                pointerWorldAim?.let { ray.withAim(it) } ?: ray
            }
            if (input.handCount == 0) {
                worldAimFilters.values.forEach { it.reset() }
                activeAimHandSide = ""
            }
            if (input.buttonSignal == "CLICK") {
                worldClickAnchor.latch(null, clickMarkerUntilMs)
            }
        }

        detectedHandCount = input.handCount
        detectedGesture = input.gesture
        quickMenuProgress = 0f
        if (sceneKind != SceneKind.SPACE && input.quickMenuOpened) {
            quickMenuVisible = true
            quickAppsPage = 0
            panelGrabMode = PanelGrabMode.NONE
        }
        gestureConfidence = input.confidence
        detectedLandmarks = input.landmarks
        pinchDetected = input.pinch
        twoHandsDetected = input.handCount >= 2

        if (input.handCount == 0) {
            spatialTouchDisplayId?.let {
                onSpatialWindowTouch?.invoke(it, MotionEvent.ACTION_CANCEL, lastSpatialTouchX, lastSpatialTouchY)
            }
            spatialTouchDisplayId = null
            grabbedSpatialWindowId = null
            spatialGrabMode = SpatialGrabMode.NONE
            keyboardGrabMode = KeyboardGrabMode.NONE
            panelGrabMode = PanelGrabMode.NONE
            wasPinching = false
            thumbContactActive = false
            panelGrabSmoother.reset(android.os.SystemClock.elapsedRealtime())
            keyboardGrabSmoother.reset(android.os.SystemClock.elapsedRealtime())
        }

        when (input.buttonSignal) {
            "CLICK" -> {
                if (sceneKind == SceneKind.SPACE) {
                    if (gazeReticleEnabled) dispatchPanelTap(0.5f, 0.5f)
                } else {
                    dispatchPanelTap(input.x, input.y)
                }
            }
            "DOWN" -> if (sceneKind == SceneKind.SPACE && !quickMenuVisible) beginPanelGrab(input.x, input.y)
            "UP" -> finishPanelGrab()
        }
        if (sceneKind == SceneKind.SPACE && input.buttonHeld) {
            updatePanelGrab(input.x, input.y)
        }

        lastHandX = if (sceneKind == SceneKind.SPACE) 0.5f else input.x
        lastHandY = if (sceneKind == SceneKind.SPACE) 0.5f else input.y
        lastGesture = input.gesture
        postInvalidateOnAnimation()
    }

    private fun updateGazeAim() {
        if (sceneKind != SceneKind.SPACE) return
        pointerX = 0.5f
        pointerY = 0.5f
        val camera = worldCameraPose
        if (camera != null) {
            val forward = camera.forward
            pointerWorldRay = WorldRay(
                camera.x, camera.y, camera.z,
                forward.x, forward.y, forward.z
            )
            pointerWorldAim = camera.toAim()
        } else {
            pointerWorldRay = null
            pointerWorldAim = WorldAim(yaw, pitch)
        }
        pointerVisible = gazeReticleEnabled
    }

    private data class SpatialWindowHit(
        val window: VrSpatialWindow,
        val x: Float,
        val y: Float,
        val rect: SpatialWindowRect
    )

    private fun spatialRect(window: VrSpatialWindow, eye: RectF, leftEye: Boolean): SpatialWindowRect {
        val camera = worldCameraPose
        if (camera != null && window.worldAnchored && !window.headLocked) {
            return SpatialWindowGeometry.projectWorld(eye.left, eye.top, eye.width(), eye.height(), camera,
                window.anchorX, window.anchorY, window.anchorZ, window.scale, leftEye)
        }
        return SpatialWindowGeometry.project(
            eyeLeft = eye.left,
            eyeTop = eye.top,
            eyeWidth = eye.width(),
            eyeHeight = eye.height(),
            headYaw = yaw,
            headPitch = pitch,
            anchorYaw = window.anchorYaw,
            anchorPitch = SpatialAnchorLogic.clampAnchorPitch(window.anchorPitch),
            distance = window.distance,
            scale = window.scale,
            headLocked = window.headLocked,
            leftEye = leftEye
        )
    }

    private fun findSpatialWindowHit(x: Float, y: Float): SpatialWindowHit? {
        val eye = eyeRect(true)
        val ray3d = pointerWorldRay
        if (ray3d != null) {
            val h = SpatialWindowRaycaster.nearestWorld(spatialWindows, ray3d)
            if (h != null) return SpatialWindowHit(h.first, h.second.x, h.second.y, spatialRect(h.first, eye, true))
        }
        val aim = pointerWorldAim
        if (aim != null) {
            val hit = SpatialWindowRaycaster.nearest(
                spatialWindows.filterNot { it.worldAnchored }, aim, yaw, pitch
            )
            if (hit != null) {
                val rect = spatialRect(hit.first, eye, true)
                return SpatialWindowHit(hit.first, hit.second.x, hit.second.y, rect)
            }
        }
        // Use the visible fingertip coordinate if the approximate optical ray misses.
        val px = eye.left + eye.width() * x.coerceIn(0f, 1f)
        val py = eye.top + eye.height() * y.coerceIn(0f, 1f)
        return spatialWindows.asReversed().firstNotNullOfOrNull { window ->
            val rect = spatialRect(window, eye, true)
            if (rect.contains(px, py)) {
                SpatialWindowHit(window, rect.normalizedX(px), rect.normalizedY(py), rect)
            } else null
        }
    }

    private fun keyboardWindow(): VrSpatialWindow? {
        val state = spatialKeyboard ?: return null
        if (state.displayId == BROWSER_KEYBOARD_DISPLAY_ID) {
            return VrSpatialWindow(
                displayId = KEYBOARD_VIRTUAL_ID,
                packageName = "com.soscreate.ar.spatial-browser-keyboard",
                title = "Клавиатура браузера",
                bitmap = null,
                anchorYaw = state.anchorYaw,
                anchorPitch = SpatialAnchorLogic.clampAnchorPitch(state.anchorPitch),
                scale = state.scale.coerceIn(0.65f, 1.80f),
                distance = state.distance,
                curvature = 0.04f,
                headLocked = state.headLocked,
                worldAnchored = state.worldAnchored,
                anchorX = state.anchorX, anchorY = state.anchorY, anchorZ = state.anchorZ
            )
        }
        if (spatialWindows.none { it.displayId == state.displayId }) return null
        return VrSpatialWindow(
            displayId = KEYBOARD_VIRTUAL_ID,
            packageName = "com.soscreate.ar.spatial-keyboard",
            title = "Клавиатура",
            bitmap = null,
            anchorYaw = state.anchorYaw,
            anchorPitch = SpatialAnchorLogic.clampAnchorPitch(state.anchorPitch),
            scale = state.scale.coerceIn(0.65f, 1.80f),
            distance = state.distance,
            curvature = 0.10f,
            headLocked = state.headLocked,
            worldAnchored = state.worldAnchored,
            anchorX = state.anchorX, anchorY = state.anchorY, anchorZ = state.anchorZ
        )
    }

    private fun findSpatialKeyboardHit(): SpatialRayHit? {
        val keyboard = keyboardWindow() ?: return null
        pointerWorldRay?.takeIf { keyboard.worldAnchored }?.let { ray3d ->
            SpatialWindowRaycaster.hitWorld(keyboard, ray3d)?.let { return it }
        }
        val aim = pointerWorldAim
        if (aim != null) {
            SpatialWindowRaycaster.hit(keyboard, aim, yaw, pitch)?.let { return it }
        }
        // Avoid losing key presses when camera/lens calibration makes the ray miss.
        val eye = eyeRect(true)
        val rect = spatialRect(keyboard, eye, true)
        val px = eye.left + eye.width() * pointerX.coerceIn(0f, 1f)
        val py = eye.top + eye.height() * pointerY.coerceIn(0f, 1f)
        if (!rect.contains(px, py)) return null
        return SpatialRayHit(rect.normalizedX(px), rect.normalizedY(py), keyboard.distance)
    }

    private fun worldUp(window: VrSpatialWindow): HandPoint {
        val y = Math.toRadians(window.anchorYaw.toDouble())
        val p = Math.toRadians(window.anchorPitch.toDouble())
        return HandPoint((-kotlin.math.sin(y) * kotlin.math.sin(p)).toFloat(),
            kotlin.math.cos(p).toFloat(), (kotlin.math.cos(y) * kotlin.math.sin(p)).toFloat())
    }

    private fun createSpatialKeyboardState(window: VrSpatialWindow): VrSpatialKeyboardState {
        val worldAnchor = SpatialKeyboardAnchor.below(window)
        return VrSpatialKeyboardState(
            displayId = window.displayId,
            anchorYaw = window.anchorYaw,
            anchorPitch = if (worldAnchor != null) window.anchorPitch
                else SpatialAnchorLogic.clampAnchorPitch(window.anchorPitch - KEYBOARD_PITCH_OFFSET),
            distance = (window.distance * 0.90f).coerceIn(0.75f, 6f),
            scale = KEYBOARD_DEFAULT_SCALE,
            headLocked = false,
            worldAnchored = worldAnchor != null,
            anchorX = worldAnchor?.get(0) ?: Float.NaN,
            anchorY = worldAnchor?.get(1) ?: Float.NaN,
            anchorZ = worldAnchor?.get(2) ?: Float.NaN
        )
    }

    private fun createBrowserKeyboardState(): VrSpatialKeyboardState {
        // Capture the keyboard's position once when it is shown. With ARCore tracking it
        // stays at that room-space point; without a valid world pose it stays at a stable
        // head-relative offset. It is not reattached to a moving browser panel every frame.
        val targetYaw = yaw + panelAnchorYaw
        val targetPitch = (pitch + panelAnchorPitch - KEYBOARD_PITCH_OFFSET).coerceIn(-38f, 38f)
        val worldAnchor = worldAnchorPoint(targetYaw, targetPitch, 2.35f)
        val worldLocked = worldAnchor != null
        return VrSpatialKeyboardState(
            displayId = BROWSER_KEYBOARD_DISPLAY_ID,
            anchorYaw = if (worldLocked) targetYaw else panelAnchorYaw,
            anchorPitch = if (worldLocked) targetPitch else
                (panelAnchorPitch - KEYBOARD_PITCH_OFFSET).coerceIn(-38f, 38f),
            distance = 2.35f,
            scale = KEYBOARD_DEFAULT_SCALE,
            headLocked = !worldLocked,
            worldAnchored = worldLocked,
            anchorX = worldAnchor?.get(0) ?: Float.NaN,
            anchorY = worldAnchor?.get(1) ?: Float.NaN,
            anchorZ = worldAnchor?.get(2) ?: Float.NaN,
            independentlyPositioned = true
        )
    }

    private fun syncBrowserKeyboardAnchor() {
        val keyboard = spatialKeyboard?.takeIf { it.displayId == BROWSER_KEYBOARD_DISPLAY_ID } ?: return
        if (keyboard.independentlyPositioned) return
        keyboard.anchorYaw = panelAnchorYaw
        keyboard.headLocked = false
        val worldAnchor = browserSpatialWindow()?.let { SpatialKeyboardAnchor.below(it) }
        keyboard.worldAnchored = worldAnchor != null
        keyboard.anchorPitch = if (worldAnchor != null) panelAnchorPitch
            else (panelAnchorPitch - KEYBOARD_PITCH_OFFSET).coerceIn(-38f, 38f)
        keyboard.anchorX = worldAnchor?.get(0) ?: Float.NaN
        keyboard.anchorY = worldAnchor?.get(1) ?: Float.NaN
        keyboard.anchorZ = worldAnchor?.get(2) ?: Float.NaN
    }

    /** Browser's WebView is not a virtual display: its keybed is drawn directly in this scene. */
    fun setBrowserKeyboardVisible(visible: Boolean) {
        post {
            if (visible) {
                if (spatialKeyboard?.displayId != BROWSER_KEYBOARD_DISPLAY_ID) {
                    spatialKeyboard = createBrowserKeyboardState()
                }
                syncBrowserKeyboardAnchor()
            } else if (spatialKeyboard?.displayId == BROWSER_KEYBOARD_DISPLAY_ID) {
                spatialKeyboard = null
            }
            invalidate()
        }
    }

    private fun toggleBrowserKeyboard() {
        spatialKeyboard = if (spatialKeyboard?.displayId == BROWSER_KEYBOARD_DISPLAY_ID) {
            null
        } else {
            createBrowserKeyboardState()
        }
        syncBrowserKeyboardAnchor()
        invalidate()
    }

    /** Show/hide the VR keyboard when Android reports focus in a virtual-display text field. */
    fun setSpatialKeyboardVisible(displayId: Int?, visible: Boolean) {
        // Android may immediately hide its transparent IME window. That must not hide
        // the independently rendered spatial keyboard; only its own ×/K controls do that.
        if (!visible) return
        post {
            val window = spatialWindows.firstOrNull {
                displayId == null || it.displayId == displayId
            } ?: return@post
            if (spatialKeyboard?.displayId != window.displayId) {
                spatialKeyboard = createSpatialKeyboardState(window)
            }
            invalidate()
        }
    }

    private fun toggleSpatialKeyboard(window: VrSpatialWindow) {
        val existing = spatialKeyboard
        spatialKeyboard = if (existing?.displayId == window.displayId) {
            null
        } else {
            createSpatialKeyboardState(window)
        }
        invalidate()
    }

    private fun activateSpatialKeyboardKey(key: SpatialKey) {
        val state = spatialKeyboard ?: return
        when (key.action) {
            SpatialKeyAction.TEXT -> {
                val text = if (state.shifted) key.value.uppercase() else key.value
                onSpatialKeyboardText?.invoke(state.displayId, text)
                state.shifted = false
            }
            SpatialKeyAction.SPACE -> onSpatialKeyboardText?.invoke(state.displayId, " ")
            SpatialKeyAction.BACKSPACE -> onSpatialKeyboardText?.invoke(state.displayId, KEY_BACKSPACE)
            SpatialKeyAction.ENTER -> onSpatialKeyboardText?.invoke(state.displayId, KEY_ENTER)
            SpatialKeyAction.SHIFT -> state.shifted = !state.shifted
            SpatialKeyAction.LANGUAGE -> state.language = if (state.language == "ru") "en" else "ru"
            SpatialKeyAction.SYMBOLS -> state.symbols = !state.symbols
            SpatialKeyAction.CLOSE -> spatialKeyboard = null
        }
        invalidate()
    }

    private fun drawSpatialKeyboard(canvas: Canvas, eye: RectF, leftEye: Boolean) {
        val keyboard = keyboardWindow() ?: return
        val rect = spatialRect(keyboard, eye, leftEye)
        val bounds = RectF(rect.left, rect.top, rect.right, rect.bottom)
        fillPaint.color = Color.argb(248, 8, 12, 27)
        canvas.drawRoundRect(bounds, dp(12f), dp(12f), fillPaint)
        borderPaint.color = Color.argb(235, 128, 147, 255)
        borderPaint.strokeWidth = dp(1.3f)
        canvas.drawRoundRect(bounds, dp(12f), dp(12f), borderPaint)

        titlePaint.color = Color.rgb(224, 231, 255)
        titlePaint.textSize = (bounds.width() * 0.032f).coerceIn(dp(8f), dp(16f))
        canvas.drawText(
            "AR KEYBOARD · ${spatialKeyboard?.language?.uppercase()}   ·   УДЕРЖИВАЙ: ЦЕНТР — ПЕРЕМЕСТИТЬ / КРАЙ — РАЗМЕР",
            bounds.left + bounds.width() * 0.035f,
            bounds.top + bounds.height() * 0.155f,
            titlePaint
        )
        val state = spatialKeyboard ?: return
        val keys = SpatialKeyboardLayout.keys(state.language, state.symbols, state.shifted)
        keys.forEach { key ->
            val tile = RectF(
                bounds.left + key.left * bounds.width(),
                bounds.top + key.top * bounds.height(),
                bounds.left + (key.left + key.width) * bounds.width(),
                bounds.top + (key.top + key.height) * bounds.height()
            )
            fillPaint.color = when (key.action) {
                SpatialKeyAction.SHIFT, SpatialKeyAction.SYMBOLS, SpatialKeyAction.LANGUAGE -> Color.rgb(57, 67, 104)
                SpatialKeyAction.BACKSPACE, SpatialKeyAction.ENTER, SpatialKeyAction.CLOSE -> Color.rgb(68, 72, 112)
                SpatialKeyAction.SPACE -> Color.rgb(42, 51, 79)
                else -> Color.rgb(31, 40, 64)
            }
            canvas.drawRoundRect(tile, dp(5f), dp(5f), fillPaint)
            titlePaint.textAlign = Paint.Align.CENTER
            titlePaint.textSize = (tile.height() * 0.39f).coerceIn(dp(7f), dp(16f))
            val label = trimText(key.label, titlePaint, tile.width() * 0.86f)
            canvas.drawText(label, tile.centerX(), tile.centerY() + titlePaint.textSize * 0.34f, titlePaint)
        }
        titlePaint.textAlign = Paint.Align.LEFT
    }

    private fun finishPanelGrab() {
        spatialTouchDisplayId?.let {
            onSpatialWindowTouch?.invoke(it, MotionEvent.ACTION_UP, lastSpatialTouchX, lastSpatialTouchY)
        }
        spatialTouchDisplayId = null
        grabbedSpatialWindowId = null
        spatialGrabMode = SpatialGrabMode.NONE
        panelGrabMode = PanelGrabMode.NONE
        keyboardGrabMode = KeyboardGrabMode.NONE
        panelGrabLastWorldAim = null
        panelGrabStartWorldHit = null
        panelGrabStartWorldAnchor = null
        keyboardGrabStartWorldHit = null
        keyboardGrabStartWorldAnchor = null
        panelGrabSmoother.reset(android.os.SystemClock.elapsedRealtime())
        keyboardGrabSmoother.reset(android.os.SystemClock.elapsedRealtime())
    }

    private fun syncDependentKeyboardAnchor(parent: VrSpatialWindow) {
        val state = spatialKeyboard ?: return
        if (state.displayId != parent.displayId || state.independentlyPositioned) return
        state.anchorYaw = parent.anchorYaw
        state.headLocked = parent.headLocked
        val position = if (parent.worldAnchored && !parent.headLocked) {
            SpatialKeyboardAnchor.below(parent)
        } else null
        if (position != null) {
            state.anchorPitch = parent.anchorPitch
            state.worldAnchored = true
            state.anchorX = position[0]
            state.anchorY = position[1]
            state.anchorZ = position[2]
        } else {
            state.anchorPitch = SpatialAnchorLogic.clampAnchorPitch(parent.anchorPitch - KEYBOARD_PITCH_OFFSET)
            state.worldAnchored = false
            state.anchorX = Float.NaN
            state.anchorY = Float.NaN
            state.anchorZ = Float.NaN
        }
    }

    private fun beginPanelGrab(x: Float, y: Float) {
        val keyboardHit = findSpatialKeyboardHit()
        if (keyboardHit != null) {
            val state = spatialKeyboard ?: return
            val keyboard = keyboardWindow() ?: return
            val eye = eyeRect(true)
            val rect = spatialRect(keyboard, eye, true)
            val px = eye.left + eye.width() * x.coerceIn(0f, 1f)
            val py = eye.top + eye.height() * y.coerceIn(0f, 1f)
            // The right-hand zone is always resize; the central/left zone moves the keybed.
            // This remains available while the keyboard is visible and does not depend on hand roll.
            keyboardGrabMode = if (keyboardHit.x >= 0.70f) {
                KeyboardGrabMode.RESIZE
            } else {
                KeyboardGrabMode.MOVE
            }
            keyboardGrabStartWorldHit = null
            keyboardGrabStartWorldAnchor = null
            if (keyboardGrabMode == KeyboardGrabMode.MOVE &&
                keyboard.worldAnchored && pointerWorldRay != null
            ) {
                val anchor = floatArrayOf(keyboard.anchorX, keyboard.anchorY, keyboard.anchorZ)
                val hit = SpatialWindowRaycaster.intersectWorldPlane(
                    pointerWorldRay!!, anchor[0], anchor[1], anchor[2],
                    keyboard.anchorYaw, keyboard.anchorPitch
                )
                if (hit != null) {
                    keyboardGrabStartWorldHit = hit
                    keyboardGrabStartWorldAnchor = anchor
                    keyboardGrabWorldPlaneYaw = keyboard.anchorYaw
                    keyboardGrabWorldPlanePitch = keyboard.anchorPitch
                    keyboardGrabSmoother.reset(android.os.SystemClock.elapsedRealtime())
                } else {
                    keyboardGrabMode = KeyboardGrabMode.NONE
                }
            } else if (keyboardGrabMode == KeyboardGrabMode.MOVE) {
                keyboardGrabSmoother.reset(android.os.SystemClock.elapsedRealtime())
            }
            state.independentlyPositioned = true
            panelGrabMode = PanelGrabMode.NONE
            grabbedSpatialWindowId = null
            spatialGrabMode = SpatialGrabMode.NONE
            panelGrabLastX = x
            panelGrabLastY = y
            panelGrabStartScale = state.scale
            panelGrabStartRadius = kotlin.math.hypot(
                px - rect.centerX,
                py - rect.centerY
            ).coerceAtLeast(dp(10f))
            return
        }
        keyboardGrabMode = KeyboardGrabMode.NONE
        val spatialHit = findSpatialWindowHit(x, y)
        if (spatialHit != null) {
            val window = spatialHit.window
            grabbedSpatialWindowId = window.displayId
            panelGrabLastX = x
            panelGrabLastY = y
            panelGrabLastWorldAim = pointerWorldAim
            panelGrabStartWorldHit = null
            panelGrabStartWorldAnchor = null
            if (window.worldAnchored && !window.headLocked && pointerWorldRay != null) {
                val anchor = floatArrayOf(window.anchorX, window.anchorY, window.anchorZ)
                val hit = SpatialWindowRaycaster.intersectWorldPlane(
                    pointerWorldRay!!, anchor[0], anchor[1], anchor[2],
                    window.anchorYaw, window.anchorPitch
                )
                if (hit != null) {
                    panelGrabStartWorldHit = hit
                    panelGrabStartWorldAnchor = anchor
                    panelGrabWorldPlaneYaw = window.anchorYaw
                    panelGrabWorldPlanePitch = window.anchorPitch
                }
            }
            // Right side = resize, central/left area = move. The rule is based on
            // normalized window coordinates, not screen orientation or wrist rotation.
            spatialGrabMode = when {
                spatialHit.x >= 0.86f && spatialHit.y >= 0.82f -> SpatialGrabMode.RESIZE
                spatialHit.y <= 0.14f -> SpatialGrabMode.MOVE
                else -> SpatialGrabMode.TOUCH
            }
            if (spatialGrabMode == SpatialGrabMode.MOVE) {
                if (window.worldAnchored && pointerWorldRay != null && panelGrabStartWorldHit == null) {
                    spatialGrabMode = SpatialGrabMode.NONE
                } else {
                    panelGrabSmoother.reset(android.os.SystemClock.elapsedRealtime())
                }
            }
            if (spatialGrabMode == SpatialGrabMode.RESIZE) {
                val eye = eyeRect(true)
                val rect = spatialRect(window, eye, true)
                val px = eye.left + eye.width() * x.coerceIn(0f, 1f)
                val py = eye.top + eye.height() * y.coerceIn(0f, 1f)
                panelGrabStartScale = window.scale
                panelGrabStartRadius = kotlin.math.hypot(
                    px - rect.centerX, py - rect.centerY
                ).coerceAtLeast(dp(10f))
            }
            if (spatialGrabMode == SpatialGrabMode.TOUCH) {
                spatialTouchDisplayId = window.displayId
                lastSpatialTouchX = spatialHit.x
                lastSpatialTouchY = spatialHit.y
                onSpatialWindowTouch?.invoke(
                    window.displayId, MotionEvent.ACTION_DOWN, spatialHit.x, spatialHit.y
                )
            }
            panelGrabMode = PanelGrabMode.NONE
            return
        }

        val eye = eyeRect(true)
        val px = eye.left + eye.width() * x.coerceIn(0f, 1f)
        val py = eye.top + eye.height() * y.coerceIn(0f, 1f)
        val panel = panelRect(eye, true)
        if (!panel.contains(px, py)) {
            panelGrabMode = PanelGrabMode.NONE
            return
        }

        val localX = (px - panel.left) / panel.width()
        val localY = (py - panel.top) / panel.height()
        panelGrabMode = when {
            localX >= 0.86f && localY >= 0.82f -> PanelGrabMode.RESIZE
            localY <= 0.14f -> PanelGrabMode.MOVE
            else -> PanelGrabMode.SCROLL
        }
        panelGrabLastX = x
        panelGrabLastY = y
        panelGrabStartScale = panelScale
        panelGrabStartRadius = kotlin.math.hypot(
            px - panel.centerX(),
            py - panel.centerY()
        ).coerceAtLeast(dp(12f))
    }

    private fun updatePanelGrab(x: Float, y: Float) {
        if (keyboardGrabMode != KeyboardGrabMode.NONE) {
            val state = spatialKeyboard ?: run {
                keyboardGrabMode = KeyboardGrabMode.NONE
                return
            }
            when (keyboardGrabMode) {
                KeyboardGrabMode.MOVE -> {
                    val startHit = keyboardGrabStartWorldHit
                    val startAnchor = keyboardGrabStartWorldAnchor
                    val currentRay = pointerWorldRay
                    val currentHit = if (startAnchor != null && currentRay != null) {
                        SpatialWindowRaycaster.intersectWorldPlane(
                            currentRay, startAnchor[0], startAnchor[1], startAnchor[2],
                            keyboardGrabWorldPlaneYaw, keyboardGrabWorldPlanePitch
                        )
                    } else null
                    if (startHit != null && startAnchor != null) {
                        if (currentRay != null && currentHit != null) {
                            val offset = keyboardGrabSmoother.update(
                                currentHit[0] - startHit[0],
                                currentHit[1] - startHit[1],
                                currentHit[2] - startHit[2],
                                android.os.SystemClock.elapsedRealtime()
                            )
                            state.anchorX = startAnchor[0] + offset.x
                            state.anchorY = startAnchor[1] + offset.y
                            state.anchorZ = startAnchor[2] + offset.z
                            state.worldAnchored = true
                        }
                    } else if (!state.worldAnchored) {
                        state.anchorYaw = SpatialWindowGeometry.shortestAngle(
                            state.anchorYaw + (x - panelGrabLastX) * 105f
                        )
                        state.anchorPitch = (state.anchorPitch - (y - panelGrabLastY) * 82f)
                            .coerceIn(-38f, 38f)
                    }
                    state.independentlyPositioned = true
                }
                KeyboardGrabMode.RESIZE -> {
                    val eye = eyeRect(true)
                    val keyboard = keyboardWindow()
                    if (keyboard != null) {
                        val rect = spatialRect(keyboard, eye, true)
                        val px = eye.left + eye.width() * x.coerceIn(0f, 1f)
                        val py = eye.top + eye.height() * y.coerceIn(0f, 1f)
                        val radius = kotlin.math.hypot(
                            px - rect.centerX,
                            py - rect.centerY
                        ).coerceAtLeast(dp(8f))
                        state.scale = (panelGrabStartScale * radius / panelGrabStartRadius)
                            .coerceIn(0.65f, 1.80f)
                        state.independentlyPositioned = true
                    }
                }
                KeyboardGrabMode.NONE -> Unit
            }
            panelGrabLastX = x
            panelGrabLastY = y
            invalidate()
            return
        }
        val grabbedId = grabbedSpatialWindowId
        if (grabbedId != null) {
            val window = spatialWindows.firstOrNull { it.displayId == grabbedId } ?: run {
                finishPanelGrab()
                return
            }
            when (spatialGrabMode) {
                SpatialGrabMode.MOVE -> {
                    val startHit = panelGrabStartWorldHit
                    val startAnchor = panelGrabStartWorldAnchor
                    val currentRay = pointerWorldRay
                    val currentPlaneHit = if (startAnchor != null && currentRay != null) {
                        SpatialWindowRaycaster.intersectWorldPlane(
                            currentRay, startAnchor[0], startAnchor[1], startAnchor[2],
                            panelGrabWorldPlaneYaw, panelGrabWorldPlanePitch
                        )
                    } else null
                    if (startHit != null && startAnchor != null) {
                        // Keep the grab plane fixed; ignore missing rays and smooth valid offsets.
                        if (currentRay != null && currentPlaneHit != null) {
                            val offset = panelGrabSmoother.update(
                                currentPlaneHit[0] - startHit[0],
                                currentPlaneHit[1] - startHit[1],
                                currentPlaneHit[2] - startHit[2],
                                android.os.SystemClock.elapsedRealtime()
                            )
                            onSpatialWindowPoseChanged?.invoke(
                                window.displayId, window.anchorYaw, window.anchorPitch, window.scale,
                                window.headLocked,
                                startAnchor[0] + offset.x,
                                startAnchor[1] + offset.y,
                                startAnchor[2] + offset.z
                            )
                            syncDependentKeyboardAnchor(window)
                        }
                    } else if (currentRay == null || !window.worldAnchored) {
                        val previousAim = panelGrabLastWorldAim
                        val currentAim = pointerWorldAim
                        val yawDelta = if (previousAim != null && currentAim != null) {
                            SpatialWindowGeometry.shortestAngle(currentAim.yaw - previousAim.yaw)
                        } else (x - panelGrabLastX) * 112f
                        val pitchDelta = if (previousAim != null && currentAim != null) {
                            currentAim.pitch - previousAim.pitch
                        } else -(y - panelGrabLastY) * 82f
                        val nextYaw = SpatialWindowGeometry.shortestAngle(window.anchorYaw + yawDelta)
                        val nextPitch = (window.anchorPitch + pitchDelta).coerceIn(-38f, 38f)
                        onSpatialWindowPoseChanged?.invoke(
                            window.displayId, nextYaw, nextPitch, window.scale, window.headLocked,
                            Float.NaN, Float.NaN, Float.NaN
                        )
                        syncDependentKeyboardAnchor(window)
                    }
                }
                SpatialGrabMode.RESIZE -> {
                    val eye = eyeRect(true)
                    val rect = spatialRect(window, eye, true)
                    val px = eye.left + eye.width() * x.coerceIn(0f, 1f)
                    val py = eye.top + eye.height() * y.coerceIn(0f, 1f)
                    val radius = kotlin.math.hypot(px - rect.centerX, py - rect.centerY).coerceAtLeast(dp(8f))
                    val nextScale = (panelGrabStartScale * radius / panelGrabStartRadius).coerceIn(0.55f, 1.6f)
                    onSpatialWindowPoseChanged?.invoke(
                        window.displayId, window.anchorYaw, window.anchorPitch, nextScale, window.headLocked,
                        if (window.worldAnchored) window.anchorX else Float.NaN,
                        if (window.worldAnchored) window.anchorY else Float.NaN,
                        if (window.worldAnchored) window.anchorZ else Float.NaN
                    )
                    syncDependentKeyboardAnchor(window)
                }
                SpatialGrabMode.TOUCH -> {
                    findSpatialWindowHit(x, y)?.takeIf { it.window.displayId == grabbedId }?.let { hit ->
                        lastSpatialTouchX = hit.x
                        lastSpatialTouchY = hit.y
                        onSpatialWindowTouch?.invoke(
                            grabbedId, MotionEvent.ACTION_MOVE, hit.x, hit.y
                        )
                    }
                }
                SpatialGrabMode.NONE -> Unit
            }
            panelGrabLastX = x
            panelGrabLastY = y
            panelGrabLastWorldAim = pointerWorldAim
            invalidate()
            return
        }

        val eye = eyeRect(true)
        when (panelGrabMode) {
            PanelGrabMode.MOVE -> {
                panelAnchorYaw = SpatialAnchorLogic.shortestAngle(
                    panelAnchorYaw + (x - panelGrabLastX) * 105f, 0f
                )
                panelAnchorPitch = (panelAnchorPitch - (y - panelGrabLastY) * 82f).coerceIn(-38f, 38f)
                syncBrowserKeyboardAnchor()
                if (ARSettings.isPanelHeadLocked(context)) {
                    browserWorldAnchored = false
                } else {
                    worldAnchorPoint(panelAnchorYaw, panelAnchorPitch, 2.35f)?.let { position ->
                        browserAnchorX = position[0]
                        browserAnchorY = position[1]
                        browserAnchorZ = position[2]
                        browserWorldAnchored = true
                        panelOffsetX = 0f
                        panelOffsetY = 0f
                    }
                }
            }
            PanelGrabMode.RESIZE -> {
                val px = eye.left + eye.width() * x.coerceIn(0f, 1f)
                val py = eye.top + eye.height() * y.coerceIn(0f, 1f)
                val panel = panelRect(eye, true)
                val radius = kotlin.math.hypot(
                    px - panel.centerX(),
                    py - panel.centerY()
                ).coerceAtLeast(dp(8f))
                val target = (panelGrabStartScale * radius / panelGrabStartRadius)
                    .coerceIn(0.58f, 1.65f)
                panelScale += (target - panelScale) * 0.30f
            }
            PanelGrabMode.SCROLL -> {
                val deltaX = x - panelGrabLastX
                val deltaY = y - panelGrabLastY
                if (kotlin.math.abs(deltaX) > 0.0005f || kotlin.math.abs(deltaY) > 0.0005f) {
                    onPanelScroll?.invoke(deltaX, deltaY)
                }
            }
            PanelGrabMode.NONE -> Unit
        }
        panelGrabLastX = x
        panelGrabLastY = y
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        if (width <= 0 || height <= 0) return

        val eyeSize = currentEyeSize()
        val leftCenter = eyeCenterX(true)
        val rightCenter = eyeCenterX(false)
        val leftEye = RectF(
            leftCenter - eyeSize / 2f,
            height / 2f - eyeSize / 2f,
            leftCenter + eyeSize / 2f,
            height / 2f + eyeSize / 2f
        )
        val rightEye = RectF(
            rightCenter - eyeSize / 2f,
            height / 2f - eyeSize / 2f,
            rightCenter + eyeSize / 2f,
            height / 2f + eyeSize / 2f
        )

        drawEye(canvas, leftEye, true)
        drawEye(canvas, rightEye, false)

        textPaint.textSize = dp(9f)
        textPaint.color = Color.argb(235, 224, 228, 245)
        val gestureLabel = if (detectedGesture.isNotBlank()) {
            HandGestureLogic.describeGesture(detectedGesture)
        } else {
            "поза не определена"
        }
        val modeLabel = when {
            pinchDetected -> "щипок: перемещение"
            twoHandsDetected -> "две руки обнаружены"
            else -> ""
        }
        val handLabel = if (detectedHandCount == 0) {
            "рук не видно"
        } else {
            val confidenceLabel = if (gestureConfidence > 0f) {
                " · ${(gestureConfidence * 100f).toInt()}%"
            } else {
                ""
            }
            "рук: $detectedHandCount · $gestureLabel$confidenceLabel"
        }
        val cameraLabel = when {
            cameraStatus.contains("Нет доступа", ignoreCase = true) -> "нет доступа к камере"
            cameraStatus.contains("Не удалось", ignoreCase = true) -> "ошибка камеры"
            cameraStatus.contains("работает", ignoreCase = true) -> "камера работает"
            else -> cameraStatus
        }
        val modelLabel = when {
            gestureStatus.contains("Загрузка модели", ignoreCase = true) -> "загрузка модели жестов"
            gestureStatus.contains("готово", ignoreCase = true) -> "модель жестов готова"
            gestureStatus.contains("недоступны", ignoreCase = true) -> "жесты недоступны"
            gestureStatus.contains("Ошибка", ignoreCase = true) -> "ошибка модели жестов"
            else -> gestureStatus
        }
        val status = cameraLabel + " · " + modelLabel + " · " + handLabel +
            if (modeLabel.isNotBlank()) " · $modeLabel" else ""
        val maxTextWidth = (width - dp(24f)).coerceAtLeast(dp(40f))
        val visibleStatus = trimText(status, textPaint, maxTextWidth)
        canvas.drawText(visibleStatus, dp(12f), height - dp(10f), textPaint)
    }

    private fun drawEye(canvas: Canvas, eye: RectF, leftEye: Boolean) {
        val clipSave = canvas.save()
        canvas.clipRect(eye)

        // Keep the visual horizon upright. Head pose is represented by looking around
        // the environment and by the panel's world-relative position, not by rolling
        // the entire bitmap around the centre of the lens.
        drawEnvironment(canvas, eye, leftEye)
        drawSpatialHud(canvas, eye)
        if (sceneKind == SceneKind.SPACE && spatialWindows.isNotEmpty()) {
            drawSpatialWindows(canvas, eye, leftEye)
        } else {
            drawPanel(canvas, panelRect(eye, leftEye))
        }
        if (sceneKind == SceneKind.SPACE && spatialKeyboard != null) {
            drawSpatialKeyboard(canvas, eye, leftEye)
        }
        if (sceneKind != SceneKind.SPACE && quickMenuVisible) drawQuickMenu(canvas, eye)

        drawHandSkeleton(canvas, eye)
        drawPointer(canvas, eye, leftEye)
        if (sceneKind != SceneKind.SPACE) drawThumbAnchor(canvas, eye)
        canvas.drawRoundRect(eye, dp(8f), dp(8f), borderPaint)
        canvas.restoreToCount(clipSave)
    }

    private fun drawSpatialHud(canvas: Canvas, eye: RectF) {
        val mode = when (ARSettings.backgroundMode(context)) {
            BackgroundMode.CAMERA -> "PASSTHROUGH"
            BackgroundMode.DARK -> "DARK"
            BackgroundMode.STARS -> "SPACE"
            BackgroundMode.BLUE -> "BLUE"
            BackgroundMode.IMAGE -> "PHOTO"
        }
        val lock = if (ARSettings.isPanelHeadLocked(context)) "HEAD" else "WORLD"
        val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date())
        val label = "AR  ·  $mode  ·  $lock  ·  $clock"
        val left = eye.left + eye.width() * 0.035f
        val top = eye.top + eye.height() * 0.045f
        hudTextPaint.textSize = eye.width() * 0.022f
        val widthPx = hudTextPaint.measureText(label) + eye.width() * 0.035f
        val box = RectF(
            left,
            top,
            (left + widthPx).coerceAtMost(eye.right - eye.width() * 0.025f),
            top + eye.height() * 0.055f
        )
        canvas.drawRoundRect(box, dp(7f), dp(7f), hudBackgroundPaint)
        canvas.drawText(
            trimText(label, hudTextPaint, box.width() - eye.width() * 0.02f),
            box.left + eye.width() * 0.017f,
            box.centerY() + hudTextPaint.textSize * 0.34f,
            hudTextPaint
        )
    }

    private fun drawEnvironment(canvas: Canvas, eye: RectF, leftEye: Boolean) {
        when (ARSettings.backgroundMode(context)) {
            BackgroundMode.CAMERA -> {
                val frame = cameraFrame
                if (frame != null && !frame.isRecycled) {
                    // A single rear camera has no separate left/right optical views.
                    // Use the identical frame for both lenses instead of a misleading
                    // horizontal offset that can make real objects appear doubled.
                    drawSquareCrop(
                        canvas,
                        frame,
                        eye,
                        ARSettings.cropY(context),
                        0f,
                        0.82f
                    )
                } else {
                    drawGradient(canvas, eye, Color.rgb(10, 13, 25), Color.rgb(24, 28, 48))
                }
            }
            BackgroundMode.DARK -> canvas.drawRect(eye, fill(Color.rgb(3, 4, 9)))
            BackgroundMode.STARS -> {
                canvas.drawRect(eye, fill(Color.rgb(5, 7, 18)))
                val shiftX = yaw / 180f * eye.width() * 0.38f
                val shiftY = pitch / 90f * eye.height() * 0.28f
                for (i in 0 until 84) {
                    val rawX = (((i * 37) % 97) / 97f) * eye.width() - shiftX
                    val rawY = (((i * 61 + 17) % 101) / 101f) * eye.height() - shiftY
                    val x = eye.left + ((rawX % eye.width()) + eye.width()) % eye.width()
                    val y = eye.top + ((rawY % eye.height()) + eye.height()) % eye.height()
                    fillPaint.color = Color.argb(90 + (i % 5) * 28, 220, 226, 255)
                    canvas.drawCircle(x, y, dp(if (i % 7 == 0) 1.7f else 0.8f), fillPaint)
                }
            }
            BackgroundMode.BLUE -> drawGradient(
                canvas, eye, Color.rgb(5, 24, 52), Color.rgb(22, 72, 112)
            )
            BackgroundMode.IMAGE -> {
                val image = customBackground
                if (image != null && !image.isRecycled) {
                    drawImmersiveImage(canvas, image, eye)
                } else {
                    drawGradient(canvas, eye, Color.rgb(25, 30, 48), Color.rgb(8, 10, 18))
                }
            }
        }
    }

    /**
     * Panoramas with a 2:1 aspect ratio are treated as equirectangular 360x180 images.
     * Other images use a broad, bounded look-around crop rather than being rotated upside down.
     */
    private fun drawImmersiveImage(canvas: Canvas, bitmap: Bitmap, destination: RectF) {
        val aspect = bitmap.width.toFloat() / bitmap.height.toFloat()
        if (aspect >= 1.75f) {
            val sourceWidth = (bitmap.width * 0.25f).toInt().coerceAtLeast(1)
            val sourceHeight = (bitmap.height * 0.50f).toInt().coerceAtLeast(1)
            val centerX = (((0.5f + yaw / 360f) % 1f) + 1f) % 1f * bitmap.width
            val centerY = (0.5f - pitch.coerceIn(-85f, 85f) / 180f) * bitmap.height
            val left = (centerX - sourceWidth / 2f).toInt()
            val top = (centerY - sourceHeight / 2f).toInt()
                .coerceIn(0, (bitmap.height - sourceHeight).coerceAtLeast(0))
            drawWrappedPanorama(canvas, bitmap, destination, left, top, sourceWidth, sourceHeight)
        } else {
            val side = (min(bitmap.width, bitmap.height) * 0.82f).toInt().coerceAtLeast(1)
            val centreX = (bitmap.width * (0.5f + yaw.coerceIn(-80f, 80f) / 180f * 0.42f))
                .coerceIn(side / 2f, bitmap.width - side / 2f)
            val centreY = (bitmap.height * (0.5f - pitch.coerceIn(-80f, 80f) / 180f * 0.42f))
                .coerceIn(side / 2f, bitmap.height - side / 2f)
            val source = Rect(
                (centreX - side / 2f).toInt(),
                (centreY - side / 2f).toInt(),
                (centreX + side / 2f).toInt().coerceAtMost(bitmap.width),
                (centreY + side / 2f).toInt().coerceAtMost(bitmap.height)
            )
            canvas.drawBitmap(bitmap, source, destination, bitmapPaint)
        }
    }

    private fun drawWrappedPanorama(
        canvas: Canvas,
        bitmap: Bitmap,
        destination: RectF,
        rawLeft: Int,
        top: Int,
        sourceWidth: Int,
        sourceHeight: Int
    ) {
        val widthPx = bitmap.width
        val normalizedLeft = ((rawLeft % widthPx) + widthPx) % widthPx
        val firstWidth = min(sourceWidth, widthPx - normalizedLeft)
        val secondWidth = sourceWidth - firstWidth
        val firstDestinationWidth = destination.width() * firstWidth / sourceWidth

        val firstSource = Rect(
            normalizedLeft,
            top,
            normalizedLeft + firstWidth,
            top + sourceHeight
        )
        val firstDestination = RectF(
            destination.left,
            destination.top,
            destination.left + firstDestinationWidth,
            destination.bottom
        )
        canvas.drawBitmap(bitmap, firstSource, firstDestination, bitmapPaint)

        if (secondWidth > 0) {
            val secondSource = Rect(0, top, secondWidth, top + sourceHeight)
            val secondDestination = RectF(
                firstDestination.right,
                destination.top,
                destination.right,
                destination.bottom
            )
            canvas.drawBitmap(bitmap, secondSource, secondDestination, bitmapPaint)
        }
    }

    private fun drawSquareCrop(
        canvas: Canvas,
        bitmap: Bitmap,
        destination: RectF,
        verticalPosition: Float,
        eyeDirection: Float,
        cropScale: Float = 1f
    ) {
        val side = (min(bitmap.width, bitmap.height) * cropScale.coerceIn(0.5f, 1f))
            .toInt().coerceAtLeast(1)
        val maxX = (bitmap.width - side).coerceAtLeast(0)
        val maxY = (bitmap.height - side).coerceAtLeast(0)
        val baseLeft = maxX / 2f
        val shift = if (eyeDirection == 0f) 0f
        else eyeDirection * ARSettings.eyeShift(context) * side
        val sourceLeft = (baseLeft + shift).coerceIn(0f, maxX.toFloat())
        val sourceTop = (maxY * verticalPosition).coerceIn(0f, maxY.toFloat())
        val source = Rect(
            sourceLeft.toInt(),
            sourceTop.toInt(),
            (sourceLeft + side).toInt().coerceAtMost(bitmap.width),
            (sourceTop + side).toInt().coerceAtMost(bitmap.height)
        )
        canvas.drawBitmap(bitmap, source, destination, bitmapPaint)
    }

    private fun drawPanel(canvas: Canvas, panel: RectF) {
        fillPaint.color = Color.argb(255, 12, 15, 27)
        canvas.drawRoundRect(panel, dp(11f), dp(11f), fillPaint)

        val image = panelFrame
        if (sceneKind == SceneKind.SPACE && image != null && !image.isRecycled) {
            val inner = RectF(
                panel.left + dp(2f),
                panel.top + dp(2f),
                panel.right - dp(2f),
                panel.bottom - dp(2f)
            )
            canvas.drawBitmap(image, null, inner, bitmapPaint)
        } else {
            drawHomePanel(canvas, panel)
        }

        val panelBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.2f)
            color = Color.argb(230, 150, 139, 255)
        }
        canvas.drawRoundRect(panel, dp(11f), dp(11f), panelBorder)
        drawWindowCloseButton(canvas, panel)
        if (sceneKind == SceneKind.SPACE && image != null && !image.isRecycled) {
            drawBrowserKeyboardButton(canvas, panel)
        }
    }

    private fun drawBrowserKeyboardButton(canvas: Canvas, panel: RectF) {
        val size = (panel.width() * 0.075f).coerceIn(dp(18f), dp(34f))
        val margin = panel.width() * 0.018f
        val right = panel.right - size - margin * 2.25f
        val button = RectF(right - size, panel.top + margin, right, panel.top + margin + size)
        fillPaint.color = if (spatialKeyboard?.displayId == BROWSER_KEYBOARD_DISPLAY_ID) {
            Color.rgb(38, 185, 143)
        } else {
            Color.rgb(61, 72, 101)
        }
        canvas.drawRoundRect(button, size * 0.22f, size * 0.22f, fillPaint)
        titlePaint.color = Color.WHITE
        titlePaint.textAlign = Paint.Align.CENTER
        titlePaint.textSize = size * 0.68f
        canvas.drawText("К", button.centerX(), button.centerY() + titlePaint.textSize * 0.34f, titlePaint)
        titlePaint.textAlign = Paint.Align.LEFT
    }

    private fun drawSpatialWindows(canvas: Canvas, eye: RectF, leftEye: Boolean) {
        spatialWindows.sortedByDescending { it.distance }.forEach { window ->
            val rect = spatialRect(window, eye, leftEye)
            val bounds = RectF(rect.left, rect.top, rect.right, rect.bottom)
            val bitmap = window.bitmap
            // Reuse one mesh for the bitmap and border; avoid duplicate array allocation.
            val mesh = SpatialWindowGeometry.curvedMesh(
                rect, window.curvature, 20, spatialMeshCache[window.displayId]
            )
            spatialMeshCache[window.displayId] = mesh
            if (bitmap != null && !bitmap.isRecycled) {
                canvas.drawBitmapMesh(bitmap, 20, 1, mesh, 0, null, 0, bitmapPaint)
            } else {
                fillPaint.color = Color.rgb(14, 18, 33)
                canvas.drawRoundRect(bounds, dp(9f), dp(9f), fillPaint)
                hintPaint.textSize = (bounds.width() * 0.035f).coerceAtLeast(dp(8f))
                canvas.drawText("Загрузка окна…", bounds.left + bounds.width() * 0.08f, bounds.centerY(), hintPaint)
            }

            val path = reusableWindowOutlinePath
            path.reset()
            path.moveTo(mesh[0], mesh[1])
            for (column in 1..20) path.lineTo(mesh[column * 2], mesh[column * 2 + 1])
            val bottomStart = 21 * 2
            for (column in 20 downTo 0) {
                val index = bottomStart + column * 2
                path.lineTo(mesh[index], mesh[index + 1])
            }
            path.close()
            borderPaint.color = Color.argb(230, 150, 139, 255)
            borderPaint.strokeWidth = dp(1.2f)
            canvas.drawPath(path, borderPaint)

            val titleBar = RectF(
                bounds.left + bounds.width() * 0.012f,
                bounds.top + bounds.height() * 0.01f,
                bounds.right - bounds.width() * 0.012f,
                bounds.top + bounds.height() * 0.145f
            )
            fillPaint.color = Color.argb(190, 8, 12, 27)
            canvas.drawRoundRect(titleBar, dp(5f), dp(5f), fillPaint)
            titlePaint.textSize = (bounds.height() * 0.075f).coerceIn(dp(7f), dp(17f))
            titlePaint.color = Color.WHITE
            val title = trimText(window.title, titlePaint, bounds.width() * 0.62f)
            canvas.drawText(
                title,
                bounds.left + bounds.width() * 0.16f,
                bounds.top + bounds.height() * 0.105f,
                titlePaint
            )

            val controlSize = (bounds.height() * 0.10f).coerceIn(dp(12f), dp(23f))
            val controlY = bounds.top + bounds.height() * 0.035f
            val pinRect = RectF(
                bounds.left + bounds.width() * 0.025f,
                controlY,
                bounds.left + bounds.width() * 0.025f + controlSize,
                controlY + controlSize
            )
            fillPaint.color = if (window.headLocked) Color.rgb(38, 185, 143) else Color.rgb(61, 72, 101)
            canvas.drawRoundRect(pinRect, dp(4f), dp(4f), fillPaint)
            titlePaint.textSize = controlSize * 0.70f
            titlePaint.textAlign = Paint.Align.CENTER
            canvas.drawText(if (window.headLocked) "H" else "W", pinRect.centerX(), pinRect.centerY() + titlePaint.textSize * 0.34f, titlePaint)
            titlePaint.textAlign = Paint.Align.LEFT

            val keyboardRect = RectF(
                bounds.right - controlSize * 2.15f - bounds.width() * 0.025f,
                controlY,
                bounds.right - controlSize * 1.15f - bounds.width() * 0.025f,
                controlY + controlSize
            )
            fillPaint.color = if (spatialKeyboard?.displayId == window.displayId) Color.rgb(38, 185, 143) else Color.rgb(61, 72, 101)
            canvas.drawRoundRect(keyboardRect, dp(4f), dp(4f), fillPaint)
            titlePaint.textAlign = Paint.Align.CENTER
            titlePaint.textSize = controlSize * 0.70f
            titlePaint.color = Color.WHITE
            canvas.drawText("K", keyboardRect.centerX(), keyboardRect.centerY() + titlePaint.textSize * 0.34f, titlePaint)
            titlePaint.textAlign = Paint.Align.LEFT

            val closeRect = RectF(
                bounds.right - controlSize - bounds.width() * 0.025f,
                controlY,
                bounds.right - bounds.width() * 0.025f,
                controlY + controlSize
            )
            canvas.drawRoundRect(closeRect, dp(4f), dp(4f), windowClosePaint)
            val inset = controlSize * 0.30f
            canvas.drawLine(
                closeRect.left + inset, closeRect.top + inset,
                closeRect.right - inset, closeRect.bottom - inset,
                windowCloseGlyphPaint
            )
            canvas.drawLine(
                closeRect.right - inset, closeRect.top + inset,
                closeRect.left + inset, closeRect.bottom - inset,
                windowCloseGlyphPaint
            )

            // Visible resize grip; hold a pinch here or spread both hands to resize.
            windowCloseGlyphPaint.color = Color.argb(230, 235, 240, 255)
            windowCloseGlyphPaint.strokeWidth = dp(1.7f)
            val gripRight = bounds.right - bounds.width() * 0.035f
            val gripBottom = bounds.bottom - bounds.height() * 0.035f
            for (step in 0..2) {
                val offset = controlSize * (0.18f + step * 0.17f)
                canvas.drawLine(
                    gripRight - offset, gripBottom,
                    gripRight, gripBottom - offset,
                    windowCloseGlyphPaint
                )
            }
            windowCloseGlyphPaint.color = Color.WHITE
        }
    }

    private fun drawWindowCloseButton(canvas: Canvas, panel: RectF) {
        val buttonSize = (panel.width() * 0.075f).coerceIn(dp(18f), dp(34f))
        val margin = panel.width() * 0.018f
        val button = RectF(
            panel.right - buttonSize - margin,
            panel.top + margin,
            panel.right - margin,
            panel.top + buttonSize + margin
        )
        canvas.drawRoundRect(button, buttonSize * 0.28f, buttonSize * 0.28f, windowClosePaint)
        val inset = buttonSize * 0.34f
        canvas.drawLine(
            button.left + inset, button.top + inset,
            button.right - inset, button.bottom - inset,
            windowCloseGlyphPaint
        )
        canvas.drawLine(
            button.right - inset, button.top + inset,
            button.left + inset, button.bottom - inset,
            windowCloseGlyphPaint
        )
    }

    private fun quickMenuRect(eye: RectF): RectF = RectF(
        eye.left + eye.width() * 0.09f,
        eye.top + eye.height() * 0.12f,
        eye.right - eye.width() * 0.09f,
        eye.bottom - eye.height() * 0.10f
    )

    private fun drawQuickMenu(canvas: Canvas, eye: RectF) {
        val menu = quickMenuRect(eye)
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 8, 11, 24) }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(139, 124, 255)
            style = Paint.Style.STROKE
            strokeWidth = dp(1.5f)
        }
        canvas.drawRoundRect(menu, dp(13f), dp(13f), shadow)
        canvas.drawRoundRect(menu, dp(13f), dp(13f), outline)

        titlePaint.color = Color.WHITE
        titlePaint.textSize = menu.width() * 0.055f
        canvas.drawText(
            "БЫСТРЫЙ ЗАПУСК",
            menu.left + menu.width() * 0.045f,
            menu.top + menu.height() * 0.105f,
            titlePaint
        )

        val close = RectF(
            menu.right - menu.width() * 0.13f,
            menu.top + menu.height() * 0.025f,
            menu.right - menu.width() * 0.035f,
            menu.top + menu.height() * 0.135f
        )
        canvas.drawRoundRect(close, dp(5f), dp(5f), windowClosePaint)
        val inset = close.width() * 0.30f
        canvas.drawLine(close.left + inset, close.top + inset, close.right - inset, close.bottom - inset, windowCloseGlyphPaint)
        canvas.drawLine(close.right - inset, close.top + inset, close.left + inset, close.bottom - inset, windowCloseGlyphPaint)

        textPaint.color = Color.rgb(205, 211, 235)
        textPaint.textSize = menu.width() * 0.021f
        canvas.drawText(
            "Двойное касание — клик · второе удержание 2 сек — захват",
            menu.left + menu.width() * 0.045f,
            menu.top + menu.height() * 0.17f,
            textPaint
        )

        val strip = RectF(
            menu.left + menu.width() * 0.045f,
            menu.top + menu.height() * 0.205f,
            menu.right - menu.width() * 0.045f,
            menu.top + menu.height() * 0.275f
        )
        val gap = menu.width() * 0.012f
        val tileWidth = (strip.width() - gap * 2f) / 3f
        val tiles = (0..2).map { index ->
            RectF(
                strip.left + index * (tileWidth + gap),
                strip.top,
                strip.left + index * (tileWidth + gap) + tileWidth,
                strip.bottom
            )
        }
        val labels = listOf(
            if (ARSettings.isPanelHeadLocked(context)) "Перед глазами" else "В пространстве",
            "Сбросить окно",
            if (ARSettings.backgroundMode(context) == BackgroundMode.CAMERA) "Окружение: камера" else "Окружение: фон"
        )
        tiles.forEachIndexed { index, tile ->
            fillPaint.color = if (index == 0 && !ARSettings.isPanelHeadLocked(context)) {
                Color.rgb(45, 65, 92)
            } else {
                Color.rgb(37, 43, 68)
            }
            canvas.drawRoundRect(tile, dp(6f), dp(6f), fillPaint)
            textPaint.textSize = menu.width() * 0.020f
            textPaint.color = Color.WHITE
            val label = trimText(labels[index], textPaint, tile.width() * 0.90f)
            canvas.drawText(
                label,
                tile.centerX() - textPaint.measureText(label) / 2f,
                tile.centerY() + textPaint.textSize * 0.34f,
                textPaint
            )
        }

        val totalPages = ((installedApps.size + 5) / 6).coerceAtLeast(1)
        val firstIndex = quickAppsPage * 6
        installedApps.drop(firstIndex).take(6).forEachIndexed { index, app ->
            val column = index % 2
            val row = index / 2
            val left = menu.left + menu.width() * (0.045f + column * 0.475f)
            val top = menu.top + menu.height() * (0.295f + row * 0.17f)
            val tile = RectF(
                left,
                top,
                left + menu.width() * 0.43f,
                top + menu.height() * 0.145f
            )
            fillPaint.color = Color.rgb(37, 43, 68)
            canvas.drawRoundRect(tile, dp(7f), dp(7f), fillPaint)
            titlePaint.color = Color.WHITE
            titlePaint.textSize = menu.width() * 0.027f
            val label = trimText(app.label, titlePaint, tile.width() * 0.88f)
            canvas.drawText(
                label,
                tile.centerX() - titlePaint.measureText(label) / 2f,
                tile.centerY() + menu.height() * 0.012f,
                titlePaint
            )
        }

        if (installedApps.isEmpty()) {
            hintPaint.textSize = menu.width() * 0.03f
            canvas.drawText(
                "Приложения не найдены",
                menu.left + menu.width() * 0.08f,
                menu.centerY(),
                hintPaint
            )
        }

        hintPaint.textSize = menu.width() * 0.023f
        canvas.drawText(
            "‹ Назад",
            menu.left + menu.width() * 0.05f,
            menu.bottom - menu.height() * 0.045f,
            hintPaint
        )
        val pageLabel = "${quickAppsPage + 1} / $totalPages"
        canvas.drawText(
            pageLabel,
            menu.centerX() - hintPaint.measureText(pageLabel) / 2f,
            menu.bottom - menu.height() * 0.045f,
            hintPaint
        )
        canvas.drawText(
            "Вперёд ›",
            menu.right - menu.width() * 0.20f,
            menu.bottom - menu.height() * 0.045f,
            hintPaint
        )
        if (quickMenuProgress > 0f && quickMenuProgress < 1f) {
            fillPaint.color = Color.rgb(139, 124, 255)
            canvas.drawRoundRect(
                RectF(
                    menu.left + menu.width() * 0.045f,
                    menu.bottom - menu.height() * 0.018f,
                    menu.left + menu.width() * (0.045f + 0.90f * quickMenuProgress),
                    menu.bottom - menu.height() * 0.008f
                ),
                dp(3f),
                dp(3f),
                fillPaint
            )
        }
    }

    private fun drawHomePanel(canvas: Canvas, panel: RectF) {
        fillPaint.color = Color.rgb(16, 20, 36)
        canvas.drawRoundRect(panel, dp(10f), dp(10f), fillPaint)

        titlePaint.textSize = panel.width() * 0.052f
        titlePaint.color = Color.WHITE
        canvas.drawText(
            if (sceneKind == SceneKind.HOME) "AR HEADSET" else "AR SPACE",
            panel.left + panel.width() * 0.06f,
            panel.top + panel.height() * 0.20f,
            titlePaint
        )
        textPaint.textSize = panel.width() * 0.024f
        textPaint.color = Color.rgb(197, 202, 224)
        canvas.drawText(
            if (sceneKind == SceneKind.HOME) "Главное меню" else "Браузер и фиксированная клавиатура",
            panel.left + panel.width() * 0.06f,
            panel.top + panel.height() * 0.31f,
            textPaint
        )

        if (sceneKind == SceneKind.SPACE) {
            drawActionTile(
                canvas, panel, 0.06f, 0.42f, 0.94f, 0.82f,
                "Открыть браузер", "Одно короткое касание — клик · удержание — перетаскивание"
            )
        } else {
            drawActionTile(canvas, panel, 0.04f, 0.38f, 0.48f, 0.64f, "Браузер", "Открыть интернет")
            drawActionTile(canvas, panel, 0.52f, 0.38f, 0.96f, 0.64f, "Приложения", "Выбрать приложение")
            drawActionTile(canvas, panel, 0.04f, 0.68f, 0.48f, 0.94f, "Настройки", "Оптика и фон")
            drawActionTile(canvas, panel, 0.52f, 0.68f, 0.96f, 0.94f, "Выход", "Вернуться в Android")
            hintPaint.textSize = panel.width() * 0.018f
            canvas.drawText(
                "Указательный палец — курсор   •   одно касание — клик",
                panel.left + panel.width() * 0.06f,
                panel.bottom - panel.height() * 0.035f,
                hintPaint
            )
        }
    }

    private fun drawActionTile(
        canvas: Canvas,
        panel: RectF,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        heading: String,
        subtitle: String
    ) {
        val tile = RectF(
            panel.left + panel.width() * left,
            panel.top + panel.height() * top,
            panel.left + panel.width() * right,
            panel.top + panel.height() * bottom
        )
        fillPaint.color = Color.rgb(37, 43, 68)
        canvas.drawRoundRect(tile, dp(8f), dp(8f), fillPaint)

        titlePaint.textSize = panel.width() * 0.033f
        titlePaint.color = Color.WHITE
        val headingWidth = titlePaint.measureText(heading)
        canvas.drawText(
            heading,
            tile.centerX() - headingWidth / 2f,
            tile.centerY() - panel.height() * 0.015f,
            titlePaint
        )
        hintPaint.textSize = panel.width() * 0.017f
        val subtitleWidth = hintPaint.measureText(subtitle)
        canvas.drawText(
            subtitle,
            tile.centerX() - subtitleWidth / 2f,
            tile.centerY() + panel.height() * 0.075f,
            hintPaint
        )
    }

    private fun drawAppsPanel(canvas: Canvas, panel: RectF) {
        titlePaint.textSize = panel.width() * 0.045f
        titlePaint.color = Color.WHITE
        canvas.drawText(
            "ПРИЛОЖЕНИЯ",
            panel.left + panel.width() * 0.05f,
            panel.top + panel.height() * 0.16f,
            titlePaint
        )

        hintPaint.textSize = panel.width() * 0.018f
        val pages = ((installedApps.size + 5) / 6).coerceAtLeast(1)
        canvas.drawText(
            if (installedApps.isEmpty()) "Список приложений пуст" else "Страница " + (homeAppsPage + 1) + " из " + pages,
            panel.left + panel.width() * 0.05f,
            panel.top + panel.height() * 0.23f,
            hintPaint
        )
        drawActionTile(canvas, panel, 0.78f, 0.04f, 0.95f, 0.20f, "Назад", "В меню")

        val firstIndex = homeAppsPage * 6
        val currentApps = installedApps.drop(firstIndex).take(6)
        currentApps.forEachIndexed { index, app ->
            val column = index % 3
            val row = index / 3
            val left = 0.035f + column * 0.32f
            val top = if (row == 0) 0.29f else 0.58f
            val right = left + 0.29f
            val bottom = top + 0.25f
            val tile = RectF(
                panel.left + panel.width() * left,
                panel.top + panel.height() * top,
                panel.left + panel.width() * right,
                panel.top + panel.height() * bottom
            )
            fillPaint.color = Color.rgb(37, 43, 68)
            canvas.drawRoundRect(tile, dp(7f), dp(7f), fillPaint)
            titlePaint.textSize = panel.width() * 0.023f
            titlePaint.color = Color.WHITE
            val label = trimText(app.label, titlePaint, tile.width() * 0.86f)
            val textWidth = titlePaint.measureText(label)
            canvas.drawText(
                label,
                tile.centerX() - textWidth / 2f,
                tile.centerY() + panel.height() * 0.018f,
                titlePaint
            )
        }

        if (installedApps.isEmpty()) {
            hintPaint.textSize = panel.width() * 0.026f
            canvas.drawText(
                "Не удалось получить список программ Android",
                panel.left + panel.width() * 0.08f,
                panel.centerY(),
                hintPaint
            )
        }

        val navTop = 0.87f
        drawActionTile(canvas, panel, 0.04f, navTop, 0.30f, 0.99f, "‹ Назад", "")
        drawActionTile(canvas, panel, 0.70f, navTop, 0.96f, 0.99f, "Вперёд ›", "")
    }

    private fun trimText(value: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(value) <= maxWidth) return value
        var shortened = value
        while (shortened.isNotEmpty() && paint.measureText(shortened + "…") > maxWidth) {
            shortened = shortened.dropLast(1)
        }
        return shortened + "…"
    }

    private fun browserSpatialWindow(): VrSpatialWindow? {
        if (!browserWorldAnchored || !browserAnchorX.isFinite() ||
            !browserAnchorY.isFinite() || !browserAnchorZ.isFinite()
        ) return null
        return VrSpatialWindow(
            displayId = KEYBOARD_VIRTUAL_ID + 1,
            packageName = "com.soscreate.ar.spatial-browser",
            title = "Браузер",
            bitmap = null,
            anchorYaw = panelAnchorYaw,
            anchorPitch = panelAnchorPitch,
            scale = panelScale * 1.55f,
            distance = 2.35f,
            headLocked = false,
            worldAnchored = true,
            anchorX = browserAnchorX,
            anchorY = browserAnchorY,
            anchorZ = browserAnchorZ
        )
    }

    private fun panelRect(eye: RectF, leftEye: Boolean): RectF {
        val browserKeyboardVisible = sceneKind == SceneKind.SPACE &&
            panelFrame != null && spatialKeyboard?.displayId == BROWSER_KEYBOARD_DISPLAY_ID
        // Keep the browser in the upper field while typing; the keyboard owns the lower/central field.
        val panelFitScale = if (browserKeyboardVisible) 0.58f else 1f
        val panelWidth = eye.width() * 0.94f * panelScale * panelFitScale
        val panelHeight = panelWidth * 9f / 16f
        val headLocked = ARSettings.isPanelHeadLocked(context)
        val camera = worldCameraPose
        if (!headLocked && browserWorldAnchored && camera != null) {
            val rect = SpatialWindowGeometry.projectWorld(
                eye.left, eye.top, eye.width(), eye.height(), camera,
                browserAnchorX, browserAnchorY, browserAnchorZ, panelScale * 1.55f * panelFitScale, leftEye
            )
            val stereoShift = if (leftEye) -dp(1f) else dp(1f)
            val verticalOffset = if (browserKeyboardVisible) -eye.height() * 0.42f else 0f
            return RectF(
                rect.left + panelOffsetX + stereoShift,
                rect.top + panelOffsetY + verticalOffset,
                rect.right + panelOffsetX + stereoShift,
                rect.bottom + panelOffsetY + verticalOffset
            )
        }
        val anchorYaw = if (headLocked) yaw + panelAnchorYaw else panelAnchorYaw
        val anchorPitch = if (headLocked) pitch + panelAnchorPitch else panelAnchorPitch
        val projection = SpatialAnchorLogic.project(
            anchorYaw = anchorYaw, headYaw = yaw, anchorPitch = anchorPitch, headPitch = pitch,
            width = eye.width(), height = eye.height()
        )
        val stereoShift = if (leftEye) -dp(1f) else dp(1f)
        val centerX = eye.left + projection.x + panelOffsetX + stereoShift
        val verticalOffset = if (browserKeyboardVisible) -eye.height() * 0.42f else 0f
        val centerY = eye.top + projection.y + panelOffsetY + verticalOffset
        return RectF(centerX - panelWidth / 2f, centerY - panelHeight / 2f,
            centerX + panelWidth / 2f, centerY + panelHeight / 2f)
    }

    private fun drawHandSkeleton(canvas: Canvas, eye: RectF) {
        if (detectedHandCount == 0) return

        val fingerChains = arrayOf(
            intArrayOf(0, 1, 2, 3, 4),
            intArrayOf(5, 6, 7, 8),
            intArrayOf(9, 10, 11, 12),
            intArrayOf(13, 14, 15, 16),
            intArrayOf(17, 18, 19, 20)
        )
        val palmOutline = intArrayOf(0, 5, 9, 13, 17)
        val fingerWidths = floatArrayOf(7.4f, 6.7f, 7.0f, 6.0f, 5.2f)

        detectedLandmarks.take(2).forEach { hand ->
            if (hand.size < 21) return@forEach
            val points = hand.map { point ->
                eye.left + point.x * eye.width() to eye.top + point.y * eye.height()
            }
            if (palmOutline.any { hand[it].x !in 0f..1f || hand[it].y !in 0f..1f }) {
                return@forEach
            }

            val palmPath = android.graphics.Path().apply {
                moveTo(points[0].first, points[0].second)
                quadTo(points[1].first, points[1].second, points[5].first, points[5].second)
                quadTo(points[7].first, points[7].second, points[9].first, points[9].second)
                quadTo(points[11].first, points[11].second, points[13].first, points[13].second)
                quadTo(points[15].first, points[15].second, points[17].first, points[17].second)
                quadTo(points[18].first, points[18].second, points[0].first, points[0].second)
                close()
            }
            handPalmPaint.shader = android.graphics.LinearGradient(
                points[5].first, points[5].second,
                points[17].first, points[0].second,
                Color.argb(205, 45, 136, 145),
                Color.argb(220, 93, 222, 189),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawPath(palmPath, handPalmPaint)
            handPalmPaint.shader = null
            canvas.drawPath(palmPath, handPalmEdgePaint)

            fingerChains.forEachIndexed { fingerIndex, chain ->
                for (segment in 0 until chain.size - 1) {
                    val aIndex = chain[segment]
                    val bIndex = chain[segment + 1]
                    val a = hand[aIndex]
                    val b = hand[bIndex]
                    if (a.x !in 0f..1f || a.y !in 0f..1f ||
                        b.x !in 0f..1f || b.y !in 0f..1f
                    ) continue

                    val ax = points[aIndex].first
                    val ay = points[aIndex].second
                    val bx = points[bIndex].first
                    val by = points[bIndex].second
                    val depth = (1f - (a.z + b.z) * 0.35f).coerceIn(0.82f, 1.18f)
                    val taper = 1f - segment * 0.12f
                    val baseWidth = dp(fingerWidths[fingerIndex] * depth * taper)

                    handContourPaint.strokeWidth = baseWidth + dp(3f)
                    canvas.drawLine(ax, ay, bx, by, handContourPaint)
                    handSkinPaint.strokeWidth = baseWidth
                    canvas.drawLine(ax, ay, bx, by, handSkinPaint)
                    handHighlightPaint.strokeWidth = (baseWidth * 0.22f).coerceAtLeast(dp(1f))
                    canvas.drawLine(
                        ax - dp(0.8f), ay - dp(0.8f),
                        bx - dp(0.8f), by - dp(0.8f),
                        handHighlightPaint
                    )
                    handLinePaint.strokeWidth = dp(0.75f)
                    handLinePaint.color = Color.argb(110, 220, 255, 248)
                    canvas.drawLine(ax, ay, bx, by, handLinePaint)
                }
            }

            hand.forEachIndexed { index, point ->
                if (point.x !in 0f..1f || point.y !in 0f..1f) return@forEachIndexed
                val (x, y) = points[index]
                val isTip = index in intArrayOf(4, 8, 12, 16, 20)
                val depth = (1f - point.z * 0.55f).coerceIn(0.82f, 1.18f)
                val radius = dp(
                    (when {
                        isTip -> 3.8f
                        index == 0 -> 5.3f
                        index in intArrayOf(5, 9, 13, 17) -> 4.0f
                        else -> 3.0f
                    }) * depth
                )
                handContourPaint.style = Paint.Style.FILL
                canvas.drawCircle(x, y + dp(1f), radius * 1.7f, handContourPaint)
                handSkinPaint.style = Paint.Style.FILL
                canvas.drawCircle(x, y, radius * 1.25f, handSkinPaint)
                handHighlightPaint.style = Paint.Style.FILL
                canvas.drawCircle(x - radius * 0.18f, y - radius * 0.25f, radius * 0.72f, handHighlightPaint)
                if (isTip) {
                    canvas.drawOval(
                        RectF(
                            x - radius * 0.42f, y - radius * 0.75f,
                            x + radius * 0.42f, y + radius * 0.18f
                        ),
                        handNailPaint
                    )
                }
                handContourPaint.style = Paint.Style.STROKE
                handSkinPaint.style = Paint.Style.STROKE
                handHighlightPaint.style = Paint.Style.STROKE
            }
        }
    }

    private fun captureWorldClickPoint(): WorldCursorPoint? {
        val camera = worldCameraPose ?: return null
        val ray = pointerWorldRay ?: return null
        val distances = ArrayList<Float>(3)

        keyboardWindow()?.let { keyboard ->
            SpatialWindowRaycaster.hitWorld(keyboard, ray)?.let { distances += it.distance }
        }
        if (panelFrame != null) browserSpatialWindow()?.let { browser ->
            SpatialWindowRaycaster.hitWorld(browser, ray)?.let { distances += it.distance }
        }
        SpatialWindowRaycaster.nearestWorld(spatialWindows, ray)?.second?.let { distances += it.distance }

        // If the user clicked empty space, freeze the reticle at its normal interaction depth.
        val distance = distances.minOrNull()?.coerceIn(0.05f, 30f) ?: 2.35f
        val point = WorldCursorPoint(
            ray.originX + ray.directionX * distance,
            ray.originY + ray.directionY * distance,
            ray.originZ + ray.directionZ * distance
        )
        return point.takeIf { it.isFinite() && camera.x.isFinite() && camera.y.isFinite() && camera.z.isFinite() }
    }

    private fun drawPointer(canvas: Canvas, eye: RectF, leftEye: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (sceneKind == SceneKind.SPACE) {
            if (!gazeReticleEnabled) return
            val centerX = eye.centerX()
            val centerY = eye.centerY()
            val pressed = now < clickMarkerUntilMs
            fillPaint.color = if (pressed) Color.argb(105, 255, 181, 65)
                else Color.argb(72, 139, 124, 255)
            canvas.drawCircle(centerX, centerY, dp(if (pressed) 16f else 13f), fillPaint)
            fillPaint.color = if (pressed) Color.rgb(255, 213, 122) else Color.WHITE
            canvas.drawCircle(centerX, centerY, dp(3.8f), fillPaint)
            if (pressed) {
                thumbAnchorRingPaint.strokeWidth = dp(2f)
                canvas.drawCircle(centerX, centerY, dp(9f), thumbAnchorRingPaint)
            }
            return
        }
        val frozenWorldPoint = worldClickAnchor.current(now)
        if (!pointerVisible && frozenWorldPoint == null && now >= clickMarkerUntilMs) return
        val worldAim = pointerWorldAim
        val worldRay = pointerWorldRay
        val keyboardHit = if (spatialKeyboard != null) findSpatialKeyboardHit() else null
        val browserWindow = if (sceneKind == SceneKind.SPACE && panelFrame != null) browserSpatialWindow() else null
        val browserHit = if (browserWindow != null && worldRay != null) {
            SpatialWindowRaycaster.hitWorld(browserWindow, worldRay)
        } else null
        val windowHit = if (sceneKind == SceneKind.SPACE && worldRay != null) {
            SpatialWindowRaycaster.nearestWorld(spatialWindows, worldRay)
                ?: worldAim?.let { SpatialWindowRaycaster.nearest(spatialWindows.filterNot { w -> w.worldAnchored }, it, yaw, pitch) }
        } else if (sceneKind == SceneKind.SPACE && worldAim != null) {
            SpatialWindowRaycaster.nearest(spatialWindows, worldAim, yaw, pitch)
        } else null
        val frozenScreenPoint = if (now < clickMarkerUntilMs && frozenWorldPoint == null) {
            (eye.left + eye.width() * clickMarkerX.coerceIn(0f, 1f)) to
                (eye.top + eye.height() * clickMarkerY.coerceIn(0f, 1f))
        } else null
        val frozenProjectedPoint = if (frozenWorldPoint != null && worldCameraPose != null) {
            SpatialWindowGeometry.projectWorldPoint(
                eye.left, eye.top, eye.width(), eye.height(), worldCameraPose!!,
                frozenWorldPoint, leftEye
            )
        } else null
        val point = frozenProjectedPoint ?: frozenScreenPoint ?: when {
            keyboardHit != null -> {
                val keyboard = keyboardWindow()!!
                val rect = spatialRect(keyboard, eye, leftEye)
                (rect.left + keyboardHit.x * rect.width) to (rect.top + keyboardHit.y * rect.height)
            }
            windowHit != null && (browserHit == null || windowHit.second.distance <= browserHit.distance) -> {
                val rect = spatialRect(windowHit.first, eye, leftEye)
                (rect.left + windowHit.second.x * rect.width) to (rect.top + windowHit.second.y * rect.height)
            }
            browserHit != null && browserWindow != null -> {
                val rect = panelRect(eye, leftEye)
                (rect.left + browserHit.x * rect.width()) to (rect.top + browserHit.y * rect.height())
            }
            windowHit != null -> {
                val rect = spatialRect(windowHit.first, eye, leftEye)
                (rect.left + windowHit.second.x * rect.width) to (rect.top + windowHit.second.y * rect.height)
            }
            worldRay != null && worldCameraPose != null -> {
                val marker = VrSpatialWindow(
                    displayId = KEYBOARD_VIRTUAL_ID - 1,
                    packageName = "cursor",
                    title = "",
                    bitmap = null,
                    anchorYaw = worldAim?.yaw ?: worldRay.toAim().yaw,
                    anchorPitch = worldAim?.pitch ?: worldRay.toAim().pitch,
                    scale = 0.015f,
                    distance = 2.35f,
                    headLocked = false,
                    worldAnchored = true,
                    anchorX = worldRay.originX + worldRay.directionX * 2.35f,
                    anchorY = worldRay.originY + worldRay.directionY * 2.35f,
                    anchorZ = worldRay.originZ + worldRay.directionZ * 2.35f
                )
                val rect = spatialRect(marker, eye, leftEye)
                rect.centerX to rect.centerY
            }
            worldAim != null -> {
                val marker = VrSpatialWindow(
                    displayId = KEYBOARD_VIRTUAL_ID - 1,
                    packageName = "cursor",
                    title = "",
                    bitmap = null,
                    anchorYaw = worldAim.yaw,
                    anchorPitch = worldAim.pitch,
                    scale = 0.015f,
                    distance = 2.35f,
                    headLocked = false
                )
                val rect = spatialRect(marker, eye, leftEye)
                rect.centerX to rect.centerY
            }
            else -> (eye.left + eye.width() * pointerX) to (eye.top + eye.height() * pointerY)
        }
        val centerX = point.first
        val centerY = point.second
        val contactVisual = pinchDetected || now < clickMarkerUntilMs
        fillPaint.color = if (contactVisual) {
            Color.argb(105, 255, 181, 65)
        } else {
            Color.argb(70, 139, 124, 255)
        }
        canvas.drawCircle(centerX, centerY, dp(if (contactVisual) 18f else 15f), fillPaint)
        fillPaint.color = if (contactVisual) Color.rgb(255, 213, 122) else Color.WHITE
        canvas.drawCircle(centerX, centerY, dp(if (contactVisual) 5f else 4f), fillPaint)
        if (contactVisual) {
            thumbAnchorRingPaint.strokeWidth = dp(2f)
            canvas.drawCircle(centerX, centerY, dp(10f), thumbAnchorRingPaint)
        }
    }

    /**
     * A second reticle is drawn over the camera hand image itself. It is anchored to landmark
     * 4 (thumb tip), and stays at the released thumb position briefly so the click is visible.
     */
    private fun drawThumbAnchor(canvas: Canvas, eye: RectF) {
        val now = android.os.SystemClock.elapsedRealtime()
        val showingClick = now < clickMarkerUntilMs
        if (!thumbContactActive && !showingClick) return

        val nx = if (thumbContactActive) pointerX else clickMarkerX
        val ny = if (thumbContactActive) pointerY else clickMarkerY
        if (nx !in 0f..1f || ny !in 0f..1f) return

        val centerX = eye.left + nx * eye.width()
        val centerY = eye.top + ny * eye.height()
        val pulse = if (showingClick && !thumbContactActive) {
            1f - ((clickMarkerUntilMs - now).toFloat() / 420f).coerceIn(0f, 1f)
        } else 0f
        val radius = dp(if (thumbContactActive) 12f else 10f + pulse * 7f)

        thumbAnchorRingPaint.color = if (showingClick) Color.rgb(115, 255, 194)
            else Color.rgb(255, 194, 75)
        thumbAnchorRingPaint.strokeWidth = dp(2.5f)
        canvas.drawCircle(centerX, centerY, radius, thumbAnchorRingPaint)
        canvas.drawCircle(centerX, centerY, dp(3.4f), thumbAnchorCenterPaint)
    }

    private fun dispatchScreenTap(screenX: Float, screenY: Float) {
        val pointX = screenX.coerceIn(0f, width.toFloat())
        val pointY = screenY.coerceIn(0f, height.toFloat())
        val left = eyeRect(true)
        val right = eyeRect(false)
        val eye = when {
            left.contains(pointX, pointY) -> left
            right.contains(pointX, pointY) -> right
            else -> return
        }
        val localX = ((pointX - eye.left) / eye.width()).coerceIn(0f, 1f)
        val localY = ((pointY - eye.top) / eye.height()).coerceIn(0f, 1f)
        dispatchPanelTap(localX, localY)
    }

    private fun dispatchPanelTap(x: Float, y: Float) {
        if (width <= 0 || height <= 0) return

        val eye = eyeRect(true)
        val px = eye.left + eye.width() * x.coerceIn(0f, 1f)
        val py = eye.top + eye.height() * y.coerceIn(0f, 1f)

        if (quickMenuVisible) {
            dispatchQuickMenuTap(px, py, eye)
            return
        }

        if (sceneKind == SceneKind.SPACE) {
            val keyboardHit = findSpatialKeyboardHit()
            if (keyboardHit != null) {
                val state = spatialKeyboard ?: return
                val key = SpatialKeyboardLayout.hit(
                    SpatialKeyboardLayout.keys(state.language, state.symbols, state.shifted),
                    keyboardHit.x,
                    keyboardHit.y
                )
                if (key != null) activateSpatialKeyboardKey(key)
                return
            }

            val hit = findSpatialWindowHit(x, y)
            if (hit != null) {
                when {
                    hit.x >= 0.92f && hit.y <= 0.16f -> {
                        if (spatialKeyboard?.displayId == hit.window.displayId) spatialKeyboard = null
                        onSpatialWindowClose?.invoke(hit.window.displayId)
                    }
                    hit.x >= 0.84f && hit.x < 0.92f && hit.y <= 0.16f -> toggleSpatialKeyboard(hit.window)
                    hit.x <= 0.15f && hit.y <= 0.16f -> {
                        val lock = !hit.window.headLocked
                        val nextYaw = if (lock) {
                            SpatialWindowGeometry.shortestAngle(hit.window.anchorYaw - yaw)
                        } else {
                            SpatialWindowGeometry.shortestAngle(yaw + hit.window.anchorYaw)
                        }
                        val nextPitch = if (lock) {
                            (hit.window.anchorPitch - pitch).coerceIn(-38f, 38f)
                        } else {
                            (pitch + hit.window.anchorPitch).coerceIn(-38f, 38f)
                        }
                        val position = if (lock) null else worldAnchorPoint(nextYaw, nextPitch, hit.window.distance)
                        onSpatialWindowPoseChanged?.invoke(
                            hit.window.displayId, nextYaw, nextPitch, hit.window.scale, lock,
                            position?.get(0) ?: Float.NaN,
                            position?.get(1) ?: Float.NaN,
                            position?.get(2) ?: Float.NaN
                        )
                    }
                    else -> onSpatialWindowTap?.invoke(hit.window.displayId, hit.x, hit.y)
                }
                return
            }
        }

        val browserRayHit = if (panelFrame != null && browserWorldAnchored && pointerWorldRay != null) {
            val browserWindow = VrSpatialWindow(
                displayId = KEYBOARD_VIRTUAL_ID + 1, packageName = "browser", title = "Браузер",
                bitmap = null, anchorYaw = panelAnchorYaw, anchorPitch = panelAnchorPitch,
                scale = panelScale * 1.55f, distance = 2.35f, headLocked = false,
                worldAnchored = true, anchorX = browserAnchorX, anchorY = browserAnchorY, anchorZ = browserAnchorZ
            )
            SpatialWindowRaycaster.hitWorld(browserWindow, pointerWorldRay!!)
        } else null
        if (browserRayHit != null) {
            onPanelTap?.invoke(browserRayHit.x, browserRayHit.y)
            return
        }

        val browserHit = if (panelFrame != null && browserWorldAnchored) {
            val ray3d = pointerWorldRay
            val browserWindow = browserSpatialWindow()
            if (ray3d != null && browserWindow != null) SpatialWindowRaycaster.hitWorld(browserWindow, ray3d) else null
        } else null
        if (browserHit != null) {
            onPanelTap?.invoke(browserHit.x, browserHit.y)
            return
        }

        val panel = panelRect(eye, true)
        if (panel.contains(px, py) && panel.width() > 0f && panel.height() > 0f) {
            val nx = ((px - panel.left) / panel.width()).coerceIn(0f, 1f)
            val ny = ((py - panel.top) / panel.height()).coerceIn(0f, 1f)

            if (sceneKind == SceneKind.SPACE && panelFrame != null &&
                nx >= 0.80f && nx < 0.90f && ny <= 0.15f
            ) {
                toggleBrowserKeyboard()
                return
            }

            // Every virtual window has its own close control in the title corner.
            if (nx >= 0.90f && ny <= 0.15f) {
                if (sceneKind == SceneKind.SPACE) onClosePanel?.invoke() else onExit?.invoke()
                return
            }

            if (sceneKind == SceneKind.SPACE && panelFrame != null) {
                onPanelTap?.invoke(nx, ny)
            } else {
                dispatchHomePanelTap(nx, ny)
            }
        }
    }

    private fun dispatchQuickMenuTap(px: Float, py: Float, eye: RectF) {
        val menu = quickMenuRect(eye)
        if (!menu.contains(px, py)) {
            quickMenuVisible = false
            invalidate()
            return
        }

        val nx = (px - menu.left) / menu.width()
        val ny = (py - menu.top) / menu.height()

        if (nx >= 0.86f && ny <= 0.16f) {
            quickMenuVisible = false
            invalidate()
            return
        }

        if (ny in 0.195f..0.285f) {
            when {
                nx < 0.37f -> togglePanelLock()
                nx < 0.68f -> resetPanel()
                else -> togglePassthrough()
            }
            return
        }

        if (ny in 0.285f..0.82f) {
            val column = if (nx < 0.50f) 0 else 1
            val row = ((ny - 0.295f) / 0.17f).toInt().coerceIn(0, 2)
            val index = quickAppsPage * 6 + row * 2 + column
            val selected = installedApps.getOrNull(index)
            if (selected != null) {
                quickMenuVisible = false
                onHomeAction?.invoke("app:" + selected.packageName)
                invalidate()
            }
            return
        }

        if (ny >= 0.84f) {
            val totalPages = ((installedApps.size + 5) / 6).coerceAtLeast(1)
            when {
                nx < 0.30f -> quickAppsPage = (quickAppsPage - 1).coerceAtLeast(0)
                nx > 0.70f -> quickAppsPage = (quickAppsPage + 1).coerceAtMost(totalPages - 1)
                else -> quickMenuVisible = false
            }
            invalidate()
        }
    }

    private fun dispatchHomePanelTap(x: Float, y: Float) {
        if (sceneKind == SceneKind.SPACE) {
            if (x in 0.06f..0.94f && y in 0.42f..0.82f) {
                onHomeAction?.invoke("browser")
            }
            return
        }
        if (homePage == 0) {
            when {
                y in 0.38f..0.64f && x in 0.04f..0.48f ->
                    onHomeAction?.invoke("browser")
                y in 0.38f..0.64f && x in 0.52f..0.96f -> {
                    homePage = 1
                    homeAppsPage = 0
                    invalidate()
                }
                y in 0.68f..0.94f && x in 0.04f..0.48f ->
                    onHomeAction?.invoke("settings")
                y in 0.68f..0.94f && x in 0.52f..0.96f ->
                    onHomeAction?.invoke("exit")
            }
            return
        }

        if (x >= 0.76f && y <= 0.22f) {
            homePage = 0
            invalidate()
            return
        }

        if (y in 0.27f..0.85f) {
            val column = when {
                x in 0.035f..0.325f -> 0
                x in 0.355f..0.645f -> 1
                x in 0.675f..0.965f -> 2
                else -> -1
            }
            val row = when {
                y in 0.29f..0.54f -> 0
                y in 0.58f..0.83f -> 1
                else -> -1
            }
            if (column >= 0 && row >= 0) {
                val index = homeAppsPage * 6 + row * 3 + column
                installedApps.getOrNull(index)?.let {
                    onHomeAction?.invoke("app:" + it.packageName)
                }
            }
            return
        }

        if (y >= 0.86f) {
            val totalPages = ((installedApps.size + 5) / 6).coerceAtLeast(1)
            when {
                x < 0.34f -> homeAppsPage = (homeAppsPage - 1).coerceAtLeast(0)
                x > 0.66f -> homeAppsPage = (homeAppsPage + 1).coerceAtMost(totalPages - 1)
            }
            invalidate()
        }
    }

    private fun dispatchPanelScroll(x: Float, y: Float, verticalDelta: Float) {
        if (width <= 0 || height <= 0) return

        val eye = eyeRect(true)
        val px = eye.left + eye.width() * x.coerceIn(0f, 1f)
        val py = eye.top + eye.height() * y.coerceIn(0f, 1f)
        val panel = panelRect(eye, true)

        if (panel.contains(px, py)) {
            onPanelScroll?.invoke(0f, verticalDelta)
        }
    }

    private fun eyeCenterX(left: Boolean): Float {
        val separation = width * ARSettings.lensSpacing(context)
        return if (left) width / 2f - separation / 2f else width / 2f + separation / 2f
    }

    private fun currentEyeSize(): Float {
        val preferred = min(height * 0.92f, width * 0.47f) * ARSettings.lensScale(context)
        val maximumWithoutOverlap = width * ARSettings.lensSpacing(context) * 0.92f
        return preferred.coerceAtMost(maximumWithoutOverlap.coerceAtLeast(1f))
    }

    private fun eyeRect(left: Boolean): RectF {
        val eyeSize = currentEyeSize()
        val centerX = eyeCenterX(left)
        return RectF(
            centerX - eyeSize / 2f,
            height / 2f - eyeSize / 2f,
            centerX + eyeSize / 2f,
            height / 2f + eyeSize / 2f
        )
    }

    private fun drawGradient(canvas: Canvas, rect: RectF, top: Int, bottom: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                top, bottom, android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, paint)
    }

    private fun fill(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun loadCustomBackground(): Bitmap? {
        val rawUri = ARSettings.backgroundUri(context) ?: return null
        return runCatching {
            val uri = Uri.parse(rawUri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri).use { input ->
                if (input != null) BitmapFactory.decodeStream(input, null, bounds)
            }

            var sampleSize = 1
            while (
                bounds.outWidth / sampleSize > 2048 ||
                bounds.outHeight / sampleSize > 2048
            ) {
                sampleSize *= 2
            }

            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            contentResolver.openInputStream(uri).use { input ->
                if (input != null) BitmapFactory.decodeStream(input, null, options) else null
            }
        }.getOrNull()
    }

    private val contentResolver
        get() = context.contentResolver

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x
                touchDownY = event.y
                lastTouchX = event.x
                lastTouchY = event.y
                touchMoved = false
                previousTouchDistance = 0f
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    previousTouchDistance = touchDistance(event)
                    touchMoved = true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val distance = touchDistance(event)
                    if (previousTouchDistance > 0f) {
                        val ratio = (distance / previousTouchDistance).coerceIn(0.90f, 1.10f)
                        panelScale = (panelScale * ratio).coerceIn(0.58f, 1.65f)
                    }
                    previousTouchDistance = distance
                } else if (sceneKind == SceneKind.SPACE) {
                    if (ARSettings.isPanelHeadLocked(context)) {
                        panelAnchorYaw = yaw
                        panelAnchorPitch = SpatialAnchorLogic.clampAnchorPitch(pitch)
                        ARSettings.setPanelHeadLocked(context, false)
                    }
                    panelAnchorYaw = SpatialAnchorLogic.shortestAngle(
                        panelAnchorYaw + (event.x - lastTouchX) / width.coerceAtLeast(1) * 105f,
                        0f
                    )
                    panelAnchorPitch = (panelAnchorPitch - (event.y - lastTouchY) / height.coerceAtLeast(1) * 82f)
                        .coerceIn(-38f, 38f)
                } else {
                    panelOffsetX += event.x - lastTouchX
                    panelOffsetY += event.y - lastTouchY
                }
                if (hypot(event.x - touchDownX, event.y - touchDownY) > touchSlop) {
                    touchMoved = true
                }
                lastTouchX = event.x
                lastTouchY = event.y
                invalidate()
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                previousTouchDistance = 0f
                lastTouchX = event.x
                lastTouchY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!touchMoved && width > 0 && height > 0) {
                    dispatchScreenTap(event.x, event.y)
                }
                previousTouchDistance = 0f
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                previousTouchDistance = 0f
                touchMoved = false
                return true
            }
        }
        return true
    }

    private fun touchDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        return hypot(
            event.getX(0) - event.getX(1),
            event.getY(0) - event.getY(1)
        )
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
