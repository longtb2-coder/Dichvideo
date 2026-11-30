package com.longkaka.dichvideo

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

enum class DialogueContentType { SPOKEN_DIALOGUE, ON_SCREEN_TEXT }
enum class SubtitleMode { SMART_HYBRID, BOTTOM_ONLY, ORIGINAL_POSITION }
enum class VoiceMode { SINGLE_NARRATOR, MALE_FEMALE, CHARACTER_VOICE }
enum class SubtitlePlacement { BOTTOM, ORIGINAL_BOX }
enum class TtsTimingAction { KEEP_NORMAL, ADJUST_SPEED, REWRITE_TRANSLATION }

data class NormalizedTextBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun isValid(): Boolean = left.isFinite() && top.isFinite() && right.isFinite() &&
        bottom.isFinite() && left >= 0f && top >= 0f && right <= 1f && bottom <= 1f &&
        right > left && bottom > top
}

data class TimedTextBox(
    val timeMs: Long,
    val box: NormalizedTextBox
) {
    fun isValid(): Boolean = timeMs >= 0L && box.isValid()
}

data class TimedDialogueSegment(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val sourceText: String,
    val translatedText: String,
    val speakerId: String? = null,
    val contentType: DialogueContentType = DialogueContentType.SPOKEN_DIALOGUE,
    val sourceBox: NormalizedTextBox? = null,
    val sourceBoxSamples: List<TimedTextBox> = emptyList()
) {
    fun isUsable(): Boolean = id.isNotBlank() && startMs >= 0L && endMs > startMs &&
        translatedText.isNotBlank()
}

data class SubtitleCue(
    val segmentId: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val placement: SubtitlePlacement,
    val sourceBox: NormalizedTextBox?,
    val sourceBoxSamples: List<TimedTextBox> = emptyList()
) {
    /** Interpolate the OCR box at the actual video presentation timestamp. */
    fun boxAt(timeMs: Long): NormalizedTextBox? {
        val samples = sourceBoxSamples.filter { it.isValid() }.sortedBy { it.timeMs }
        if (samples.isEmpty()) return sourceBox?.takeIf { it.isValid() }
        val before = samples.lastOrNull { it.timeMs <= timeMs }
        val after = samples.firstOrNull { it.timeMs >= timeMs }
        if (before == null) return after?.box
        if (after == null || before.timeMs == after.timeMs) return before.box
        val t = ((timeMs - before.timeMs).toDouble() /
            (after.timeMs - before.timeMs).toDouble()).coerceIn(0.0, 1.0).toFloat()
        return NormalizedTextBox(
            before.box.left + (after.box.left - before.box.left) * t,
            before.box.top + (after.box.top - before.box.top) * t,
            before.box.right + (after.box.right - before.box.right) * t,
            before.box.bottom + (after.box.bottom - before.box.bottom) * t
        ).takeIf { it.isValid() }
    }
}

object DialogueTimelineCodec {
    const val SCHEMA_VERSION = 1

    fun toJson(segments: List<TimedDialogueSegment>): JSONObject {
        val items = JSONArray()
        segments.filter { it.isUsable() }.sortedBy { it.startMs }.forEach { segment ->
            val item = JSONObject()
                .put("id", segment.id)
                .put("startMs", segment.startMs)
                .put("endMs", segment.endMs)
                .put("sourceText", segment.sourceText)
                .put("translatedText", segment.translatedText)
                .put("contentType", segment.contentType.name)
            segment.speakerId?.takeIf { it.isNotBlank() }?.let { item.put("speakerId", it) }
            segment.sourceBox?.takeIf { it.isValid() }?.let { box ->
                item.put("sourceBox", JSONObject()
                    .put("left", box.left.toDouble()).put("top", box.top.toDouble())
                    .put("right", box.right.toDouble()).put("bottom", box.bottom.toDouble()))
            }
            if (segment.sourceBoxSamples.isNotEmpty()) {
                val samples = JSONArray()
                segment.sourceBoxSamples.filter { it.isValid() }.sortedBy { it.timeMs }.forEach { sample ->
                    samples.put(JSONObject().put("timeMs", sample.timeMs).put("box", JSONObject()
                        .put("left", sample.box.left.toDouble()).put("top", sample.box.top.toDouble())
                        .put("right", sample.box.right.toDouble()).put("bottom", sample.box.bottom.toDouble())))
                }
                item.put("sourceBoxSamples", samples)
            }
            items.put(item)
        }
        return JSONObject().put("schemaVersion", SCHEMA_VERSION).put("segments", items)
    }

