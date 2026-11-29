package com.longkaka.dichvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TemporalRepairConsistencyTest {
    @Test
    fun blendsOnlyStablePixelsInsideOverlappingMasks() {
        val source = IntArray(4) { 0xFF404040.toInt() }
        val current = IntArray(4) { 0xFF808080.toInt() }
        val previous = IntArray(4) { 0xFF606060.toInt() }
        val mask = booleanArrayOf(true, true, false, true)
        val previousMask = booleanArrayOf(true, false, true, true)

        val result = TemporalRepairConsistency.stabilize(
            2, 2, source, current, mask, source, previous, previousMask
        )

        assertFalse(result.sceneCut)
        assertEquals(2, result.blendedPixels)
        assertEquals(0xFF787878.toInt(), result.pixels[0])
        assertEquals(current[1], result.pixels[1])
        assertEquals(current[2], result.pixels[2])
    }

    @Test
    fun doesNotCarryRepairedPixelsAcrossSceneCut() {
        val first = IntArray(16) { 0xFF101010.toInt() }
        val second = IntArray(16) { 0xFFE0E0E0.toInt() }
        val current = IntArray(16) { 0xFF808080.toInt() }
        val previous = IntArray(16) { 0xFF202020.toInt() }
        val mask = BooleanArray(16) { true }

        val result = TemporalRepairConsistency.stabilize(
            4, 4, second, current, mask, first, previous, mask
        )

        assertTrue(result.sceneCut)
        assertEquals(0, result.blendedPixels)
        assertTrue(result.pixels.contentEquals(current))
    }

    @Test
    fun detectsColorSceneCutEvenWhenLuminanceIsSimilar() {
        val redScene = IntArray(64) { 0xFFB02020.toInt() }
        val blueScene = IntArray(64) { 0xFF2020B0.toInt() }
        val current = IntArray(64) { 0xFF808080.toInt() }
        val repairedBefore = IntArray(64) { 0xFF606060.toInt() }
        val mask = BooleanArray(64) { true }

        val result = TemporalRepairConsistency.stabilize(
            8, 8, blueScene, current, mask, redScene, repairedBefore, mask
        )

        assertTrue(result.sceneCut)
        assertEquals(0, result.blendedPixels)
        assertTrue(result.pixels.contentEquals(current))
    }

    @Test
    fun rejectsTemporalBlendWhenTheBackgroundMovesAtThatPixel() {
        val previousSource = IntArray(16) { 0xFF303030.toInt() }
        val currentSource = IntArray(16) { 0xFF505050.toInt() }
        val current = IntArray(16) { 0xFF909090.toInt() }
        val previous = IntArray(16) { 0xFF707070.toInt() }
        val mask = BooleanArray(16) { true }

        val result = TemporalRepairConsistency.stabilize(
            4, 4, currentSource, current, mask, previousSource, previous, mask
        )

        assertEquals(0, result.blendedPixels)
        assertTrue(result.pixels.contentEquals(current))
    }

    @Test
    fun compensatesSmallBackgroundMotionWhenMatchingPreviousRepair() {
        val width = 64
        val height = 48
        val previousSource = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val red = (x * 37 + y * 17 + x * y * 3) and 0xFF
            val green = (x * 13 + y * 29 + x * y * 5) and 0xFF
            val blue = (x * 19 + y * 7 + x * y * 11) and 0xFF
            (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }
        val currentSource = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            previousSource[y * width + (x - 2).coerceAtLeast(0)]
        }
        val currentMask = BooleanArray(width * height)
        val previousMask = BooleanArray(width * height)
        for (y in 20..27) {
            for (x in 24..29) currentMask[y * width + x] = true
            for (x in 22..27) previousMask[y * width + x] = true
        }
        val currentRepair = IntArray(width * height) { 0xFF404040.toInt() }
        val previousRepair = IntArray(width * height) { 0xFF808080.toInt() }

        val result = TemporalRepairConsistency.stabilize(
            width, height, currentSource, currentRepair, currentMask,
            previousSource, previousRepair, previousMask
        )

        assertFalse(result.sceneCut)
        assertTrue(result.blendedPixels > 0)
        assertEquals(0xFF505050.toInt(), result.pixels[22 * width + 26])
    }

}
