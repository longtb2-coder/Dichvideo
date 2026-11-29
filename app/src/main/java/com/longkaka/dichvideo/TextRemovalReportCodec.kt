package com.longkaka.dichvideo

import org.json.JSONObject
import java.io.File

/** Reads the glyph-level OCR report produced by FrameTextScanner. */
object TextRemovalReportCodec {
    fun read(file: File): List<TextRegionTracker.Track> {
        require(file.isFile) { "Không tìm thấy báo cáo OCR để xóa chữ." }
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val tracks = root.optJSONArray("tracks") ?: return emptyList()
        return (0 until tracks.length()).mapNotNull trackLoop@ { trackIndex ->
            val track = tracks.optJSONObject(trackIndex) ?: return@trackLoop null
            val samplesJson = track.optJSONArray("samples") ?: return@sampleLoop null
            val samples = (0 until samplesJson.length()).mapNotNull sampleLoop@ { sampleIndex ->
                val item = samplesJson.optJSONObject(sampleIndex) ?: return@glyphLoop null
                val glyphsJson = item.optJSONArray("glyphBoxes") ?: return@mapNotNull null
                val glyphs = (0 until glyphsJson.length()).mapNotNull glyphLoop@ { glyphIndex ->
                    val glyph = glyphsJson.optJSONObject(glyphIndex) ?: return@mapNotNull null
                    val left = glyph.optInt("left", -1)
                    val top = glyph.optInt("top", -1)
                    val right = glyph.optInt("right", -1)
                    val bottom = glyph.optInt("bottom", -1)
                    if (left >= 0 && top >= 0 && right > left && bottom > top) {
                        TextGlyphBox(left, top, right, bottom)
                    } else null
                }
                val width = item.optInt("frameWidth", 0)
                val height = item.optInt("frameHeight", 0)
                val time = item.optLong("timeMs", -1L)
                if (width <= 0 || height <= 0 || time < 0L) return@sampleLoop null
                TextRegionTracker.Sample(
                    time, item.optString("text"), item.optInt("left"), item.optInt("top"),
                    item.optInt("right"), item.optInt("bottom"), width, height, glyphs
                )
            }
            if (samples.isEmpty()) return@trackLoop null
            TextRegionTracker.Track(
                track.optInt("id", trackIndex + 1),
                track.optLong("firstSeenMs", samples.first().timeMs),
                track.optLong("lastSeenMs", samples.last().timeMs),
                track.optString("text"),
                samples
            )
        }
    }

    fun hasGlyphData(tracks: List<TextRegionTracker.Track>): Boolean =
        tracks.any { track -> track.samples.any { it.glyphBoxes.isNotEmpty() } }
}
