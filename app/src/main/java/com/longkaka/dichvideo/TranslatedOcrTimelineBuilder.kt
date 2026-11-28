package com.longkaka.dichvideo

import android.content.Context
import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Converts translated on-screen OCR tracks into timed subtitle cues.
 * This is not speech recognition; cue times come from sampled video frames. */
object TranslatedOcrTimelineBuilder {
    fun build(context: Context, reportFile: File): File {
        require(reportFile.isFile) { "Không tìm thấy báo cáo OCR đã dịch." }
        val root = JSONObject(reportFile.readText(Charsets.UTF_8))
        val duration = root.optLong("durationMs", 0L)
        val sampled = root.optInt("sampledFrames", 0)
        require(duration > 0L && sampled > 0) { "Báo cáo OCR thiếu thời lượng hoặc số khung hình." }
        val frameStep = max(650L, duration / 450L)
        val tracks = root.optJSONArray("tracks") ?: org.json.JSONArray()
        val segments = mutableListOf<TimedDialogueSegment>()
        for (i in 0 until tracks.length()) {
            val track = tracks.optJSONObject(i) ?: continue
            val translated = track.optString("translatedText").trim()
            if (translated.isBlank()) continue
            val samples = track.optJSONArray("samples") ?: continue
            if (samples.length() == 0) continue
            val first = track.optLong("firstSeenMs", -1L)
            val last = track.optLong("lastSeenMs", -1L)
            if (first < 0L || last < first) continue
            val boxes = (0 until samples.length()).mapNotNull { index ->
                val sample = samples.optJSONObject(index) ?: return@mapNotNull null
                val width = sample.optDouble("frameWidth", 0.0)
                val height = sample.optDouble("frameHeight", 0.0)
                if (width <= 0.0 || height <= 0.0) return@mapNotNull null
                NormalizedTextBox(
                    (sample.optDouble("left") / width).toFloat(),
                    (sample.optDouble("top") / height).toFloat(),
                    (sample.optDouble("right") / width).toFloat(),
                    (sample.optDouble("bottom") / height).toFloat()
                ).takeIf { it.isValid() }
            }
            val box = if (boxes.isEmpty()) null else NormalizedTextBox(
                boxes.map { it.left }.average().toFloat(),
                boxes.map { it.top }.average().toFloat(),
                boxes.map { it.right }.average().toFloat(),
                boxes.map { it.bottom }.average().toFloat()
            ).takeIf { it.isValid() }
            val end = min(duration, max(first + 500L, last + frameStep * 2))
            if (end > first) segments += TimedDialogueSegment(
                id = "ocr_track_${track.optString("id", i.toString())}",
                startMs = first,
                endMs = end,
                sourceText = track.optString("text"),
                translatedText = translated,
                contentType = DialogueContentType.ON_SCREEN_TEXT,
                sourceBox = box
            )
        }
        require(segments.isNotEmpty()) { "Không có vùng chữ nào đã dịch để tạo phụ đề." }
        val directory = File(context.filesDir, "scan_reports").apply { mkdirs() }
        val output = File(directory, "translated_timeline_${System.currentTimeMillis()}.json")
        output.writeText(DialogueTimelineCodec.toJson(segments).toString(2), Charsets.UTF_8)
        return output
    }
}
