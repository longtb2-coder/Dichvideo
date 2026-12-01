package com.longkaka.dichvideo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlyphPixelMaskBuilderTest {
    @Test
    fun selectsContrastingGlyphPixelsInsteadOfWholeOcrRectangle() {
        val width = 40
        val height = 30
        val pixels = IntArray(width * height) { 0xFF202020.toInt() }
        // A narrow white vertical glyph stroke inside a much larger OCR element box.
        for (y in 10..19) for (x in 18..20) pixels[y * width + x] = 0xFFFFFFFF.toInt()

        val result = GlyphPixelMaskBuilder.build(
            width, height, pixels, listOf(TextGlyphBox(12, 7, 27, 23))
        )

        assertTrue(result.selectedPixels > 0)
        assertTrue(result.selectedPixels < 150)
        assertTrue(result.mask[14 * width + 19])
        // One-pixel dilation preserves anti-aliased glyph edges, but does not
        // expand across the whole OCR element rectangle.
        assertTrue(result.mask[10 * width + 17])
        assertFalse(result.mask[10 * width + 16])
        assertFalse(result.mask[8 * width + 13])
    }

    @Test
    fun detectsDarkGlyphOnLightBackground() {
        val width = 32
        val height = 24
        val pixels = IntArray(width * height) { 0xFFF0F0F0.toInt() }
        for (y in 7..16) for (x in 14..16) pixels[y * width + x] = 0xFF101010.toInt()

        val result = GlyphPixelMaskBuilder.build(
            width, height, pixels, listOf(TextGlyphBox(10, 4, 21, 20))
        )

        assertTrue(result.mask[12 * width + 15])
        assertTrue(result.coverage < 0.25f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyMaskInsteadOfInventingARepair() {
        val pixels = IntArray(100) { 0xFF777777.toInt() }
        GlyphPixelMaskBuilder.build(10, 10, pixels, listOf(TextGlyphBox(2, 2, 8, 8)))
    }
}
