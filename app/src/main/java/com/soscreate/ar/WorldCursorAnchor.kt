package com.soscreate.ar

data class WorldCursorPoint(
    val x: Float,
    val y: Float,
    val z: Float
) {
    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
}

/**
 * Holds the point selected by a click for the click-feedback interval.
 * It deliberately does not follow later camera or hand-ray updates.
 */
class WorldCursorAnchor {
    private var point: WorldCursorPoint? = null
    private var expiresAtMs = 0L

    fun latch(point: WorldCursorPoint?, untilMs: Long) {
        this.point = point?.takeIf { it.isFinite() }
        expiresAtMs = if (this.point != null) untilMs else 0L
    }

    fun current(nowMs: Long): WorldCursorPoint? {
        val current = point ?: return null
        if (nowMs >= expiresAtMs) {
            clear()
            return null
        }
        return current
    }

    fun clear() {
        point = null
        expiresAtMs = 0L
    }
}
