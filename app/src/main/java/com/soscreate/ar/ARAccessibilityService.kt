package com.soscreate.ar

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.ConcurrentHashMap

/**
 * Built-in input relay for AR virtual displays. It is an Android accessibility service,
 * not a separate APK, ADB daemon, or companion application.
 */
class ARAccessibilityService : AccessibilityService() {

    private data class PendingTouch(
        val path: Path,
        var lastX: Float,
        var lastY: Float,
        var samples: Int
    )

    private val pendingTouches = HashMap<Int, PendingTouch>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected = this
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        pendingTouches.clear()
    }

    override fun onDestroy() {
        pendingTouches.clear()
        if (connected === this) connected = null
        super.onDestroy()
    }

    fun dispatchTap(displayId: Int, x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 0.1f, y + 0.1f)
        }
        return dispatchPath(displayId, path, 70L)
    }

    fun injectTouch(displayId: Int, action: Int, x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        when (action) {
            android.view.MotionEvent.ACTION_DOWN -> {
                val path = Path().apply { moveTo(x, y) }
                pendingTouches[displayId] = PendingTouch(path, x, y, 1)
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val state = pendingTouches[displayId] ?: return false
                state.path.lineTo(x, y)
                state.lastX = x
                state.lastY = y
                state.samples++
                return true
            }
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL -> {
                val state = pendingTouches.remove(displayId) ?: return dispatchTap(displayId, x, y)
                state.path.lineTo(x, y)
                return dispatchPath(displayId, state.path, (state.samples * 22L).coerceIn(70L, 900L))
            }
        }
        return false
    }

    private fun dispatchPath(displayId: Int, path: Path, durationMs: Long): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val gesture = GestureDescription.Builder()
            .setDisplayId(displayId)
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(1L)))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun sendText(displayId: Int, value: String): Boolean {
        if (value.isEmpty()) return true
        val node = findFocusedEditable(displayId) ?: return false
        return try {
            val current = node.text?.toString().orEmpty()
            val selectionStart = node.textSelectionStart.takeIf { it >= 0 } ?: current.length
            val selectionEnd = node.textSelectionEnd.takeIf { it >= 0 } ?: selectionStart
            val start = minOf(selectionStart, selectionEnd).coerceIn(0, current.length)
            val end = maxOf(selectionStart, selectionEnd).coerceIn(start, current.length)
            val updated = current.substring(0, start) + value + current.substring(end)
            val cursor = start + value.length
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
            }
            val changed = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (changed) {
                val selection = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
            }
            changed
        } finally {
            node.recycle()
        }
    }

    fun sendKey(displayId: Int, keyCode: Int): Boolean {
        val node = findFocusedEditable(displayId) ?: return false
        return try {
            when (keyCode) {
                KeyEvent.KEYCODE_DEL -> {
                    val current = node.text?.toString().orEmpty()
                    val selectionStart = node.textSelectionStart.takeIf { it >= 0 } ?: current.length
                    val selectionEnd = node.textSelectionEnd.takeIf { it >= 0 } ?: selectionStart
                    var start = minOf(selectionStart, selectionEnd).coerceIn(0, current.length)
                    val end = maxOf(selectionStart, selectionEnd).coerceIn(start, current.length)
                    if (start == end && start > 0) start--
                    val updated = current.removeRange(start, end)
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
                    }
                    val changed = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    if (changed) {
                        val selection = Bundle().apply {
                            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
                            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, start)
                        }
                        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
                    }
                    changed
                }
                KeyEvent.KEYCODE_ENTER -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    } else false
                }
                else -> false
            }
        } finally {
            node.recycle()
        }
    }

    private fun findFocusedEditable(displayId: Int): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val candidates = runCatching {
            windows.filter { it.displayId == displayId }.sortedByDescending { it.isFocused }
        }.getOrDefault(emptyList())
        for (window in candidates) {
            val root = runCatching { window.root }.getOrNull() ?: continue
            val focused = runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
                ?: if (root.isEditable) AccessibilityNodeInfo.obtain(root) else null
            root.recycle()
            if (focused != null && focused.isEditable) return focused
            focused?.recycle()
        }
        return null
    }

    companion object {
        @Volatile private var connected: ARAccessibilityService? = null

        fun connectedService(): ARAccessibilityService? = connected

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            val expected = ComponentName(context, ARAccessibilityService::class.java).flattenToString()
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
        }

        fun dispatchTap(displayId: Int, x: Float, y: Float): Boolean =
            connected?.dispatchTap(displayId, x, y) ?: false

        fun injectTouch(displayId: Int, action: Int, x: Float, y: Float): Boolean =
            connected?.injectTouch(displayId, action, x, y) ?: false

        fun sendText(displayId: Int, value: String): Boolean =
            connected?.sendText(displayId, value) ?: false

        fun sendKey(displayId: Int, keyCode: Int): Boolean =
            connected?.sendKey(displayId, keyCode) ?: false
    }
}
