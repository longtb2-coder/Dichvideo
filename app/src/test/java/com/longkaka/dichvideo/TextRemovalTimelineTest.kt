package com.longkaka.dichvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextRemovalTimelineTest {
    @Test
    fun interpolatesGlyphBoxesBetweenMatchingObservations() {
        val track = TextRegionTracker.Track(
            id = 7, firstSeenMs = 0, lastSeenMs = 1000, text = "中文",
            samples = listOf(
                sample(0, 100, 100, "中文", TextGlyphBox(10, 20, 20, 30)),
                sample(1000, 100, 100, "中文", TextGlyphBox(30, 40, 40, 50))
            )
        )

        val result = TextRemovalTimeline.at(listOf(track), 500, 200, 200)

        assertEquals(1, result.interpolatedTracks)
        assertEquals(listOf(7), result.activeTrackIds)
        assertEquals(TextGlyphBox(40, 60, 60, 80), result.boxes.single())
    }

    @Test
    fun doesNotInterpolateAcrossLongGapsOrDifferentText() {
        val longGap = TextRegionTracker.Track(
            1, 0, 3000, "中文",
            listOf(sample(0, 100, 100, "中文", TextGlyphBox(10, 10, 20, 20)),
                sample(3000, 100, 100, "中文", TextGlyphBox(20, 20, 30, 30)))
        )
        val changedText = TextRegionTracker.Track(
            2, 0, 1000, "字幕",
            listOf(sample(0, 100, 100, "字幕", TextGlyphBox(10, 10, 20, 20)),
                sample(1000, 100, 100, "新的", TextGlyphBox(20, 20, 30, 30)))
        )

        assertTrue(TextRemovalTimeline.at(listOf(longGap, changedText), 500, 100, 100).boxes.isEmpty())
    }

    private fun sample(time: Long, width: Int, height: Int, text: String, box: TextGlyphBox) =
        TextRegionTracker.Sample(time, text, box.left, box.top, box.right, box.bottom,
            width, height, listOf(box))
}
