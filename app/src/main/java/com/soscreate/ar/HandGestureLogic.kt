package com.soscreate.ar

import kotlin.math.min
import kotlin.math.sqrt
import java.util.ArrayDeque

/** Pure gesture/cursor math; kept JVM-testable and independent of Android/MediaPipe. */
object HandGestureLogic {
    const val CAMERA_CROP_SCALE = 0.82f
    // Legacy single-frame thresholds retained for callers that use isPinching() directly.
    // The production PinchRatioFilter below deliberately uses a more forgiving hysteresis.
    const val PINCH_ENTER_RATIO = 0.30f
    const val PINCH_EXIT_RATIO = 0.46f
    const val MIN_GESTURE_CONFIDENCE = 0.62f
    /** Move the contact point farther beyond landmark 4 toward the outer end of the thumb pad. */
    const val THUMB_TIP_EXTENSION = 0.08f

    fun extendThumbTip(tip: HandPoint, previousJoint: HandPoint?): HandPoint {
        if (previousJoint == null) return tip
        val extension = THUMB_TIP_EXTENSION
        return HandPoint(
            x = tip.x + (tip.x - previousJoint.x) * extension,
            y = tip.y + (tip.y - previousJoint.y) * extension,
            z = tip.z + (tip.z - previousJoint.z) * extension
        )
    }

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

    /** Index-to-thumb distance as a fraction of 3D palm width. */
    fun pinchRatio(points: List<HandPoint>): Float? {
        if (points.size < 21) return null
        val palmWidth = distance3d(points[5], points[17])
        if (!palmWidth.isFinite() || palmWidth < 0.0001f) return null
        return distance3d(points[4], points[8]) / palmWidth
    }

    fun isPinching(distanceInPalmWidths: Float, wasPinching: Boolean): Boolean {
        return distanceInPalmWidths < if (wasPinching) PINCH_EXIT_RATIO else PINCH_ENTER_RATIO
    }

    fun describeGesture(name: String): String = when (name) {
        "Middle_Ring_Click" -> "Коснись кончиками среднего и безымянного пальцев для нажатия"
        "Pointing_Up" -> "Указательный наведён · курсор"
        "Open_Palm" -> "Открытая ладонь · без действия"
        "Closed_Fist" -> "Левый кулак вверх/вниз · медленная прокрутка сайта"
        "Thumb_Up" -> "Большой палец вверх · центрировать взгляд"
        "Victory" -> "V-жест · выход"
        "Thumb_Down" -> "Большой палец вниз · без действия"
        "ILoveYou" -> "Жест I Love You · без действия"
        else -> "Поза не определена"
    }

    private fun distance3d(a: HandPoint, b: HandPoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}

/**
 * Majority-vote temporal filter. It ignores one-frame label jumps and requires
 * several empty frames before releasing a held pose.
 */
class GestureStabilizer(
    private val windowFrames: Int = 5,
    private val votesRequired: Int = 3,
    private val emptyFramesRequired: Int = 3
) {
    private val history = ArrayDeque<String>()
    private var stable = ""

    init {
        require(windowFrames >= 3)
        require(votesRequired in 2..windowFrames)
        require(emptyFramesRequired in 2..windowFrames)
    }

    fun update(raw: String): String {
        history.addLast(raw)
        while (history.size > windowFrames) history.removeFirst()

        val emptyVotes = history.count { it.isBlank() }
        val best = history.asSequence()
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }

        if (best != null && best.value >= votesRequired) {
            stable = best.key
        } else if (emptyVotes >= emptyFramesRequired) {
            stable = ""
        }
        return stable
    }

    fun reset(): String {
        history.clear()
        stable = ""
        return stable
    }
}


