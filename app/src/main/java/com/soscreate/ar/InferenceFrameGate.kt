package com.soscreate.ar

/**
 * Stateless-per-frame cadence gate for expensive inference. The caller must consult this
 * before acquiring any in-flight lock so skipped frames cannot strand that lock.
 */
internal class InferenceFrameGate(private val skipEvery: Int = 3) {
    private var frameIndex = 0

    init {
        require(skipEvery >= 1) { "skipEvery must be at least one" }
    }

    fun shouldInfer(): Boolean {
        if (skipEvery == 1) return true
        frameIndex = (frameIndex + 1) % skipEvery
        return frameIndex != 0
    }

    fun reset() {
        frameIndex = 0
    }
}
