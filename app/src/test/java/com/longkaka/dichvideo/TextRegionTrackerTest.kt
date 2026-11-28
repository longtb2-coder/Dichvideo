package com.longkaka.dichvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TextRegionTrackerTest {
    private fun observation(time: Long, text: String = "中文字幕", x: Int = 100, y: Int = 700, width: Int = 1920) =
        TextRegionTracker.Observation(
            timeMs = time,
            text = text,
            left = x,
            top = y,
            right = x + 300,
            bottom = y + 70,
            frameWidth = width,
            frameHeight = 1080
        )

    @Test
    fun sameTextAndNearbyBoxAreGroupedAcrossFrames() {
        val tracks = TextRegionTracker.group(
            listOf(observation(0), observation(900), observation(1800, x = 112))
        )
        assertEquals(1, tracks.size)
        assertEquals(3, tracks.first().samples.size)
        assertEquals(0L, tracks.first().firstSeenMs)
        assertEquals(1800L, tracks.first().lastSeenMs)
    }

    @Test
    fun distantTextBoxesRemainSeparateTracks() {
        val tracks = TextRegionTracker.group(
            listOf(observation(0, x = 100), observation(900, x = 1500))
        )
        assertEquals(2, tracks.size)
        assertNotEquals(tracks[0].id, tracks[1].id)
    }

    @Test
    fun repeatedIdenticalTextInSameFrameIsNotCollapsed() {
        val tracks = TextRegionTracker.group(
            listOf(observation(0, x = 100), observation(0, x = 1200))
        )
        assertEquals(2, tracks.size)
    }

    @Test
    fun longGapStartsANewTrack() {
        val tracks = TextRegionTracker.group(
            listOf(observation(0), observation(5000)),
            maxGapMs = 2000
        )
        assertEquals(2, tracks.size)
    }

    @Test
    fun matchingUsesNormalizedCoordinatesAcrossResolutions() {
        val tracks = TextRegionTracker.group(
            listOf(observation(0, x = 100, width = 1920), observation(900, x = 50, width = 960))
        )
        assertEquals(1, tracks.size)
    }
}
