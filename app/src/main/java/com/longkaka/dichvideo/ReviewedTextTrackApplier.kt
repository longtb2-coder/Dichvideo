package com.longkaka.dichvideo

import org.json.JSONObject

/**
 * Applies the user's approved review intervals and normalized keyframe boxes
 * to OCR tracks before frame repair. The reviewed line box is used as a
 * conservative search window; GlyphPixelMaskBuilder still extracts contrasting
 * glyph pixels instead of inpainting the entire rectangle.
 */
object ReviewedTextTrackApplier {
    fun apply(
        sourceTracks: List<TextRegionTracker.Track>,
        review: JSONObject
    ): List<TextRegionTracker.Track> {
        val decisions = review.optJSONArray("tracks") ?: return emptyList()
        val byId = buildMap<Int, JSONObject> {
            for (index in 0 until decisions.length()) {
                val decision = decisions.optJSONObject(index) ?: continue
                val id = decision.optInt("trackId", -1)
                if (id >= 0) put(id, decision)
            }
        }
        return sourceTracks.mapNotNull { track ->
            val decision = byId[track.id] ?: return@mapNotNull null
            if (!decision.optBoolean("approved", false)) return@mapNotNull null

            val startMs = decision.optLong("startMs", track.firstSeenMs).coerceAtLeast(0L)
            val endMs = decision.optLong("endMs", track.lastSeenMs)
                .coerceAtLeast(startMs + 1L)
            val firstSample = track.samples.firstOrNull() ?: return@mapNotNull null
            val width = firstSample.frameWidth.coerceAtLeast(1)
            val height = firstSample.frameHeight.coerceAtLeast(1)
            val keyframes = decision.optJSONObject("temporalBoxTrack")
                ?.optJSONArray("keyframes")
            val reviewedSamples = mutableListOf<TextRegionTracker.Sample>()

            if (keyframes != null) {
                for (index in 0 until keyframes.length()) {
                    val frame = keyframes.optJSONObject(index) ?: continue
                    val timeMs = frame.optLong("timeMs", -1L)
                    if (timeMs < startMs || timeMs > endMs) continue
                    val left = frame.optDouble("left", Double.NaN)
                    val top = frame.optDouble("top", Double.NaN)
                    val right = frame.optDouble("right", Double.NaN)
                    val bottom = frame.optDouble("bottom", Double.NaN)
                    if (!left.isFinite() || !top.isFinite() || !right.isFinite() ||
                        !bottom.isFinite() || left < 0.0 || top < 0.0 ||
                        right > 1.0 || bottom > 1.0 || right <= left || bottom <= top) continue
                    val box = TextGlyphBox(
                        (left * width).toInt().coerceIn(0, width - 1),
                        (top * height).toInt().coerceIn(0, height - 1),
                        (right * width).toInt().coerceIn(1, width),
                        (bottom * height).toInt().coerceIn(1, height)
                    ).clipped(width, height) ?: continue
                    reviewedSamples += TextRegionTracker.Sample(
                        timeMs, track.text, box.left, box.top, box.right, box.bottom,
                        width, height, listOf(box)
                    )
                }
            }

            // Older review files may not contain temporal keyframes. Keep their
            // OCR glyph observations, but still honor the approved time interval.
            val samples = if (reviewedSamples.isNotEmpty()) {
                reviewedSamples.distinctBy { it.timeMs }.sortedBy { it.timeMs }
            } else {
                track.samples.filter { it.timeMs in startMs..endMs }
            }
            if (samples.isEmpty()) return@mapNotNull null
            val strokesJson = decision.optJSONArray("maskStrokes")
            val strokes = mutableListOf<ManualGlyphMaskRasterizer.Stroke>()
            if (strokesJson != null) {
                for (strokeIndex in 0 until strokesJson.length()) {
                    val stroke = strokesJson.optJSONObject(strokeIndex) ?: continue
                    val pointsJson = stroke.optJSONArray("points") ?: continue
                    val points = mutableListOf<ManualGlyphMaskRasterizer.Point>()
                    for (pointIndex in 0 until pointsJson.length()) {
                        val point = pointsJson.optJSONObject(pointIndex) ?: continue
                        val x = point.optDouble("x", Double.NaN)
                        val y = point.optDouble("y", Double.NaN)
                        if (!x.isFinite() || !y.isFinite() || x !in 0.0..1.0 || y !in 0.0..1.0) continue
                        points += ManualGlyphMaskRasterizer.Point(x.toFloat(), y.toFloat())
                    }
                    if (points.isNotEmpty()) {
                        val brushWidth = stroke.optDouble("width", 0.012).toFloat()
                        if (brushWidth.isFinite()) strokes += ManualGlyphMaskRasterizer.Stroke(
                            stroke.optBoolean("erase", false), brushWidth.coerceIn(0.001f, 0.15f), points
                        )
                    }
                }
            }
            track.copy(firstSeenMs = startMs, lastSeenMs = endMs, samples = samples, maskStrokes = strokes)
        }
    }
}
