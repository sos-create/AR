package com.soscreate.ar

import kotlin.math.min

/**
 * Deterministic gesture helpers kept separate from MediaPipe so their behavior can be
 * covered by fast local JVM tests.
 */
object HandGestureLogic {

    const val CAMERA_CROP_SCALE = 0.82f
    const val MIN_PINCH_ENTER = 0.060f
    const val MIN_PINCH_EXIT = 0.085f
    const val MIN_GESTURE_CONFIDENCE = 0.58f

    fun mapToVisibleCrop(
        frameWidth: Int,
        frameHeight: Int,
        x: Float,
        y: Float,
        verticalPosition: Float
    ): Pair<Float, Float> {
        require(frameWidth > 0 && frameHeight > 0) { "Frame dimensions must be positive" }
        val (mappedX, mappedY) = mapToVisibleCropUnclamped(
            frameWidth, frameHeight, x, y, verticalPosition
        )
        return mappedX.coerceIn(0f, 1f) to mappedY.coerceIn(0f, 1f)
    }

    fun mapToVisibleCropUnclamped(
        frameWidth: Int,
        frameHeight: Int,
        x: Float,
        y: Float,
        verticalPosition: Float
    ): Pair<Float, Float> {
        require(frameWidth > 0 && frameHeight > 0) { "Frame dimensions must be positive" }
        val side = min(frameWidth, frameHeight) * CAMERA_CROP_SCALE
        val maxX = frameWidth - side
        val maxY = frameHeight - side
        val left = maxX / 2f
        val top = maxY * verticalPosition.coerceIn(0f, 1f)
        val mappedX = (x * frameWidth - left) / side
        val mappedY = (y * frameHeight - top) / side
        return mappedX to mappedY
    }

    fun isPinching(distanceInShortSide: Float, wasPinching: Boolean): Boolean {
        return distanceInShortSide < if (wasPinching) MIN_PINCH_EXIT else MIN_PINCH_ENTER
    }

    fun describeGesture(name: String): String = when (name) {
        "Pointing_Up" -> "Указательный вверх · поза распознана"
        "Open_Palm" -> "Открытая ладонь · нажать"
        "Closed_Fist" -> "Кулак · прокрутка"
        "Thumb_Up" -> "Большой палец вверх · центрировать взгляд"
        "Victory" -> "V-жест · выход"
        "Thumb_Down" -> "Большой палец вниз · без действия"
        "ILoveYou" -> "Жест I Love You · без действия"
        else -> "Поза не определена"
    }
}

class GestureStabilizer(
    private val framesRequired: Int = 2
) {
    private var candidate = ""
    private var candidateFrames = 0
    private var stable = ""

    init {
        require(framesRequired >= 1)
    }

    fun update(raw: String): String {
        if (raw == candidate) {
            candidateFrames++
        } else {
            candidate = raw
            candidateFrames = 1
        }

        if (candidateFrames >= framesRequired) {
            stable = candidate
        }
        return stable
    }

    fun reset(): String {
        candidate = ""
        candidateFrames = 0
        stable = ""
        return stable
    }
}
