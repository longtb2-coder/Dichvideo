package com.longkaka.dichvideo

import kotlin.math.abs

/**
 * Conservative temporal consistency for repaired frames.
 *
 * It never propagates a mask to a new location. Previous repaired pixels are
 * blended only when the previous/current masks overlap at the same pixel,
 * source pixels are locally similar, and a global luminance histogram says
 * the scene has not cut. Moving backgrounds therefore keep the current-frame
 * LaMa result instead of inheriting a stale patch.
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
        for (i in 0 until size) {
            if (!currentMask[i] || !previousMask[i]) continue
            if (channelDifference(currentSource[i], previousSource[i]) > maxLocalChannelDifference) continue
            output[i] = blend(currentRepaired[i], previousRepaired[i], previousWeight)
            blended++
        }
        return Result(output, false, blended)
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
            val av = intArrayOf(ca ushr 16 and 0xFF, ca ushr 8 and 0xFF, ca and 0xFF)
            val bv = intArrayOf(cb ushr 16 and 0xFF, cb ushr 8 and 0xFF, cb and 0xFF)
            for (channel in 0..2) {
                histA[channel][av[channel] * HISTOGRAM_BINS / 256]++
                histB[channel][bv[channel] * HISTOGRAM_BINS / 256]++
            }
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

    private const val HISTOGRAM_BINS = 16
    private const val HISTOGRAM_SAMPLES = 4096
    private const val SCENE_CUT_THRESHOLD = 0.42
    private const val COLOR_SCENE_CUT_THRESHOLD = 0.38
}
