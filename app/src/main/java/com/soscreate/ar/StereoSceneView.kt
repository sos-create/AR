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
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

enum class SceneKind { HOME, SPACE }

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

    private var cameraFrame: Bitmap? = null
    private var panelFrame: Bitmap? = null
    private var customBackground: Bitmap? = loadCustomBackground()

    private var yaw = 0f
    private var pitch = 0f
    private var roll = 0f

    private var pointerX = 0.5f
    private var pointerY = 0.5f
    private var pointerVisible = false
    private var lastGesture = ""
    private var lastSpread: Float? = null
    private var wasPinching = false
    private var lastHandX = 0f
    private var lastHandY = 0f

    private var panelScale = 1f
    private var panelOffsetX = 0f
    private var panelOffsetY = 0f

    private var cameraStatus = "Ожидание камеры"

    var onExit: (() -> Unit)? = null
    var onRecenter: (() -> Unit)? = null
    var onPanelTap: ((Float, Float) -> Unit)? = null

    init {
        isFocusable = true
        isClickable = true
        setBackgroundColor(Color.BLACK)
    }

    fun setCameraFrame(bitmap: Bitmap) {
        post {
            val previous = cameraFrame
            cameraFrame = bitmap
            if (previous != null && previous !== bitmap && !previous.isRecycled) {
                previous.recycle()
            }
            invalidate()
        }
    }

    fun setPanelFrame(bitmap: Bitmap) {
        post {
            val previous = panelFrame
            panelFrame = bitmap
            if (previous != null && previous !== bitmap && !previous.isRecycled) {
                previous.recycle()
            }
            invalidate()
        }
    }

    fun setCameraStatus(status: String) {
        post {
            cameraStatus = status
            invalidate()
        }
    }

    fun setHeadPose(newYaw: Float, newPitch: Float, newRoll: Float) {
        yaw = newYaw
        pitch = newPitch
        roll = newRoll
        postInvalidateOnAnimation()
    }

    fun resetPanel() {
        panelScale = 1f
        panelOffsetX = 0f
        panelOffsetY = 0f
        invalidate()
    }

    fun onHandInput(input: HandInput) {
        pointerX = input.x
        pointerY = input.y
        pointerVisible = input.gesture == "Pointing_Up" || input.pinch

        if (input.twoHandSpread != null) {
            val previous = lastSpread
            if (previous != null && previous > 0.01f) {
                panelScale = (panelScale * (input.twoHandSpread / previous)).coerceIn(0.58f, 1.65f)
            }
            lastSpread = input.twoHandSpread
        } else {
            lastSpread = null
        }

        if (input.pinch) {
            if (wasPinching) {
                panelOffsetX += (input.x - lastHandX) * width * 0.85f
                panelOffsetY += (input.y - lastHandY) * height * 0.85f
                panelOffsetX = panelOffsetX.coerceIn(-width * 0.40f, width * 0.40f)
                panelOffsetY = panelOffsetY.coerceIn(-height * 0.40f, height * 0.40f)
            }
            wasPinching = true
        } else {
            wasPinching = false
        }
        lastHandX = input.x
        lastHandY = input.y

        if (input.gesture != lastGesture) {
            when (input.gesture) {
                "Thumb_Up" -> onRecenter?.invoke()
                "Victory" -> onExit?.invoke()
                "Open_Palm" -> dispatchPanelTap(input.x, input.y)
            }
            lastGesture = input.gesture
        }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        if (width <= 0 || height <= 0) return

        val eyeSize = min(height * 0.92f, width * 0.47f) *
            ARSettings.lensScale(context)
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

        textPaint.textSize = dp(10f)
        textPaint.color = Color.argb(210, 224, 228, 245)
        val status = cameraStatus + "  •  " + when (ARSettings.backgroundMode(context)) {
            BackgroundMode.CAMERA -> "камера"
            BackgroundMode.DARK -> "тёмный фон"
            BackgroundMode.STARS -> "звёзды"
            BackgroundMode.BLUE -> "синий фон"
            BackgroundMode.IMAGE -> "свой фон"
        }
        canvas.drawText(status, dp(12f), height - dp(12f), textPaint)
    }

    private fun drawEye(canvas: Canvas, eye: RectF, leftEye: Boolean) {
        val save = canvas.save()
        canvas.clipRect(eye)
        drawEnvironment(canvas, eye, leftEye)

        val panel = panelRect(eye, leftEye)
        drawPanel(canvas, panel)
        drawPointer(canvas, eye)
        canvas.drawRoundRect(eye, dp(8f), dp(8f), borderPaint)
        canvas.restoreToCount(save)
    }

    private fun drawEnvironment(canvas: Canvas, eye: RectF, leftEye: Boolean) {
        when (ARSettings.backgroundMode(context)) {
            BackgroundMode.CAMERA -> {
                val frame = cameraFrame
                if (frame != null && !frame.isRecycled) {
                    drawSquareCrop(
                        canvas,
                        frame,
                        eye,
                        ARSettings.cropY(context),
                        if (leftEye) -1f else 1f,
                        0.82f
                    )
                } else {
                    drawGradient(canvas, eye, Color.rgb(10, 13, 25), Color.rgb(24, 28, 48))
                }
            }
            BackgroundMode.DARK -> canvas.drawRect(eye, fill(Color.rgb(3, 4, 9)))
            BackgroundMode.STARS -> {
                canvas.drawRect(eye, fill(Color.rgb(5, 7, 18)))
                for (i in 0 until 54) {
                    val x = eye.left + eye.width() * (((i * 37) % 97) / 97f)
                    val y = eye.top + eye.height() * (((i * 61 + 17) % 101) / 101f)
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
                    drawSquareCrop(canvas, image, eye, 0.5f, 0f)
                } else {
                    drawGradient(canvas, eye, Color.rgb(25, 30, 48), Color.rgb(8, 10, 18))
                }
            }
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
        if (image != null && !image.isRecycled) {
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
    }

    private fun drawHomePanel(canvas: Canvas, panel: RectF) {
        fillPaint.color = Color.rgb(16, 20, 36)
        canvas.drawRoundRect(panel, dp(10f), dp(10f), fillPaint)

        titlePaint.textSize = panel.width() * 0.052f
        canvas.drawText(
            if (sceneKind == SceneKind.HOME) "AR HEADSET" else "AR SPACE",
            panel.left + panel.width() * 0.06f,
            panel.top + panel.height() * 0.22f,
            titlePaint
        )
        textPaint.textSize = panel.width() * 0.025f
        textPaint.color = Color.rgb(197, 202, 224)
        canvas.drawText(
            if (sceneKind == SceneKind.HOME) "Стереоскопический режим" else "Виртуальная панель 16:9",
            panel.left + panel.width() * 0.06f,
            panel.top + panel.height() * 0.34f,
            textPaint
        )

        val labels = listOf("Браузер", "Приложения", "Настройки")
        val tileWidth = panel.width() * 0.25f
        val tileHeight = panel.height() * 0.30f
        val startX = panel.left + panel.width() * 0.06f
        val top = panel.top + panel.height() * 0.48f
        labels.forEachIndexed { index, label ->
            val left = startX + index * tileWidth * 1.12f
            val tile = RectF(left, top, left + tileWidth, top + tileHeight)
            fillPaint.color = Color.rgb(37, 43, 68)
            canvas.drawRoundRect(tile, dp(8f), dp(8f), fillPaint)
            hintPaint.textSize = panel.width() * 0.025f
            canvas.drawText(label, tile.left + dp(7f), tile.centerY(), hintPaint)
        }
        hintPaint.textSize = panel.width() * 0.020f
        canvas.drawText(
            "Указательный палец — курсор   •   щипок — перемещение   •   две руки — масштаб",
            panel.left + panel.width() * 0.06f,
            panel.bottom - panel.height() * 0.08f,
            hintPaint
        )
    }

    private fun panelRect(eye: RectF, leftEye: Boolean): RectF {
        val panelWidth = eye.width() * 0.94f * panelScale
        val panelHeight = panelWidth * 9f / 16f
        val headShiftX = (-yaw / 35f).coerceIn(-1f, 1f) * eye.width() * 0.20f
        val headShiftY = (pitch / 35f).coerceIn(-1f, 1f) * eye.height() * 0.16f
        val stereoShift = if (leftEye) -dp(1.5f) else dp(1.5f)
        val centerX = eye.centerX() + panelOffsetX + headShiftX + stereoShift
        val centerY = eye.centerY() + panelOffsetY + headShiftY
        return RectF(
            centerX - panelWidth / 2f,
            centerY - panelHeight / 2f,
            centerX + panelWidth / 2f,
            centerY + panelHeight / 2f
        )
    }

    private fun drawPointer(canvas: Canvas, eye: RectF) {
        if (!pointerVisible) return
        val localX = if (pointerX < 0.5f) pointerX * 2f else (pointerX - 0.5f) * 2f
        val centerX = eye.left + eye.width() * localX
        val centerY = eye.top + eye.height() * pointerY
        fillPaint.color = Color.argb(70, 139, 124, 255)
        canvas.drawCircle(centerX, centerY, dp(15f), fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(centerX, centerY, dp(4f), fillPaint)
    }

    private fun dispatchPanelTap(x: Float, y: Float) {
        if (sceneKind != SceneKind.SPACE || width <= 0 || height <= 0) return

        val inLeft = x < 0.5f
        val eye = eyeRect(inLeft)
        val localX = if (inLeft) x * 2f else (x - 0.5f) * 2f
        val px = eye.left + eye.width() * localX
        val py = eye.top + eye.height() * y.coerceIn(0f, 1f)
        val panel = panelRect(eye, inLeft)

        if (panel.contains(px, py)) {
            val nx = ((px - panel.left) / panel.width()).coerceIn(0f, 1f)
            val ny = ((py - panel.top) / panel.height()).coerceIn(0f, 1f)
            onPanelTap?.invoke(nx, ny)
        }
    }

    private fun eyeCenterX(left: Boolean): Float {
        val separation = width * ARSettings.lensSpacing(context)
        return if (left) width / 2f - separation / 2f else width / 2f + separation / 2f
    }

    private fun eyeRect(left: Boolean): RectF {
        val eyeSize = min(height * 0.92f, width * 0.47f) * ARSettings.lensScale(context)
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
        val value = ARSettings.backgroundUri(context) ?: return null
        return runCatching {
            contentResolver.openInputStream(Uri.parse(value)).use { input ->
                if (input != null) BitmapFactory.decodeStream(input) else null
            }
        }.getOrNull()
    }

    private val contentResolver
        get() = context.contentResolver

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var previousTouchDistance = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                previousTouchDistance = 0f
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    previousTouchDistance = touchDistance(event)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val distance = touchDistance(event)
                    if (previousTouchDistance > 0f) {
                        panelScale = (panelScale * distance / previousTouchDistance).coerceIn(0.58f, 1.65f)
                    }
                    previousTouchDistance = distance
                } else {
                    panelOffsetX += event.x - lastTouchX
                    panelOffsetY += event.y - lastTouchY
                }
                lastTouchX = event.x
                lastTouchY = event.y
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                previousTouchDistance = 0f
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
