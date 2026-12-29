package com.soscreate.ar

import kotlin.math.sqrt

/** 3D thumb-to-little contact detector, normalized by palm width for rotation tolerance. */
class ThumbLittleToggleDetector(
    private val enterRatio: Float = 0.32f,
    private val releaseRatio: Float = 0.48f,
    private val enterFramesRequired: Int = 2,
    private val releaseFramesRequired: Int = 2
) {
    private var contactActive = false
    private var enterFrames = 0
    private var releaseFrames = 0

    init {
        require(enterRatio > 0f && releaseRatio > enterRatio)
        require(enterFramesRequired >= 1 && releaseFramesRequired >= 1)
    }

    /** Returns true only on the frame that a new stable contact begins. */
    fun update(worldLandmarks: List<HandPoint>): Boolean {
        val ratio = contactRatio(worldLandmarks)
        if (!contactActive) {
            if (ratio != null && ratio <= enterRatio) {
                enterFrames++
                if (enterFrames >= enterFramesRequired) {
                    contactActive = true
                    enterFrames = 0
                    releaseFrames = 0
                    return true
                }
            } else enterFrames = 0
            return false
        }
        if (ratio == null || ratio >= releaseRatio) {
            releaseFrames++
            if (releaseFrames >= releaseFramesRequired) {
                contactActive = false
                enterFrames = 0
                releaseFrames = 0
            }
        } else releaseFrames = 0
        return false
    }

    fun isContactActive(): Boolean = contactActive

    fun reset() {
        contactActive = false
        enterFrames = 0
        releaseFrames = 0
    }

    private fun contactRatio(points: List<HandPoint>): Float? {
        if (points.size < 21) return null
        val palmWidth = distance(points[5], points[17])
        if (!palmWidth.isFinite() || palmWidth < 0.0001f) return null
        val thumbLittleGap = distance(points[4], points[20]) / palmWidth
        val thumbIndexGap = distance(points[4], points[8]) / palmWidth
        // The little finger must be the closer contact. This gives index/thumb click
        // priority when the two pinches are visually close or the hand is partly curled.
        if (!thumbIndexGap.isFinite() || thumbLittleGap + 0.06f >= thumbIndexGap) return null
        return thumbLittleGap.takeIf { it.isFinite() && it in 0f..3f }
    }

    private fun distance(a: HandPoint, b: HandPoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}
