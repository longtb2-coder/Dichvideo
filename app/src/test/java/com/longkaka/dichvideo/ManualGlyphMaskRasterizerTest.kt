package com.longkaka.dichvideo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualGlyphMaskRasterizerTest {
    @Test
    fun paintsOnlyInsideTheReviewedOcrWindow() {
        val mask = ManualGlyphMaskRasterizer.apply(
            width = 100,
            height = 100,
            baseMask = BooleanArray(10_000),
            strokes = listOf(ManualGlyphMaskRasterizer.Stroke(
                erase = false,
                width = 0.04f,
                points = listOf(
                    ManualGlyphMaskRasterizer.Point(0.15f, 0.20f),
                    ManualGlyphMaskRasterizer.Point(0.25f, 0.20f)
                )
            )),
            glyphBoxes = listOf(TextGlyphBox(10, 10, 30, 30))
        )
        assertTrue(mask[20 * 100 + 20])
        assertFalse(mask[20 * 100 + 5])
        assertFalse(mask[50 * 100 + 20])
    }

    @Test
    fun eraseStrokeClearsEarlierMaskPixels() {
        val mask = ManualGlyphMaskRasterizer.apply(
            width = 100,
            height = 100,
            baseMask = BooleanArray(10_000),
            strokes = listOf(
                ManualGlyphMaskRasterizer.Stroke(false, 0.04f,
                    listOf(ManualGlyphMaskRasterizer.Point(0.15f, 0.20f), ManualGlyphMaskRasterizer.Point(0.25f, 0.20f))),
                ManualGlyphMaskRasterizer.Stroke(true, 0.04f,
                    listOf(ManualGlyphMaskRasterizer.Point(0.20f, 0.20f)))
            ),
            glyphBoxes = listOf(TextGlyphBox(10, 10, 30, 30))
        )
        assertFalse(mask[20 * 100 + 20])
        assertTrue(mask[20 * 100 + 15])
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBrushOutsideOcrWindowWhenNoMaskRemains() {
        ManualGlyphMaskRasterizer.apply(
            100, 100, BooleanArray(10_000),
            listOf(ManualGlyphMaskRasterizer.Stroke(false, 0.02f,
                listOf(ManualGlyphMaskRasterizer.Point(0.80f, 0.80f)))),
            listOf(TextGlyphBox(10, 10, 30, 30))
        )
    }
}
