package com.longkaka.dichvideo

import android.content.Context
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.TextRecognition
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max

/** Samples frames and records timestamped Chinese text boxes; source video is untouched. */
class FrameTextScanner(private val context: Context) {
    data class Detection(
        val timeMs: Long, val text: String, val left: Int, val top: Int,
        val right: Int, val bottom: Int, val frameWidth: Int, val frameHeight: Int,
        val glyphBoxes: List<TextGlyphBox> = emptyList()
    )
    data class ScanResult(val durationMs: Long, val sampledFrames: Int, val detections: List<Detection>, val tracks: List<TextRegionTracker.Track>, val reportFile: File)

    fun scan(uri: Uri, onProgress: (Int, String) -> Unit): ScanResult {
        val retriever = MediaMetadataRetriever()
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val found = mutableListOf<Detection>()
        var durationMs = 0L
        var sampled = 0
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            require(durationMs > 0) { "Không đọc được thời lượng video." }
            // Sample short-form subtitles often change in under half a second.
            // A 300 ms floor keeps the OCR timeline dense enough for frame interpolation.
            val stepMs = max(300L, durationMs / MAX_SAMPLES)
            var timeMs = 0L
            while (timeMs < durationMs) {
                val bitmap = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                if (bitmap != null) {
                    try {
                        val recognized = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
                        // Track each OCR line separately instead of one large text block.
                        // This preserves individual subtitle/title rows for later mask generation.
                        recognized.textBlocks.flatMap { it.lines }.forEach { line ->
                            val value = line.text.trim()
                            val box = line.boundingBox
                            if (value.isNotEmpty() && box != null && containsChinese(value)) {
                                val clipped = Rect(box)
                                clipped.left = clipped.left.coerceIn(0, bitmap.width)
                                clipped.top = clipped.top.coerceIn(0, bitmap.height)
                                clipped.right = clipped.right.coerceIn(clipped.left, bitmap.width)
                                clipped.bottom = clipped.bottom.coerceIn(clipped.top, bitmap.height)
                                if (clipped.width() > 0 && clipped.height() > 0) {
                                    val glyphBoxes = line.elements.mapNotNull { element ->
                                        element.boundingBox?.let { Rect(it) }
                                    }.mapNotNull { elementBox ->
                                        elementBox.left = elementBox.left.coerceIn(0, bitmap.width)
                                        elementBox.top = elementBox.top.coerceIn(0, bitmap.height)
                                        elementBox.right = elementBox.right.coerceIn(elementBox.left, bitmap.width)
                                        elementBox.bottom = elementBox.bottom.coerceIn(elementBox.top, bitmap.height)
                                        if (elementBox.width() > 0 && elementBox.height() > 0) {
                                            TextGlyphBox(elementBox.left, elementBox.top, elementBox.right, elementBox.bottom)
                                        } else null
                                    }
                                    found += Detection(timeMs, value, clipped.left, clipped.top, clipped.right, clipped.bottom, bitmap.width, bitmap.height, glyphBoxes)
                                }
                            }
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
                sampled++
                val percent = ((timeMs.toDouble() / durationMs) * 100).toInt().coerceIn(0, 99)
                onProgress(percent, "Đang quét khung hình $sampled • ${formatTime(timeMs)}")
                timeMs += stepMs
            }
            onProgress(100, "Đã quét $sampled khung hình")
            val tracks = TextRegionTracker.group(found.map { d ->
                TextRegionTracker.Observation(d.timeMs, d.text, d.left, d.top, d.right, d.bottom, d.frameWidth, d.frameHeight, d.glyphBoxes)
            }, maxGapMs = max(3_600L, stepMs * 2))
            return ScanResult(durationMs, sampled, found, tracks, writeReport(durationMs, sampled, found, tracks))
        } finally {
            try { recognizer.close() } catch (_: Exception) { }
            retriever.release()
        }
    }

    private fun writeReport(durationMs: Long, sampled: Int, items: List<Detection>, tracks: List<TextRegionTracker.Track>): File {
        val json = JSONObject()
            .put("schemaVersion", 2)
            .put("durationMs", durationMs)
            .put("sampledFrames", sampled)
            .put("detectionCount", items.size)
            .put("trackCount", tracks.size)
            .put("note", "OCR detection only. No pixels have been removed or altered.")
        val array = JSONArray()
        items.forEach { d ->
            array.put(JSONObject()
                .put("timeMs", d.timeMs).put("text", d.text)
                .put("left", d.left).put("top", d.top).put("right", d.right).put("bottom", d.bottom)
                .put("frameWidth", d.frameWidth).put("frameHeight", d.frameHeight)
                .put("glyphBoxes", JSONArray().also { glyphs ->
                    d.glyphBoxes.forEach { glyph ->
                        glyphs.put(JSONObject().put("left", glyph.left).put("top", glyph.top)
                            .put("right", glyph.right).put("bottom", glyph.bottom))
                    }
                })
                .put("normalized", JSONObject()
                    .put("left", d.left.toDouble() / d.frameWidth)
                    .put("top", d.top.toDouble() / d.frameHeight)
                    .put("right", d.right.toDouble() / d.frameWidth)
                    .put("bottom", d.bottom.toDouble() / d.frameHeight)))
        }
        json.put("detections", array)
        val trackArray = JSONArray()
        tracks.forEach { track ->
            val samples = JSONArray()
            track.samples.forEach { sample ->
                samples.put(JSONObject()
                    .put("timeMs", sample.timeMs).put("text", sample.text)
                    .put("left", sample.left).put("top", sample.top)
                    .put("right", sample.right).put("bottom", sample.bottom)
                    .put("frameWidth", sample.frameWidth).put("frameHeight", sample.frameHeight)
                    .put("glyphBoxes", JSONArray().also { glyphs ->
                        sample.glyphBoxes.forEach { glyph ->
                            glyphs.put(JSONObject().put("left", glyph.left).put("top", glyph.top)
                                .put("right", glyph.right).put("bottom", glyph.bottom))
                        }
                    }))
            }
            trackArray.put(JSONObject()
                .put("id", track.id).put("text", track.text)
                .put("firstSeenMs", track.firstSeenMs).put("lastSeenMs", track.lastSeenMs)
                .put("observedFrameCount", track.samples.size).put("samples", samples))
        }
        json.put("tracks", trackArray)
        val dir = File(context.filesDir, "scan_reports").apply { mkdirs() }
        val file = File(dir, "ocr_scan_${System.currentTimeMillis()}.json")
        file.writeText(json.toString(2), Charsets.UTF_8)
        return file
    }

    private fun containsChinese(text: String): Boolean =
        text.any { it in '\u3400'..'\u4DBF' || it in '\u4E00'..'\u9FFF' || it in '\uF900'..'\uFAFF' }

    private fun formatTime(ms: Long): String {
        val seconds = ms / 1000
        return "%02d:%02d".format(seconds / 60, seconds % 60)
    }

    companion object { private const val MAX_SAMPLES = 450L }
}
