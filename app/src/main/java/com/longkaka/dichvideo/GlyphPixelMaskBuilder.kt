package com.longkaka.dichvideo

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** OCR element bounds used only as search windows, never as solid removal masks. */
data class TextGlyphBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun clipped(width: Int, height: Int): TextGlyphBox? {
        val l = left.coerceIn(0, width)
        val t = top.coerceIn(0, height)
        val r = right.coerceIn(l, width)
        val b = bottom.coerceIn(t, height)
        return if (r > l && b > t) TextGlyphBox(l, t, r, b) else null
    }
}

/**
 * Builds a conservative glyph-pixel matte from OCR element windows.
 * It estimates the local background from a narrow ring and selects only pixels
 * with sufficient color/luminance contrast. It never fills an OCR rectangle.
 */
object GlyphPixelMaskBuilder {
    data class Result(val mask: BooleanArray, val selectedPixels: Int, val coverage: Float)

    fun build(
        width: Int,
        height: Int,
        argbPixels: IntArray,
        boxes: List<TextGlyphBox>,
        contrastThreshold: Int = 34
    ): Result {
        require(width > 0 && height > 0 && argbPixels.size == width * height)
        val mask = BooleanArray(argbPixels.size)
        val validBoxes = boxes.mapNotNull { it.clipped(width, height) }
        require(validBoxes.isNotEmpty()) { "OCR không cung cấp được khung ký tự hợp lệ." }

        var selectedCount = 0
        validBoxes.forEach { box ->
            val ring = sampleBackgroundRing(width, height, argbPixels, box)
            if (ring.isEmpty()) return@forEach
            val bgR = median(ring.map { red(it) })
            val bgG = median(ring.map { green(it) })
            val bgB = median(ring.map { blue(it) })
            val bgLuma = luminance(bgR, bgG, bgB)
            val search = TextGlyphBox(
                max(0, box.left - EDGE_MARGIN),
                max(0, box.top - EDGE_MARGIN),
                min(width, box.right + EDGE_MARGIN),
                min(height, box.bottom + EDGE_MARGIN)
            )
            for (y in search.top until search.bottom) {
                val row = y * width
                for (x in search.left until search.right) {
                    val color = argbPixels[row + x]
                    val r = red(color); val g = green(color); val b = blue(color)
                    val colorDistance = abs(r - bgR) + abs(g - bgG) + abs(b - bgB)
                    val lightDistance = abs(luminance(r, g, b) - bgLuma)
                    if (colorDistance >= contrastThreshold * 2 ||
                        lightDistance >= contrastThreshold) {
                        val index = row + x
                        if (!mask[index]) {
                            mask[index] = true
                            selectedCount++
                        }
                    }
                }
            }
        }

        // Dilate only around OCR element windows. The previous full-frame scan
        // visited every pixel (and its 8 neighbours) for every decoded frame,
        // even when subtitles occupied only a small strip of the image.
        val expanded = mask.copyOf()
        var expandedCount = selectedCount
        validBoxes.forEach { box ->
            val left = max(0, box.left - EDGE_MARGIN - 1)
            val top = max(0, box.top - EDGE_MARGIN - 1)
            val right = min(width, box.right + EDGE_MARGIN + 1)
            val bottom = min(height, box.bottom + EDGE_MARGIN + 1)
            for (y in top until bottom) {
                val row = y * width
                for (x in left until right) {
                    if (!mask[row + x]) continue
                    for (dy in -1..1) for (dx in -1..1) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width || ny !in 0 until height) continue
                        val index = ny * width + nx
                        if (!expanded[index]) {
                            expanded[index] = true
                            expandedCount++
                        }
                    }
                }
            }
        }
        val count = expandedCount
        require(count > 0) { "Không tách được nét chữ khỏi nền; không tạo mặt nạ đoán mò." }
        val coverage = count.toFloat() / (width.toLong() * height.toLong()).toFloat()
        require(count > 0) { "Không tách được nét chữ khỏi nền; không tạo mặt nạ đoán mò." }
        require(coverage <= MAX_FRAME_COVERAGE) {
            "Mặt nạ chiếm quá nhiều khung hình; cần kiểm tra OCR trước khi phục hồi."
        }
        return Result(expanded, count, coverage)
    }

    fun toBitmap(width: Int, height: Int, result: Result): Bitmap {
        require(width > 0 && height > 0 && result.mask.size == width * height)
        val pixels = IntArray(result.mask.size) { index ->
            if (result.mask[index]) Color.WHITE else Color.BLACK
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun sampleBackgroundRing(
        width: Int, height: Int, pixels: IntArray, box: TextGlyphBox
    ): List<Int> {
        val left = max(0, box.left - RING_WIDTH)
        val top = max(0, box.top - RING_WIDTH)
        val right = min(width, box.right + RING_WIDTH)
        val bottom = min(height, box.bottom + RING_WIDTH)
        val samples = ArrayList<Int>()
        for (y in top until bottom) for (x in left until right) {
            if (x >= box.left && x < box.right && y >= box.top && y < box.bottom) continue
            samples += pixels[y * width + x]
        }
        return samples
    }

    private fun median(values: List<Int>): Int {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    private fun red(color: Int) = (color ushr 16) and 0xFF
    private fun green(color: Int) = (color ushr 8) and 0xFF
    private fun blue(color: Int) = color and 0xFF
    private fun luminance(r: Int, g: Int, b: Int) = (r * 299 + g * 587 + b * 114) / 1000

    private const val RING_WIDTH = 4
    private const val EDGE_MARGIN = 1
    private const val MAX_FRAME_COVERAGE = 0.25f
}
