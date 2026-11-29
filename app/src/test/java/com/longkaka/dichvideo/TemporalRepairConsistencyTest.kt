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

}
