package com.longkaka.dichvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueTimelineTest {
    private val dialogue = TimedDialogueSegment(
        id = "d1", startMs = 1000, endMs = 2400,
        sourceText = "你好", translatedText = "Xin chào",
        contentType = DialogueContentType.SPOKEN_DIALOGUE
    )
    private val sign = TimedDialogueSegment(
        id = "s1", startMs = 2500, endMs = 4000,
        sourceText = "出口", translatedText = "Lối ra",
        contentType = DialogueContentType.ON_SCREEN_TEXT,
        sourceBox = NormalizedTextBox(0.2f, 0.1f, 0.5f, 0.2f)
    )

    @Test fun smartHybridPutsDialogueAtBottomAndSignAtOriginalBox() {
        val cues = DialogueTimelinePlanner.buildSubtitleCues(listOf(sign, dialogue), SubtitleMode.SMART_HYBRID)
        assertEquals(SubtitlePlacement.BOTTOM, cues[0].placement)
        assertEquals(SubtitlePlacement.ORIGINAL_BOX, cues[1].placement)
        assertEquals(sign.sourceBox, cues[1].sourceBox)
    }

    @Test fun invalidSourceBoxFallsBackToBottom() {
        val bad = sign.copy(sourceBox = NormalizedTextBox(0.8f, 0.1f, 0.2f, 0.2f))
        val cue = DialogueTimelinePlanner.buildSubtitleCues(listOf(bad), SubtitleMode.ORIGINAL_POSITION).single()
        assertEquals(SubtitlePlacement.BOTTOM, cue.placement)
        assertNull(cue.sourceBox)
    }

    @Test fun timelineJsonRoundTripsAndRejectsInvalidSegments() {
        val root = DialogueTimelineCodec.toJson(listOf(dialogue, sign, dialogue.copy(endMs = 500)))
        val decoded = DialogueTimelineCodec.fromJson(root)
        assertEquals(2, decoded.size)
        assertEquals("d1", decoded[0].id)
        assertEquals(sign.sourceBox, decoded[1].sourceBox)
        assertTrue(decoded.all { it.isUsable() })
    }


    @Test fun mergerKeepsSpeechAndOnScreenCuesChronological() {
        val merged = DialogueTimelineMerger.merge(listOf(dialogue), listOf(sign))
        assertEquals(listOf("d1", "s1"), merged.map { it.id })
        assertEquals(DialogueContentType.SPOKEN_DIALOGUE, merged[0].contentType)
        assertEquals(DialogueContentType.ON_SCREEN_TEXT, merged[1].contentType)
    }

    @Test fun mergerDropsInvalidAndDuplicateIds() {
        val duplicate = dialogue.copy(translatedText = "Bản trùng")
        val invalid = sign.copy(endMs = sign.startMs)
        val merged = DialogueTimelineMerger.merge(listOf(dialogue, invalid), listOf(duplicate))
        assertEquals(1, merged.size)
        assertEquals("Xin chào", merged.single().translatedText)
    }

    @Test fun timingUsesMeasuredTtsDurationAndAvoidsExtremeSpeed() {
        assertEquals(TtsTimingAction.KEEP_NORMAL, DialogueTimelinePlanner.decideTtsTiming(2000, 1800))
        assertEquals(TtsTimingAction.ADJUST_SPEED, DialogueTimelinePlanner.decideTtsTiming(2000, 2200))
        assertEquals(TtsTimingAction.REWRITE_TRANSLATION, DialogueTimelinePlanner.decideTtsTiming(2000, 2600))
        assertEquals(1.15f, DialogueTimelinePlanner.recommendedSpeed(1000, 3000), 0.001f)
    }
}
