package com.soscreate.ar

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import java.util.Locale
import kotlin.math.min

internal enum class VrKeyAction {
    CHAR, SPACE, COMMA, PERIOD, BACKSPACE, ENTER, SHIFT, LANGUAGE, SYMBOLS
}

/**
 * System IME with a duplicated left/right key surface for a phone inserted into
 * a stereoscopic headset. Text is committed through Android's InputConnection,
 * so the keyboard can type into normal third-party applications.
 */
class VrKeyboardService : InputMethodService() {

    companion object {
        @Volatile
        private var activeService: VrKeyboardService? = null
        @Volatile
        private var lastKnownVisibility = false
        @Volatile
        private var spatialVisibilityListener: ((Boolean) -> Unit)? = null

        /** The focused virtual-display editor controls the spatial keyboard overlay. */
        fun setSpatialVisibilityListener(listener: ((Boolean) -> Unit)?) {
            spatialVisibilityListener = listener
            listener?.invoke(lastKnownVisibility)
        }

        private fun publishVisibility(visible: Boolean) {
            lastKnownVisibility = visible
            spatialVisibilityListener?.invoke(visible)
        }

        /**
         * Called by the AR camera pipeline. Returns true only when the hand pointer
         * is over the visible keyboard; callers can then suppress the panel click beneath it.
         */
        fun routeHandInput(input: HandInput): Boolean {
            val service = activeService ?: return false
            if (!service.inputSessionActive) return false
            return service.keyboardView?.routeHandInput(input) ?: false
        }

        fun commitTextFromSpatialKeyboard(text: String): Boolean =
            activeService?.commitSpatialText(text) ?: false

        fun sendKeyFromSpatialKeyboard(keyCode: Int): Boolean =
            activeService?.commitSpatialKey(keyCode) ?: false
    }

    private var keyboardView: VrKeyboardView? = null
    @Volatile
    private var inputSessionActive = false

    override fun onCreate() {
        super.onCreate()
        activeService = this
    }

    override fun onCreateInputView(): View {
        // Android's IME remains the text-input bridge, but its own view must never be shown.
        // StereoSceneView draws the only visible keyboard as a separate spatial panel.
        // onEvaluateInputViewShown() suppresses this placeholder while InputConnection stays active.
        return View(this).apply {
            alpha = 0f
            minimumWidth = 1
            minimumHeight = 1
            layoutParams = android.view.ViewGroup.LayoutParams(1, 1)
        }
    }

    /** Commit Unicode text to the text field currently focused on the IME's display. */
    fun commitSpatialText(text: String): Boolean {
        if (text.isEmpty()) return true
        return runCatching {
            currentInputConnection?.commitText(text, 1) == true
        }.getOrDefault(false)
    }

    /** Deliver editing keys through the same InputConnection as a normal keyboard. */
    fun commitSpatialKey(keyCode: Int): Boolean {
        val connection = currentInputConnection ?: return false
        return runCatching {
            val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
            val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)
            connection.sendKeyEvent(down) && connection.sendKeyEvent(up)
        }.getOrDefault(false)
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        // InputConnection is active from this callback even though the IME view is suppressed.
        inputSessionActive = attribute != null
        publishVisibility(inputSessionActive)
        keyboardView?.invalidate()
        if (inputSessionActive) requestHideSelf(0)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        inputSessionActive = info != null
        publishVisibility(inputSessionActive)
        keyboardView?.invalidate()
        if (inputSessionActive) requestHideSelf(0)
    }

    override fun onFinishInput() {
        inputSessionActive = false
        publishVisibility(false)
        keyboardView?.clearPointer()
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // The in-space keyboard follows editor focus, not the visibility of the system IME window.
        keyboardView?.clearPointer()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        // Do not hide the spatial keybed merely because Android hid its intentionally empty IME window.
        keyboardView?.clearPointer()
        super.onWindowHidden()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean {
        // Call the platform implementation, then suppress its visible keyboard area.
        // The focused editor still has an InputConnection; the keybed is drawn by StereoSceneView.
        super.onEvaluateInputViewShown()
        return false
    }

    internal fun commitKey(key: VrKeyAction, value: String = "") {
        val connection: InputConnection = currentInputConnection ?: return
        when (key) {
            VrKeyAction.CHAR -> {
                val text = if (keyboardView?.consumeShift() == true) {
                    value.uppercase(Locale.getDefault())
                } else value
                connection.commitText(text, 1)
            }
            VrKeyAction.SPACE -> connection.commitText(" ", 1)
            VrKeyAction.COMMA -> connection.commitText(",", 1)
            VrKeyAction.PERIOD -> connection.commitText(".", 1)
            VrKeyAction.BACKSPACE -> {
                if (!connection.deleteSurroundingText(1, 0)) {
                    connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                    connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                }
            }
            VrKeyAction.ENTER -> {
                connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            }
            VrKeyAction.SHIFT, VrKeyAction.LANGUAGE, VrKeyAction.SYMBOLS -> Unit
        }
    }

    override fun onDestroy() {
        inputSessionActive = false
        publishVisibility(false)
        if (activeService === this) activeService = null
        keyboardView = null
        super.onDestroy()
    }
}

