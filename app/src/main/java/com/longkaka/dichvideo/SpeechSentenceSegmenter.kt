package com.longkaka.dichvideo

import java.util.UUID

data class RawSpeechSentence(val id: String, val startMs: Long, val endMs: Long, val text: String)

/** Converts SenseVoice token timestamps into readable sentence-sized cues. */
object SpeechSentenceSegmenter {
    private val sentenceEnd = Regex("[。！？!?；;]")
    private const val MAX_SENTENCE_CHARS = 30
    private const val MAX_SILENCE_GAP_MS = 850L
    private const val TAIL_MS = 420L

    fun split(transcript: SenseVoiceTranscript, windowOffsetMs: Long = 0L): List<RawSpeechSentence> {
        val tokens = transcript.tokens
        if (tokens.isEmpty()) {
            val text = transcript.text.trim()
            return if (text.isEmpty()) emptyList() else listOf(
                RawSpeechSentence(UUID.randomUUID().toString(), windowOffsetMs,
                    windowOffsetMs + 2500L, text)
            )
        }
        val result = mutableListOf<RawSpeechSentence>()
        val current = StringBuilder()
        var sentenceStart = -1L
        var lastTokenTime = -1L
        var lastEnd = -1L

        fun flush() {
            val text = current.toString().trim()
            if (text.isNotEmpty() && sentenceStart >= 0L) {
                val end = maxOf(sentenceStart + 250L, lastEnd + TAIL_MS)
                result += RawSpeechSentence(UUID.randomUUID().toString(),
                    windowOffsetMs + sentenceStart, windowOffsetMs + end, text)
            }
            current.setLength(0)
            sentenceStart = -1L
            lastTokenTime = -1L
            lastEnd = -1L
        }

        tokens.forEachIndexed { index, token ->
            val value = token.text
            if (value.isBlank()) return@forEachIndexed
            val time = token.startMs.coerceAtLeast(0L)
            val nextTime = tokens.getOrNull(index + 1)?.startMs
            if (current.isNotEmpty() && (time - lastTokenTime > MAX_SILENCE_GAP_MS ||
                    current.length >= MAX_SENTENCE_CHARS)) flush()
            if (sentenceStart < 0L) sentenceStart = time
            current.append(value)
            lastTokenTime = time
            lastEnd = nextTime?.takeIf { it > time }?.minus(1L) ?: time
            if (sentenceEnd.containsMatchIn(value)) flush()
        }
        flush()
        return result
    }
}
