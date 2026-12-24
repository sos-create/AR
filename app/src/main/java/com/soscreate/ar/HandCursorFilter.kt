package com.soscreate.ar

import kotlin.math.abs

/**
 * Adaptive low-pass filter for hand landmarks in normalized image coordinates.
 * It suppresses small tracking jitter while increasing its response speed when
 * the fingertip moves quickly, avoiding the heavy lag of a fixed moving average.
 */
class HandCursorFilter(
    private val minCutoffHz: Float = 1.9f,
    private val beta: Float = 0.18f,
    private val derivativeCutoffHz: Float = 1.0f
) {
    private var initialized = false
    private var lastTimeMs = 0L
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var filteredX = 0f
    private var filteredY = 0f
    private var derivativeX = 0f
    private var derivativeY = 0f

    fun update(x: Float, y: Float, timeMs: Long): Pair<Float, Float> {
        if (!x.isFinite() || !y.isFinite()) {
            return if (initialized) filteredX to filteredY else 0.5f to 0.5f
        }

        val rawX = x.coerceIn(0f, 1f)
        val rawY = y.coerceIn(0f, 1f)
        if (!initialized) {
            initialized = true
            lastTimeMs = timeMs
            lastRawX = rawX
            lastRawY = rawY
            filteredX = rawX
            filteredY = rawY
            derivativeX = 0f
            derivativeY = 0f
            return filteredX to filteredY
        }

        val effectiveTime = if (timeMs > lastTimeMs) timeMs else lastTimeMs + 33L
        val dt = ((effectiveTime - lastTimeMs).coerceIn(8L, 100L)) / 1000f
        lastTimeMs = effectiveTime

        val rawVelocityX = (rawX - lastRawX) / dt
        val rawVelocityY = (rawY - lastRawY) / dt
        val derivativeAlpha = alpha(derivativeCutoffHz, dt)
        derivativeX += derivativeAlpha * (rawVelocityX - derivativeX)
        derivativeY += derivativeAlpha * (rawVelocityY - derivativeY)

        val cutoffX = minCutoffHz + beta * abs(derivativeX)
        val cutoffY = minCutoffHz + beta * abs(derivativeY)
        filteredX += alpha(cutoffX, dt) * (rawX - filteredX)
        filteredY += alpha(cutoffY, dt) * (rawY - filteredY)

        lastRawX = rawX
        lastRawY = rawY
        return filteredX.coerceIn(0f, 1f) to filteredY.coerceIn(0f, 1f)
    }

    fun reset() {
        initialized = false
        lastTimeMs = 0L
        derivativeX = 0f
        derivativeY = 0f
    }

    private fun alpha(cutoffHz: Float, dt: Float): Float {
        val safeCutoff = cutoffHz.coerceAtLeast(0.01f)
        val tau = 1f / (2f * Math.PI.toFloat() * safeCutoff)
        return 1f / (1f + tau / dt.coerceAtLeast(0.001f))
    }
}