/** Two identical keybeds, one in each headset lens. */
private class VrKeyboardView(
    private val service: VrKeyboardService
) : View(service) {

    private data class Key(
        val label: String,
        val action: VrKeyAction,
        val value: String = "",
        val weight: Float = 1f
    )

    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(246, 8, 12, 27)
    }
    private val panelEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 115, 137, 255)
        style = Paint.Style.STROKE
        strokeWidth = dp(1.1f)
    }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(35, 44, 68)
    }
    private val keyAltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(57, 62, 100)
    }
    private val keyDownPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(83, 91, 150)
    }
    private val keyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(
            "sans-serif-medium",
            android.graphics.Typeface.NORMAL
        )
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(205, 218, 255)
        typeface = android.graphics.Typeface.create(
            "sans-serif-medium",
            android.graphics.Typeface.NORMAL
        )
    }
    private val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val pointerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 120, 110, 255)
    }

    private var russian = Locale.getDefault().language == "ru"
    private var shifted = false
    private var symbols = false
    private var pointerVisible = false
    private var pointerX = 0.5f
    private var pointerY = 0f
    private var pressedKey: Key? = null
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchMoved = false

    init {
        isFocusable = false
        isClickable = true
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    fun consumeShift(): Boolean {
        val wasShifted = shifted
        shifted = false
        invalidate()
        return wasShifted
    }

    fun clearPointer() {
        pointerVisible = false
        pressedKey = null
        invalidate()
    }

    fun routeHandInput(input: HandInput): Boolean {
        val display = resources.displayMetrics
        val displayWidth = display.widthPixels.toFloat()
        val displayHeight = display.heightPixels.toFloat()
        if (displayWidth <= 0f || displayHeight <= 0f || width <= 0 || height <= 0) return false

        val preferred = min(displayHeight * 0.92f, displayWidth * 0.47f) *
            ARSettings.lensScale(context)
        val maxWithoutOverlap = displayWidth * ARSettings.lensSpacing(context) * 0.92f
        val eyeSize = preferred.coerceAtMost(maxWithoutOverlap.coerceAtLeast(1f))
        val eyeTop = (displayHeight - eyeSize) / 2f
        val eyeLeft = displayWidth / 2f -
            displayWidth * ARSettings.lensSpacing(context) / 2f - eyeSize / 2f
        val screenX = eyeLeft + input.x.coerceIn(0f, 1f) * eyeSize
        val screenY = eyeTop + input.y.coerceIn(0f, 1f) * eyeSize

        val location = IntArray(2)
        getLocationOnScreen(location)
        val localX = screenX - location[0]
        val localY = screenY - location[1]
        if (localY !in 0f..height.toFloat() ||
            localX !in 0f..(width / 2f)
        ) {
            pointerVisible = false
            postInvalidateOnAnimation()
            return false
        }

        pointerX = (localX / (width / 2f).coerceAtLeast(1f)).coerceIn(0f, 1f)
        pointerY = (localY / height.toFloat()).coerceIn(0f, 1f)
        pointerVisible = true

        if (input.buttonSignal == "CLICK") {
            val key = keyAt(localX, localY)
            if (key != null) post { performKey(key) }
        }
        postInvalidateOnAnimation()
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthPx = MeasureSpec.getSize(widthMeasureSpec)
        val desiredHeight = dp(252f).toInt()
        val heightPx = when (MeasureSpec.getMode(heightMeasureSpec)) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
            MeasureSpec.AT_MOST -> desiredHeight.coerceAtMost(MeasureSpec.getSize(heightMeasureSpec))
            else -> desiredHeight
        }
        setMeasuredDimension(widthPx, heightPx)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val halfWidth = width / 2f
        drawKeybed(canvas, 0f, halfWidth)
        drawKeybed(canvas, halfWidth, halfWidth)
        if (pointerVisible) {
            drawPointer(canvas, 0f, halfWidth)
            drawPointer(canvas, halfWidth, halfWidth)
        }
    }

    private fun drawKeybed(canvas: Canvas, left: Float, halfWidth: Float) {
        val outer = RectF(
            left + halfWidth * 0.025f,
            height * 0.035f,
            left + halfWidth * 0.975f,
            height * 0.965f
        )
        canvas.drawRoundRect(outer, dp(9f), dp(9f), backgroundPaint)
        canvas.drawRoundRect(outer, dp(9f), dp(9f), panelEdgePaint)

        titlePaint.textSize = dp(9f)
        val title = if (russian) "AR INPUT  ·  РУССКИЙ" else "AR INPUT  ·  ENGLISH"
        canvas.drawText(title, outer.left + dp(7f), outer.top + dp(12f), titlePaint)

        val rows = keyboardRows()
        val top = outer.top + dp(18f)
        val bottom = outer.bottom - dp(5f)
        val rowHeight = (bottom - top) / rows.size
        rows.forEachIndexed { rowIndex, row ->
            drawRow(
                canvas, row, outer.left + dp(4f),
                top + rowIndex * rowHeight, outer.width() - dp(8f), rowHeight
            )
        }
    }

    private fun keyboardRows(): List<List<Key>> {
        if (symbols) {
            return listOf(
                "1234567890".map { Key(it.toString(), VrKeyAction.CHAR, it.toString()) },
                listOf("!", "@", "#", "$", "%", "&", "-", "+", "(", ")")
                    .map { Key(it, VrKeyAction.CHAR, it) },
                listOf(Key("ABC", VrKeyAction.SYMBOLS)) +
                    listOf(":", ";", "'", "\"", "/", "?", "⌫").map {
                        Key(it, if (it == "⌫") VrKeyAction.BACKSPACE else VrKeyAction.CHAR, it)
                    },
                bottomRow()
            )
        }

        val first = if (russian) "йцукенгшщзх" else "qwertyuiop"
        val second = if (russian) "фывапролджэ" else "asdfghjkl"
        val third = if (russian) "ячсмитьбю" else "zxcvbnm"
        return listOf(
            first.map { Key(it.toString(), VrKeyAction.CHAR, it.toString()) },
            second.map { Key(it.toString(), VrKeyAction.CHAR, it.toString()) },
            listOf(Key("⇧", VrKeyAction.SHIFT, weight = 1.25f)) +
                third.map { Key(it.toString(), VrKeyAction.CHAR, it.toString()) } +
                listOf(Key("⌫", VrKeyAction.BACKSPACE, weight = 1.25f)),
            bottomRow()
        )
    }

    private fun bottomRow(): List<Key> = listOf(
        Key("?123", VrKeyAction.SYMBOLS, weight = 1.25f),
        Key(",", VrKeyAction.COMMA),
        Key(if (russian) "РУС/ENG" else "ENG/РУС", VrKeyAction.LANGUAGE, weight = 1.8f),
        Key(if (russian) "ПРОБЕЛ" else "SPACE", VrKeyAction.SPACE, weight = 3.2f),
        Key(".", VrKeyAction.PERIOD),
        Key("↵", VrKeyAction.ENTER, weight = 1.25f)
    )

    private fun drawRow(
        canvas: Canvas,
        keys: List<Key>,
        left: Float,
        top: Float,
        rowWidth: Float,
        rowHeight: Float
    ) {
        val gap = dp(2.2f)
        val usable = rowWidth - gap * (keys.size - 1)
        val totalWeight = keys.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(1f)
        var x = left
        keys.forEach { key ->
            val keyWidth = usable * key.weight / totalWeight
            val rect = RectF(x, top + dp(1f), x + keyWidth, top + rowHeight - dp(2f))
            val paint = when {
                key == pressedKey -> keyDownPaint
                key.action == VrKeyAction.SHIFT || key.action == VrKeyAction.BACKSPACE ||
                    key.action == VrKeyAction.ENTER || key.action == VrKeyAction.SYMBOLS -> keyAltPaint
                else -> keyPaint
            }
            canvas.drawRoundRect(rect, dp(4f), dp(4f), paint)
            keyTextPaint.textSize = min(rect.height() * 0.36f, rect.width() * 0.24f).coerceAtLeast(dp(8f))
            val label = when {
                key.action == VrKeyAction.CHAR && shifted -> key.value.uppercase(Locale.getDefault())
                key.label == "ПРОБЕЛ" -> "пробел"
                key.label == "SPACE" -> "space"
                else -> key.label
            }
            canvas.drawText(
                label,
                rect.centerX(),
                rect.centerY() - (keyTextPaint.ascent() + keyTextPaint.descent()) / 2f,
                keyTextPaint
            )
            x += keyWidth + gap
        }
    }

    private fun drawPointer(canvas: Canvas, left: Float, halfWidth: Float) {
        val x = left + halfWidth * pointerX
        val y = height * pointerY
        canvas.drawCircle(x, y, dp(12f), pointerGlowPaint)
        canvas.drawCircle(x, y, dp(3.2f), pointerPaint)
    }

    private fun keyAt(x: Float, y: Float): Key? {
        val outerTop = height * 0.035f
        val outerBottom = height * 0.965f
        if (y !in outerTop..outerBottom) return null
        val top = outerTop + dp(18f)
        val bottom = outerBottom - dp(5f)
        val rows = keyboardRows()
        val rowHeight = (bottom - top) / rows.size
        val rowIndex = ((y - top) / rowHeight).toInt().coerceIn(0, rows.lastIndex)
        val left = dp(4f)
        val halfWidth = width / 2f
        val rowWidth = halfWidth - dp(8f)
        val localX = (x % halfWidth) - left
        val row = rows[rowIndex]
        val gap = dp(2.2f)
        val usable = rowWidth - gap * (row.size - 1)
        val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(1f)
        var cursor = 0f
        row.forEach { key ->
            val keyWidth = usable * key.weight / totalWeight
            if (localX >= cursor && localX <= cursor + keyWidth) return key
            cursor += keyWidth + gap
        }
        return null
    }

    private fun performKey(key: Key) {
        pressedKey = key
        postInvalidateOnAnimation()
        when (key.action) {
            VrKeyAction.CHAR -> service.commitKey(VrKeyAction.CHAR, key.value)
            VrKeyAction.SPACE,
            VrKeyAction.COMMA,
            VrKeyAction.PERIOD,
            VrKeyAction.BACKSPACE,
            VrKeyAction.ENTER -> service.commitKey(key.action)
            VrKeyAction.SHIFT -> shifted = !shifted
            VrKeyAction.LANGUAGE -> russian = !russian
            VrKeyAction.SYMBOLS -> symbols = !symbols
        }
        post {
            pressedKey = null
            invalidate()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x
                touchDownY = event.y
                touchMoved = false
                pressedKey = keyAt(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (kotlin.math.abs(event.x - touchDownX) > dp(8f) ||
                    kotlin.math.abs(event.y - touchDownY) > dp(8f)
                ) touchMoved = true
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!touchMoved) keyAt(event.x, event.y)?.let(::performKey)
                pressedKey = null
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedKey = null
                invalidate()
                return true
            }
        }
        return true
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