/** Median smoothing plus hysteresis for thumb/index contact, tolerant of one noisy landmark frame. */
class PinchRatioFilter(
    private val enterRatio: Float = 0.40f,
    private val exitRatio: Float = 0.54f,
    private val strongContactRatio: Float = 0.20f,
    private val clearReleaseRatio: Float = 0.58f
) {
    private val values = ArrayDeque<Float>()
    private var active = false
    private var enterFrames = 0
    private var exitFrames = 0

    fun update(rawRatio: Float?, dragging: Boolean = false): Boolean {
        if (rawRatio == null || !rawRatio.isFinite() || rawRatio !in 0f..2f) {
            enterFrames = 0
            exitFrames++
            if (exitFrames >= if (dragging) 3 else 2) {
                active = false
                exitFrames = 0
                values.clear()
            }
            return active
        }

        // A clearly opened hand is an unambiguous end of a tap. Release immediately so a
        // fast second tap is not swallowed by the three-frame median window.
        if (active && !dragging && rawRatio >= clearReleaseRatio) {
            active = false
            enterFrames = 0
            exitFrames = 0
            values.clear()
            return false
        }

        // A clearly closed thumb/index contact starts immediately and discards stale open
        // samples left by the previous tap.
        if (!active && rawRatio <= strongContactRatio) {
            active = true
            enterFrames = 0
            exitFrames = 0
            values.clear()
            values.addLast(rawRatio)
            return true
        }

        if (!active && rawRatio >= clearReleaseRatio) {
            values.clear()
            enterFrames = 0
            return false
        }

        values.addLast(rawRatio)
        while (values.size > 3) values.removeFirst()
        val sorted = values.sorted()
        val ratio = sorted[sorted.size / 2]

        if (!active) {
            if (ratio < enterRatio) {
                enterFrames++
                if (enterFrames >= 2) {
                    active = true
                    enterFrames = 0
                    exitFrames = 0
                }
            } else {
                enterFrames = 0
            }
        } else {
            val releaseThreshold = if (dragging) exitRatio + 0.12f else exitRatio
            if (ratio > releaseThreshold) {
                exitFrames++
                if (exitFrames >= if (dragging) 3 else 2) {
                    active = false
                    exitFrames = 0
                    enterFrames = 0
                    values.clear()
                }
            } else {
                exitFrames = 0
            }
        }
        return active
    }

    fun reset(): Boolean {
        values.clear()
        active = false
        enterFrames = 0
        exitFrames = 0
        return false
    }
}


/**
 * Emits one click when the middle and ring fingertips make contact.
 * A new click is possible only after the fingers have separated for several frames.
 */
class ContactClickController(
    private val enterFramesRequired: Int = 2,
    private val releaseFramesRequired: Int = 3
) {
    private var armed = false
    private var contactFrames = 0
    private var releaseFrames = 0

    init {
        require(enterFramesRequired >= 1)
        require(releaseFramesRequired >= 1)
    }

    fun update(contactPose: Boolean, handPresent: Boolean = true): Boolean {
        if (!handPresent) {
            reset()
            return false
        }

        if (!contactPose) {
            contactFrames = 0
            if (!armed) {
                releaseFrames++
                if (releaseFrames >= releaseFramesRequired) {
                    armed = true
                    releaseFrames = 0
                }
            }
            return false
        }

        releaseFrames = 0
        if (!armed) {
            contactFrames = 0
            return false
        }

        contactFrames++
        if (contactFrames >= enterFramesRequired) {
            armed = false
            contactFrames = 0
            return true
        }
        return false
    }

    fun reset() {
        armed = false
        contactFrames = 0
        releaseFrames = 0
    }
}


/**
 * Continuous browser scrolling from the anatomical left fist.
 * The first fist frame captures a neutral height. Moving the fist down produces a
 * negative value for the scene's existing drag-scroll callback (which inverts it
 * into a positive page scroll); moving up produces the opposite sign.
 */
class LeftFistScrollController(
    private val deadZone: Float = 0.045f,
    private val gain: Float = 0.015f,
    private val maximumSpeed: Float = 0.0028f,
    private val smoothing: Float = 0.35f
) {
    private var active = false
    private var neutralY = 0f
    private var filteredSpeed = 0f

    init {
        require(deadZone >= 0f)
        require(gain > 0f)
        require(maximumSpeed > 0f)
        require(smoothing in 0f..1f)
    }

    /** Returns scroll input per frame; zero immediately cancels scrolling. */
    fun update(fistClosed: Boolean, palmY: Float): Float {
        if (!fistClosed || !palmY.isFinite()) {
            reset()
            return 0f
        }

        if (!active) {
            active = true
            neutralY = palmY
            filteredSpeed = 0f
            return 0f
        }

        val displacement = palmY - neutralY
        val magnitude = (kotlin.math.abs(displacement) - deadZone).coerceAtLeast(0f)
        val speed = (magnitude * gain).coerceAtMost(maximumSpeed)
        val target = if (displacement > 0f) -speed else speed
        filteredSpeed += (target - filteredSpeed) * smoothing
        return filteredSpeed
    }

    fun reset() {
        active = false
        neutralY = 0f
        filteredSpeed = 0f
    }

    fun isActive(): Boolean = active
}
