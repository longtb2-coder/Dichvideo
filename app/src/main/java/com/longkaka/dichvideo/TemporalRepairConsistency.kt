package com.longkaka.dichvideo

import kotlin.math.abs

/**
 * Conservative temporal consistency for repaired frames.
 *
 * It never propagates a mask to a new location. Previous repaired pixels are
 * blended only where the current and previous masks overlap after a small,
 * conservative block-motion estimate, source pixels are locally similar, and
 * global luminance/color histograms say the scene has not cut. Uncertain motion
 * falls back to the current-frame LaMa result instead of carrying stale pixels.
 */
object TemporalRepairConsistency {
    data class Result(
        val pixels: IntArray,
        val sceneCut: Boolean,
        val blendedPixels: Int
    )

    fun stabilize(
        width: Int,
        height: Int,
        currentSource: IntArray,
        currentRepaired: IntArray,
        currentMask: BooleanArray,
        previousSource: IntArray?,
        previousRepaired: IntArray?,
        previousMask: BooleanArray?,
        maxLocalChannelDifference: Int = 12,
        previousWeight: Float = 0.25f
    ): Result {
        require(width > 0 && height > 0)
        val size = width * height
        require(currentSource.size == size && currentRepaired.size == size && currentMask.size == size)
        require(previousWeight in 0f..0.5f)
        if (previousSource == null || previousRepaired == null || previousMask == null ||
            previousSource.size != size || previousRepaired.size != size || previousMask.size != size) {
            return Result(currentRepaired.copyOf(), false, 0)
        }

        val sceneCut = histogramDistance(currentSource, previousSource) > SCENE_CUT_THRESHOLD ||
            colorHistogramDistance(currentSource, previousSource) > COLOR_SCENE_CUT_THRESHOLD
        if (sceneCut) return Result(currentRepaired.copyOf(), true, 0)

        val output = currentRepaired.copyOf()
        var blended = 0
        // Estimate small local camera/object motion from unmasked background
        // pixels, then sample the previous repair at the corresponding position.
        // If a block has too little background texture, use zero motion and keep
        // the strict same-pixel color check as the safe fallback.
        for (blockTop in 0 until height step MOTION_BLOCK_SIZE) {
            for (blockLeft in 0 until width step MOTION_BLOCK_SIZE) {
                val blockRight = minOf(width, blockLeft + MOTION_BLOCK_SIZE)
                val blockBottom = minOf(height, blockTop + MOTION_BLOCK_SIZE)
                var hasCurrentMask = false
                loop@ for (y in blockTop until blockBottom) {
                    for (x in blockLeft until blockRight) {
                        if (currentMask[y * width + x]) {
                            hasCurrentMask = true
                            break@loop
                        }
                    }
                }
                if (!hasCurrentMask) continue

                val motion = estimateBlockMotion(
                    width, height, blockLeft, blockTop, blockRight, blockBottom,
                    currentSource, previousSource, currentMask, previousMask
                )
                for (y in blockTop until blockBottom) {
                    for (x in blockLeft until blockRight) {
                        val currentIndex = y * width + x
                        if (!currentMask[currentIndex]) continue
                        val previousX = x + motion.dx
                        val previousY = y + motion.dy
                        if (previousX !in 0 until width || previousY !in 0 until height) continue
                        val previousIndex = previousY * width + previousX
                        if (!previousMask[previousIndex]) continue
                        if (channelDifference(currentSource[currentIndex], previousSource[previousIndex]) >
                            maxLocalChannelDifference) continue
                        output[currentIndex] = blend(
                            currentRepaired[currentIndex], previousRepaired[previousIndex], previousWeight
                        )
                        blended++
                    }
                }
            }
        }
        return Result(output, false, blended)
    }

    private data class Motion(val dx: Int, val dy: Int)

