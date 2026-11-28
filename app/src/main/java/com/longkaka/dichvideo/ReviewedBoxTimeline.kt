package com.longkaka.dichvideo

/**
 * Builds a normalized OCR-box timeline for downstream mask tracking.
 *
 * These boxes are search/registration regions, NOT glyph masks. They must never
 * be used as filled removal rectangles. A future renderer must derive glyph
 * masks per frame and stop interpolation at scene cuts or long observation gaps.
 */
internal object ReviewedBoxTimeline {
    data class Box(val left: Double, val top: Double, val right: Double, val bottom: Double)
    data class Keyframe(val timeMs: Long, val box: Box)

    fun build(
        observations: List<Keyframe>,
        startMs: Long,
        endMs: Long,
        fallback: Box
    ): List<Keyframe> {
        if (startMs < 0L || endMs <= startMs) return emptyList()
        val valid = observations
            .filter { it.timeMs >= 0L && isValid(it.box) }
            .map { Keyframe(it.timeMs, clamp(it.box)) }
            .filter { isValid(it.box) }
            .sortedBy { it.timeMs }
            .distinctBy { it.timeMs }

        val inside = valid.filter { it.timeMs in startMs..endMs }.toMutableList()
        val startBox = valid.minByOrNull { distance(it.timeMs, startMs) }?.box
            ?: clamp(fallback)
        val endBox = valid.minByOrNull { distance(it.timeMs, endMs) }?.box
            ?: clamp(fallback)

        inside.add(Keyframe(startMs, startBox))
        inside.add(Keyframe(endMs, endBox))
        return inside.sortedBy { it.timeMs }.distinctBy { it.timeMs }
    }

    private fun distance(a: Long, b: Long): Long =
        if (a >= b) a - b else b - a

    private fun isValid(box: Box): Boolean =
        box.left.isFinite() && box.top.isFinite() &&
            box.right.isFinite() && box.bottom.isFinite() &&
            box.left < box.right && box.top < box.bottom

    private fun clamp(box: Box): Box {
        val left = box.left.coerceIn(0.0, 1.0)
        val top = box.top.coerceIn(0.0, 1.0)
        val right = box.right.coerceIn(0.0, 1.0)
        val bottom = box.bottom.coerceIn(0.0, 1.0)
        return Box(left, top, right, bottom)
    }
}
