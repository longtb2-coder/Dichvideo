package com.longkaka.dichvideo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechSentenceSegmenterTest {
    @Test
    fun groupsChineseTokensAtPunctuationAndPreservesWindowOffset() {
        val transcript = SenseVoiceTranscript(
            text = "你好。再见！",
            language = "zh",
            emotion = "NEUTRAL",
            event = "",
            tokens = listOf(
                RecognizedSpeechToken("你", 100),
                RecognizedSpeechToken("好", 180),
                RecognizedSpeechToken("。", 260),
                RecognizedSpeechToken("再", 900),
                RecognizedSpeechToken("见", 980),
                RecognizedSpeechToken("！", 1060)
            )
        )

        val sentences = SpeechSentenceSegmenter.split(transcript, 12_000)

        assertEquals(2, sentences.size)
        assertEquals("你好。", sentences[0].text)
        assertEquals(12_100L, sentences[0].startMs)
        assertTrue(sentences[0].endMs > sentences[0].startMs)
        assertEquals("再见！", sentences[1].text)
        assertEquals(12_900L, sentences[1].startMs)
    }

    @Test
    fun splitsLongSpeechEvenWithoutPunctuation() {
        val tokens = (0 until 65).map {
            RecognizedSpeechToken("中", it * 100L)
        }
        val transcript = SenseVoiceTranscript(
            text = "中".repeat(65), language = "zh", emotion = "", event = "", tokens = tokens
        )

        val sentences = SpeechSentenceSegmenter.split(transcript)

        assertEquals(2, sentences.size)
        assertEquals(listOf(60, 5), sentences.map { it.text.length })
        assertEquals(65, sentences.sumOf { it.text.length })
    }
}
