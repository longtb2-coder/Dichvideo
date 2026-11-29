package com.longkaka.dichvideo

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewedTextTrackApplierTest {
    private fun track(id: Int): TextRegionTracker.Track {
        val sample = TextRegionTracker.Sample(
            100L, "字幕", 10, 10, 30, 20, 100, 100,
            listOf(TextGlyphBox(12, 12, 15, 18))
        )
        return TextRegionTracker.Track(id, 100L, 900L, "字幕", listOf(sample))
    }

    @Test
    fun rejectedTrackIsNeverPassedToRemoval() {
        val review = JSONObject().put("tracks", JSONArray().put(
            JSONObject().put("trackId", 1).put("approved", false)
        ))
        assertTrue(ReviewedTextTrackApplier.apply(listOf(track(1)), review).isEmpty())
    }

    @Test
    fun approvedTrackUsesReviewedTimeAndNormalizedKeyframes() {
        val keyframes = JSONArray()
            .put(JSONObject().put("timeMs", 200).put("left", 0.2).put("top", 0.3)
                .put("right", 0.5).put("bottom", 0.4))
            .put(JSONObject().put("timeMs", 800).put("left", 0.3).put("top", 0.4)
                .put("right", 0.6).put("bottom", 0.5))
        val decision = JSONObject()
            .put("trackId", 1).put("approved", true)
            .put("startMs", 200).put("endMs", 800)
            .put("temporalBoxTrack", JSONObject().put("keyframes", keyframes))
        val result = ReviewedTextTrackApplier.apply(
            listOf(track(1), track(2)),
            JSONObject().put("tracks", JSONArray().put(decision))
        )

        assertEquals(1, result.size)
        assertEquals(200L, result.single().firstSeenMs)
        assertEquals(800L, result.single().lastSeenMs)
        assertEquals(20, result.single().samples.first().left)
        assertEquals(30, result.single().samples.first().top)
        assertEquals(30, result.single().samples.last().left)
        assertEquals(40, result.single().samples.last().top)
        assertEquals(50, result.single().samples.last().bottom)
        assertEquals(2, result.single().samples.size)
    }

    @Test
    fun invalidReviewedBoxesAreIgnoredRatherThanExpanded() {
        val decision = JSONObject()
            .put("trackId", 1).put("approved", true)
            .put("startMs", 200).put("endMs", 800)
            .put("temporalBoxTrack", JSONObject().put("keyframes", JSONArray().put(
                JSONObject().put("timeMs", 200).put("left", -0.1).put("top", 0.1)
                    .put("right", 1.2).put("bottom", 0.9)
            )))
        val result = ReviewedTextTrackApplier.apply(
            listOf(track(1)),
            JSONObject().put("tracks", JSONArray().put(decision))
        )
        assertTrue(result.isEmpty())
    }
}
