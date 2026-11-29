package com.longkaka.dichvideo

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Groups OCR observations of the same on-screen text across nearby sampled frames.
 *
 * This is temporal association only, not a removal mask. A track retains every
 * observed box because text may move, animate, or change size during a scene.
 */
object TextRegionTracker {
    data class Observation(
        val timeMs: Long,
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val frameWidth: Int,
        val frameHeight: Int,
        val glyphBoxes: List<TextGlyphBox> = emptyList()
    )

    data class Sample(
        val timeMs: Long,
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val frameWidth: Int,
        val frameHeight: Int,
        val glyphBoxes: List<TextGlyphBox> = emptyList()
    )

    data class Track(
        val id: Int,
        val firstSeenMs: Long,
        val lastSeenMs: Long,
        val text: String,
        val samples: List<Sample>,
        val maskStrokes: List<ManualGlyphMaskRasterizer.Stroke> = emptyList()
    )

    private data class MutableTrack(
        val id: Int,
        val samples: MutableList<Sample> = mutableListOf()
    ) {
        val last: Sample get() = samples.last()
        val first: Sample get() = samples.first()
    }

    fun group(observations: List<Observation>, maxGapMs: Long = 3_600L): List<Track> {
        if (observations.isEmpty()) return emptyList()
        val tracks = mutableListOf<MutableTrack>()
        var nextId = 1

        observations.sortedBy { it.timeMs }.forEach { observation ->
            val sample = Sample(
                observation.timeMs, observation.text.trim(),
                observation.left, observation.top, observation.right, observation.bottom,
                observation.frameWidth, observation.frameHeight, observation.glyphBoxes
            )
            val candidate = tracks
                .filter { it.last.timeMs < observation.timeMs && observation.timeMs - it.last.timeMs <= maxGapMs }
                .mapNotNull { track ->
                    val score = matchScore(track.last, sample)
                    if (score >= MATCH_THRESHOLD) track to score else null
                }
                .maxByOrNull { it.second }
                ?.first

            if (candidate == null) {
                tracks += MutableTrack(nextId++).also { it.samples += sample }
            } else {
                candidate.samples += sample
            }
        }

        return tracks.map { track ->
            val representative = track.samples
                .filter { normalizeText(it.text).isNotBlank() }
                .groupBy { normalizeText(it.text) }
                .maxByOrNull { it.value.size }
                ?.value
                ?.groupingBy { it.text }
                ?.eachCount()
                ?.maxByOrNull { it.value }
                ?.key
                ?: track.first.text
            Track(
                id = track.id,
                firstSeenMs = track.first.timeMs,
                lastSeenMs = track.last.timeMs,
                text = representative,
                samples = track.samples.toList()
            )
        }
    }

    private fun matchScore(a: Sample, b: Sample): Double {
        val overlap = iou(a, b)
        val distance = centerDistance(a, b)
        val text = textSimilarity(normalizeText(a.text), normalizeText(b.text))
        // Prefer spatial overlap; allow small motion/scale changes if text agrees.
        val spatial = max(overlap, (1.0 - distance / MAX_CENTER_DISTANCE).coerceIn(0.0, 1.0) * 0.72)
        return spatial * 0.55 + text * 0.45
    }

    private fun iou(a: Sample, b: Sample): Double {
        val aw = max(1, a.frameWidth); val ah = max(1, a.frameHeight)
        val bw = max(1, b.frameWidth); val bh = max(1, b.frameHeight)
        val al = a.left.toDouble() / aw; val at = a.top.toDouble() / ah
        val ar = a.right.toDouble() / aw; val ab = a.bottom.toDouble() / ah
        val bl = b.left.toDouble() / bw; val bt = b.top.toDouble() / bh
        val br = b.right.toDouble() / bw; val bb = b.bottom.toDouble() / bh
        val iw = max(0.0, min(ar, br) - max(al, bl))
        val ih = max(0.0, min(ab, bb) - max(at, bt))
        val intersection = iw * ih
        val union = max(0.0, (ar - al) * (ab - at)) + max(0.0, (br - bl) * (bb - bt)) - intersection
        return if (union <= 0.0) 0.0 else intersection / union
    }

    private fun centerDistance(a: Sample, b: Sample): Double {
        val ax = (a.left + a.right) / 2.0 / max(1, a.frameWidth)
        val ay = (a.top + a.bottom) / 2.0 / max(1, a.frameHeight)
        val bx = (b.left + b.right) / 2.0 / max(1, b.frameWidth)
        val by = (b.top + b.bottom) / 2.0 / max(1, b.frameHeight)
        return sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
    }

    private fun normalizeText(value: String): String =
        value.lowercase().filterNot { it.isWhitespace() || it in PUNCTUATION }

    private fun textSimilarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if (a.length > MAX_TEXT_LENGTH || b.length > MAX_TEXT_LENGTH) {
            return if (a.contains(b) || b.contains(a)) 0.75 else 0.0
        }
        val previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in a.indices) {
            current[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                current[j + 1] = min(
                    min(current[j] + 1, previous[j + 1] + 1),
                    previous[j] + cost
                )
            }
            val temp = previous.copyOf()
            for (j in previous.indices) previous[j] = current[j]
            current = temp
        }
        val distance = previous[b.length]
        return 1.0 - distance.toDouble() / max(a.length, b.length)
    }

    private const val MATCH_THRESHOLD = 0.58
    private const val MAX_CENTER_DISTANCE = 0.12
    private const val MAX_TEXT_LENGTH = 80
    private const val PUNCTUATION = "，。！？：；、,.!?;:()（）[]【】<>《》\"'“”‘’"
}