    fun fromJson(root: JSONObject): List<TimedDialogueSegment> {
        val items = root.optJSONArray("segments") ?: return emptyList()
        return (0 until items.length()).mapNotNull segmentLoop@{ index ->
            val item = items.optJSONObject(index) ?: return@segmentLoop null
            val type = runCatching {
                DialogueContentType.valueOf(item.optString("contentType"))
            }.getOrDefault(DialogueContentType.SPOKEN_DIALOGUE)
            val boxJson = item.optJSONObject("sourceBox")
            val box = boxJson?.let {
                NormalizedTextBox(
                    it.optDouble("left", Double.NaN).toFloat(),
                    it.optDouble("top", Double.NaN).toFloat(),
                    it.optDouble("right", Double.NaN).toFloat(),
                    it.optDouble("bottom", Double.NaN).toFloat()
                )
            }?.takeIf { it.isValid() }
            val timedBoxes = item.optJSONArray("sourceBoxSamples")?.let { array ->
                (0 until array.length()).mapNotNull sampleLoop@{ sampleIndex ->
                    val sample = array.optJSONObject(sampleIndex) ?: return@sampleLoop null
                    val b = sample.optJSONObject("box") ?: return@sampleLoop null
                    val timedBox = TimedTextBox(sample.optLong("timeMs", -1L), NormalizedTextBox(
                        b.optDouble("left", Double.NaN).toFloat(),
                        b.optDouble("top", Double.NaN).toFloat(),
                        b.optDouble("right", Double.NaN).toFloat(),
                        b.optDouble("bottom", Double.NaN).toFloat()
                    ))
                    timedBox.takeIf { it.isValid() }
                }.sortedBy { it.timeMs }
            } ?: emptyList()
            TimedDialogueSegment(
                id = item.optString("id"),
                startMs = item.optLong("startMs", -1L),
                endMs = item.optLong("endMs", -1L),
                sourceText = item.optString("sourceText"),
                translatedText = item.optString("translatedText"),
                speakerId = item.optString("speakerId").takeIf { it.isNotBlank() },
                contentType = type,
                sourceBox = box,
                sourceBoxSamples = timedBoxes
            ).takeIf { it.isUsable() }
        }.sortedBy { it.startMs }
    }
}

/** Plans timing/placement from measured speech durations; it does not invent ASR or TTS timestamps. */
object DialogueTimelinePlanner {
    fun buildSubtitleCues(
        segments: List<TimedDialogueSegment>,
        mode: SubtitleMode
    ): List<SubtitleCue> = segments.filter { it.isUsable() }.sortedBy { it.startMs }.map { segment ->
        val hasBox = segment.sourceBox?.isValid() == true
        val placement = when (mode) {
            SubtitleMode.BOTTOM_ONLY -> SubtitlePlacement.BOTTOM
            SubtitleMode.ORIGINAL_POSITION -> if (hasBox) SubtitlePlacement.ORIGINAL_BOX else SubtitlePlacement.BOTTOM
            SubtitleMode.SMART_HYBRID -> if (segment.contentType == DialogueContentType.ON_SCREEN_TEXT && hasBox)
                SubtitlePlacement.ORIGINAL_BOX else SubtitlePlacement.BOTTOM
        }
        SubtitleCue(segment.id, segment.startMs, segment.endMs, segment.translatedText, placement,
            segment.sourceBox?.takeIf { placement == SubtitlePlacement.ORIGINAL_BOX && it.isValid() },
            segment.sourceBoxSamples.filter { it.isValid() }.takeIf { placement == SubtitlePlacement.ORIGINAL_BOX }.orEmpty())
    }

    fun decideTtsTiming(slotDurationMs: Long, generatedAudioDurationMs: Long): TtsTimingAction {
        if (slotDurationMs <= 0L || generatedAudioDurationMs <= 0L) return TtsTimingAction.REWRITE_TRANSLATION
        val ratio = generatedAudioDurationMs.toDouble() / slotDurationMs.toDouble()
        return when {
            ratio <= 1.0 -> TtsTimingAction.KEEP_NORMAL
            ratio <= 1.15 -> TtsTimingAction.ADJUST_SPEED
            else -> TtsTimingAction.REWRITE_TRANSLATION
        }
    }

    fun recommendedSpeed(slotDurationMs: Long, generatedAudioDurationMs: Long): Float {
        if (slotDurationMs <= 0L || generatedAudioDurationMs <= 0L) return 1.0f
        return (generatedAudioDurationMs.toDouble() / slotDurationMs.toDouble())
            .coerceIn(1.0, 1.15).toFloat()
    }

    fun durationMs(startMs: Long, endMs: Long): Long = max(0L, endMs - startMs)
}

/** Merges translated speech and on-screen OCR cues without generating TTS for OCR text. */
object DialogueTimelineMerger {
    fun merge(
        spoken: List<TimedDialogueSegment>,
        onScreen: List<TimedDialogueSegment>
    ): List<TimedDialogueSegment> = (spoken + onScreen)
        .filter { it.isUsable() }
        .distinctBy { it.id }
        .sortedWith(compareBy<TimedDialogueSegment> { it.startMs }.thenBy { it.endMs }.thenBy { it.id })
}
