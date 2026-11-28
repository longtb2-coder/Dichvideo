package com.longkaka.dichvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewedBoxTimelineTest {
    private val fallback = ReviewedBoxTimeline.Box(0.1, 0.2, 0.3, 0.4)

    @Test fun sortsSamplesAndAddsReviewedTimeEndpoints() {
        val result = ReviewedBoxTimeline.build(
            listOf(
                ReviewedBoxTimeline.Keyframe(2000, ReviewedBoxTimeline.Box(0.2, 0.2, 0.4, 0.4)),
                ReviewedBoxTimeline.Keyframe(1000, ReviewedBoxTimeline.Box(0.1, 0.1, 0.3, 0.3))
            ), 500, 2500, fallback
        )
        assertEquals(listOf(500L, 1000L, 2000L, 2500L), result.map { it.timeMs })
        assertEquals(0.1, result.first().box.left, 0.00001)
        assertEquals(0.2, result.last().box.left, 0.00001)
    }

    @Test fun clampsCoordinatesAndDropsInvalidBoxes() {
        val result = ReviewedBoxTimeline.build(
            listOf(
                ReviewedBoxTimeline.Keyframe(1000, ReviewedBoxTimeline.Box(-0.2, 0.1, 1.2, 0.8)),
                ReviewedBoxTimeline.Keyframe(1500, ReviewedBoxTimeline.Box(0.8, 0.2, 0.2, 0.5))
            ), 1000, 2000, fallback
        )
        assertEquals(0.0, result.first().box.left, 0.00001)
        assertEquals(1.0, result.first().box.right, 0.00001)
        assertTrue(result.all { it.box.left < it.box.right && it.box.top < it.box.bottom })
    }

    @Test fun dropsBoxesThatCollapseOutsideFrameAfterClamping() {
        val result = ReviewedBoxTimeline.build(
            listOf(
                ReviewedBoxTimeline.Keyframe(1000, ReviewedBoxTimeline.Box(-0.9, 0.1, -0.2, 0.5))
            ), 1000, 2000, fallback
        )
        assertTrue(result.all { it.box.left < it.box.right && it.box.top < it.box.bottom })
        assertEquals(fallback, result.first().box)
    }

    @Test fun rejectsInvalidTimeRange() {
        assertTrue(ReviewedBoxTimeline.build(emptyList(), 10, 10, fallback).isEmpty())
    }
}
