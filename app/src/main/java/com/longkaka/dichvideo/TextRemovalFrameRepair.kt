package com.longkaka.dichvideo

import android.graphics.Bitmap

/**
 * Joins OCR element boxes, conservative pixel matte extraction and LaMa inference
 * for one frame. This is the testable frame-level stage used before video encoding.
 */
class TextRemovalFrameRepair(private val engine: LaMaInpaintingEngine) {
    data class Result(
        val bitmap: Bitmap,
        val maskCoverage: Float,
        val maskedPixels: Int,
        val changedPixels: Int
    )

    fun repair(frame: Bitmap, glyphBoxes: List<TextGlyphBox>): Result {
        require(glyphBoxes.isNotEmpty()) {
            "Khung hình không có khung ký tự OCR; không tự mở rộng thành vùng chữ nhật."
        }
        val pixels = IntArray(frame.width * frame.height)
        frame.getPixels(pixels, 0, frame.width, 0, 0, frame.width, frame.height)
        val maskData = GlyphPixelMaskBuilder.build(frame.width, frame.height, pixels, glyphBoxes)
        val maskBitmap = GlyphPixelMaskBuilder.toBitmap(frame.width, frame.height, maskData)
        try {
            val repaired = engine.inpaint(frame, maskBitmap)
            var changed = 0
            val repairedPixels = IntArray(frame.width * frame.height)
            repaired.getPixels(repairedPixels, 0, frame.width, 0, 0, frame.width, frame.height)
            for (index in pixels.indices) {
                if (maskData.mask[index]) {
                    if (pixels[index] != repairedPixels[index]) changed++
                } else {
                    check(pixels[index] == repairedPixels[index]) {
                        "Bộ phục hồi đã làm thay đổi pixel ngoài mặt nạ."
                    }
                }
            }
            if (changed == 0) {
                repaired.recycle()
                error("LaMa không tạo ra thay đổi ở vùng mặt nạ; không chấp nhận kết quả giả.")
            }
            return Result(repaired, maskData.coverage, maskData.selectedPixels, changed)
        } finally {
            maskBitmap.recycle()
        }
    }
}
