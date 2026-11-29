package com.longkaka.dichvideo

import kotlin.math.max
import kotlin.math.min

/**
 * Rasterizes strokes drawn in the review screen into a frame-sized pixel mask.
 * Strokes are normalized to the source frame; erase strokes clear earlier
 * manual/automatic mask pixels. The result is clipped to the OCR glyph windows
 * so an accidental stroke cannot affect unrelated parts of the frame.
 */
object ManualGlyphMaskRasterizer {
    data class Point(val x: Float, val y: Float)
    data class Stroke(val erase: Boolean, val width: Float, val points: List<Point>)

    fun apply(
        width: Int,
        height: Int,
        baseMask: BooleanArray,
        strokes: List<Stroke>,
        glyphBoxes: List<TextGlyphBox>,
        maxCoverage: Float = 0.25f
    ): BooleanArray {
        require(width > 0 && height > 0 && baseMask.size == width * height)
        if (strokes.isEmpty()) return baseMask.copyOf()
        val clipBoxes = glyphBoxes.mapNotNull { it.clipped(width, height) }.map { box ->
            TextGlyphBox(
                (box.left - CLIP_MARGIN).coerceAtLeast(0),
                (box.top - CLIP_MARGIN).coerceAtLeast(0),
                (box.right + CLIP_MARGIN).coerceAtMost(width),
                (box.bottom + CLIP_MARGIN).coerceAtMost(height)
            )
        }
        require(clipBoxes.isNotEmpty()) { "Không có vùng OCR để giới hạn nét cọ." }
        val result = baseMask.copyOf()
        strokes.forEach { stroke ->
            if (stroke.points.isEmpty()) return@forEach
            val radius = (stroke.width.coerceIn(0.001f, 0.15f) * width / 2f).coerceAtLeast(0.5f)
            val points = stroke.points.map {
                Point(it.x.coerceIn(0f, 1f) * width, it.y.coerceIn(0f, 1f) * height)
            }
            val segments = if (points.size == 1) listOf(points[0] to points[0])
                else points.zip(points.drop(1))
            segments.forEach { (a, b) ->
                val left = (min(a.x, b.x) - radius).toInt().coerceAtLeast(0)
                val right = (max(a.x, b.x) + radius).toInt().coerceAtMost(width - 1)
                val top = (min(a.y, b.y) - radius).toInt().coerceAtLeast(0)
                val bottom = (max(a.y, b.y) + radius).toInt().coerceAtMost(height - 1)
                val radiusSquared = radius * radius
                for (y in top..bottom) for (x in left..right) {
                    if (clipBoxes.none { x >= it.left && x < it.right && y >= it.top && y < it.bottom }) continue
                    if (distanceSquared(x + 0.5f, y + 0.5f, a, b) <= radiusSquared) {
                        result[y * width + x] = !stroke.erase
                    }
                }
            }
        }
        val count = result.count { it }
        require(count > 0) { "Mặt nạ sau khi áp dụng nét cọ đang trống." }
        require(count.toFloat() / result.size <= maxCoverage) {
            "Mặt nạ chiếm quá nhiều khung hình; hãy thu hẹp nét cọ."
        }
        return result
    }

    private fun distanceSquared(x: Float, y: Float, a: Point, b: Point): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= 0.0001f) {
            val px = x - a.x
            val py = y - a.y
            return px * px + py * py
        }
        val t = (((x - a.x) * dx + (y - a.y) * dy) / lengthSquared).coerceIn(0f, 1f)
        val px = x - (a.x + t * dx)
        val py = y - (a.y + t * dy)
        return px * px + py * py
    }

    private const val CLIP_MARGIN = 2
}
