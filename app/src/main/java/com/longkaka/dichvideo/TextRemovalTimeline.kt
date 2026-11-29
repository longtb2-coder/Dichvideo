package com.longkaka.dichvideo

/**
 * Converts sampled OCR tracks into per-frame glyph boxes.
 *
 * Interpolation is deliberately short-range and only allowed when adjacent
 * observations contain the same text and same number of OCR elements. Missing
 * OCR elements never fall back to the enclosing line rectangle.
 */
object TextRemovalTimeline {
    data class FrameMasks(
        val timeMs: Long,
        val boxes: List<TextGlyphBox>,
        val activeTrackIds: List<Int>,
        val interpolatedTracks: Int,
        val manualStrokes: List<ManualGlyphMaskRasterizer.Stroke> = emptyList()
    )

    fun at(
        tracks: List<TextRegionTracker.Track>,
        timeMs: Long,
        frameWidth: Int,
        frameHeight: Int,
        maxInterpolationGapMs: Long = 1_500L,
        maxHoldDistanceMs: Long = 180L
    ): FrameMasks {
        require(timeMs >= 0L && frameWidth > 0 && frameHeight > 0)
        val boxes = mutableListOf<TextGlyphBox>()
        val active = mutableListOf<Int>()
        val manualStrokes = mutableListOf<ManualGlyphMaskRasterizer.Stroke>()
        var interpolated = 0

        tracks.forEach { track ->
            val samples = track.samples.sortedBy { it.timeMs }
            if (samples.isEmpty()) return@forEach
            val exact = samples.firstOrNull { it.timeMs == timeMs }
            val chosen: List<TextGlyphBox>? = if (exact != null) {
                exact.glyphBoxes.takeIf { it.isNotEmpty() }
            } else {
                val before = samples.lastOrNull { it.timeMs < timeMs }
                val after = samples.firstOrNull { it.timeMs > timeMs }
                when {
                    before != null && after != null -> {
                        val gap = after.timeMs - before.timeMs
                        if (gap <= 0L || gap > maxInterpolationGapMs ||
                            normalize(before.text) != normalize(after.text) ||
                            before.glyphBoxes.isEmpty() ||
                            before.glyphBoxes.size != after.glyphBoxes.size) {
                            null
                        } else {
                            interpolated++
                            val fraction = (timeMs - before.timeMs).toDouble() / gap.toDouble()
                            before.glyphBoxes.zip(after.glyphBoxes).map { (a, b) ->
                                interpolate(a, b, fraction)
                            }
                        }
                    }
                    before != null && distance(before.timeMs, timeMs) <= maxHoldDistanceMs ->
                        before.glyphBoxes.takeIf { it.isNotEmpty() }
                    after != null && distance(after.timeMs, timeMs) <= maxHoldDistanceMs ->
                        after.glyphBoxes.takeIf { it.isNotEmpty() }
                    else -> null
                }
            }
            if (!chosen.isNullOrEmpty()) {
                active += track.id
                manualStrokes += track.maskStrokes
                chosen.forEach { box ->
                    val normalized = normalizeBox(box, samples.first().frameWidth, samples.first().frameHeight)
                    val scaled = TextGlyphBox(
                        (normalized.left * frameWidth).toInt(),
                        (normalized.top * frameHeight).toInt(),
                        (normalized.right * frameWidth).toInt(),
                        (normalized.bottom * frameHeight).toInt()
                    ).clipped(frameWidth, frameHeight)
                    if (scaled != null) boxes += scaled
                }
            }
        }
        return FrameMasks(timeMs, boxes, active, interpolated, manualStrokes)
    }

    private data class NormalizedBox(val left: Double, val top: Double, val right: Double, val bottom: Double)

    private fun normalizeBox(box: TextGlyphBox, width: Int, height: Int): NormalizedBox {
        val safeWidth = width.coerceAtLeast(1)
        val safeHeight = height.coerceAtLeast(1)
        return NormalizedBox(
            box.left.toDouble() / safeWidth,
            box.top.toDouble() / safeHeight,
            box.right.toDouble() / safeWidth,
            box.bottom.toDouble() / safeHeight
        )
    }

    private fun interpolate(a: TextGlyphBox, b: TextGlyphBox, t: Double) = TextGlyphBox(
        lerp(a.left, b.left, t), lerp(a.top, b.top, t),
        lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t)
    )

    private fun lerp(a: Int, b: Int, t: Double): Int =
        (a + (b - a) * t).toInt()

    private fun normalize(value: String): String = value.trim().replace(Regex("\\s+"), "")
    private fun distance(a: Long, b: Long): Long = if (a >= b) a - b else b - a
}