    /**
     * Block matching is intentionally bounded and conservative: it searches only
     * a small neighborhood and compares unmasked background samples. It is not
     * optical flow; uncertain/textureless blocks fall back to zero displacement.
     */
    private fun estimateBlockMotion(
        width: Int,
        height: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        currentSource: IntArray,
        previousSource: IntArray,
        currentMask: BooleanArray,
        previousMask: BooleanArray
    ): Motion {
        fun errorFor(dx: Int, dy: Int): Double? {
            var total = 0L
            var samples = 0
            for (y in top until bottom step MOTION_SAMPLE_STEP) {
                val previousY = y + dy
                if (previousY !in 0 until height) continue
                for (x in left until right step MOTION_SAMPLE_STEP) {
                    val currentIndex = y * width + x
                    if (currentMask[currentIndex]) continue
                    val previousX = x + dx
                    if (previousX !in 0 until width) continue
                    val previousIndex = previousY * width + previousX
                    if (previousMask[previousIndex]) continue
                    total += channelDifference(currentSource[currentIndex], previousSource[previousIndex])
                    samples++
                }
            }
            if (samples < MIN_MOTION_SAMPLES) return null
            return total.toDouble() / samples.toDouble()
        }

        var bestDx = 0
        var bestDy = 0
        var bestError = errorFor(0, 0) ?: return Motion(0, 0)
        for (dy in -MOTION_SEARCH_RADIUS..MOTION_SEARCH_RADIUS) {
            for (dx in -MOTION_SEARCH_RADIUS..MOTION_SEARCH_RADIUS) {
                if (dx == 0 && dy == 0) continue
                val error = errorFor(dx, dy) ?: continue
                // Keep zero motion on ties; this avoids arbitrary shifts on flat walls.
                if (error < bestError - MOTION_IMPROVEMENT_MARGIN) {
                    bestError = error
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        return if (bestError <= MAX_MOTION_MEAN_DIFFERENCE) Motion(bestDx, bestDy)
        else Motion(0, 0)
    }

    private fun histogramDistance(a: IntArray, b: IntArray): Double {
        val histA = IntArray(HISTOGRAM_BINS)
        val histB = IntArray(HISTOGRAM_BINS)
        val stride = maxOf(1, a.size / HISTOGRAM_SAMPLES)
        var samples = 0
        var index = 0
        while (index < a.size) {
            histA[luma(a[index]) * HISTOGRAM_BINS / 256]++
            histB[luma(b[index]) * HISTOGRAM_BINS / 256]++
            samples++
            index += stride
        }
        if (samples == 0) return 0.0
        var difference = 0
        for (bin in 0 until HISTOGRAM_BINS) {
            difference += abs(histA[bin] - histB[bin])
        }
        return difference.toDouble() / (2.0 * samples.toDouble())
    }


    /**
     * Luminance-only histograms miss hard cuts between strongly different hues
     * with similar brightness (for example, a red scene followed by a blue one).
     * Compare coarse per-channel histograms as a second independent cut signal.
     */
    private fun colorHistogramDistance(a: IntArray, b: IntArray): Double {
        val histA = Array(3) { IntArray(HISTOGRAM_BINS) }
        val histB = Array(3) { IntArray(HISTOGRAM_BINS) }
        val stride = maxOf(1, a.size / HISTOGRAM_SAMPLES)
        var samples = 0
        var index = 0
        while (index < a.size) {
            val ca = a[index]
            val cb = b[index]
            histA[0][(ca ushr 16 and 0xFF) * HISTOGRAM_BINS / 256]++
            histA[1][(ca ushr 8 and 0xFF) * HISTOGRAM_BINS / 256]++
            histA[2][(ca and 0xFF) * HISTOGRAM_BINS / 256]++
            histB[0][(cb ushr 16 and 0xFF) * HISTOGRAM_BINS / 256]++
            histB[1][(cb ushr 8 and 0xFF) * HISTOGRAM_BINS / 256]++
            histB[2][(cb and 0xFF) * HISTOGRAM_BINS / 256]++
            samples++
            index += stride
        }
        if (samples == 0) return 0.0
        var difference = 0
        for (channel in 0..2) {
            for (bin in 0 until HISTOGRAM_BINS) {
                difference += abs(histA[channel][bin] - histB[channel][bin])
            }
        }
        return difference.toDouble() / (6.0 * samples.toDouble())
    }

    private fun channelDifference(a: Int, b: Int): Int {
        val red = abs((a ushr 16 and 0xFF) - (b ushr 16 and 0xFF))
        val green = abs((a ushr 8 and 0xFF) - (b ushr 8 and 0xFF))
        val blue = abs((a and 0xFF) - (b and 0xFF))
        return (red + green + blue) / 3
    }

    private fun luma(color: Int): Int {
        val red = color ushr 16 and 0xFF
        val green = color ushr 8 and 0xFF
        val blue = color and 0xFF
        return (red * 299 + green * 587 + blue * 114) / 1000
    }

    private fun blend(current: Int, previous: Int, weight: Float): Int {
        fun component(shift: Int): Int {
            val a = current ushr shift and 0xFF
            val b = previous ushr shift and 0xFF
            return (a * (1f - weight) + b * weight).toInt().coerceIn(0, 255)
        }
        return (current and -0x1000000) or
            (component(16) shl 16) or (component(8) shl 8) or component(0)
    }

    private const val MOTION_BLOCK_SIZE = 16
    private const val MOTION_SAMPLE_STEP = 4
    private const val MOTION_SEARCH_RADIUS = 8
    private const val MIN_MOTION_SAMPLES = 4
    private const val MAX_MOTION_MEAN_DIFFERENCE = 28.0
    private const val MOTION_IMPROVEMENT_MARGIN = 0.5
    private const val HISTOGRAM_BINS = 16
    private const val HISTOGRAM_SAMPLES = 4096
    private const val SCENE_CUT_THRESHOLD = 0.42
    private const val COLOR_SCENE_CUT_THRESHOLD = 0.38
}
