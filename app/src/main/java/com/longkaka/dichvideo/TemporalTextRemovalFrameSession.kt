package com.longkaka.dichvideo

import android.graphics.Bitmap

/**
 * Stateful one-frame-at-a-time processor for a video decoder.
 *
 * Feed decoded frames in presentation-time order. The session retains only the
 * previous frame's source, repair and glyph matte; it resets naturally when
 * dimensions change. It does not decode/encode MP4 by itself.
 */
class TemporalTextRemovalFrameSession(private val engine: LaMaInpaintingEngine) : AutoCloseable {
    data class FrameResult(
        val bitmap: Bitmap,
        val maskCoverage: Float,
        val repairedPixels: Int,
        val temporallyBlendedPixels: Int,
        val sceneCut: Boolean,
        val activeTrackIds: List<Int> = emptyList(),
        val interpolatedTracks: Int = 0
    )

    private var previousSource: IntArray? = null
    private var previousRepaired: IntArray? = null
    private var previousMask: BooleanArray? = null
    private var previousWidth = 0
    private var previousHeight = 0

    fun processAt(
        frame: Bitmap,
        timeMs: Long,
        tracks: List<TextRegionTracker.Track>
    ): FrameResult {
        val timeline = TextRemovalTimeline.at(tracks, timeMs, frame.width, frame.height)
        require(timeline.boxes.isNotEmpty()) {
            "Không có nét chữ OCR đáng tin cậy tại mốc ${timeMs} ms; bỏ qua khung hình thay vì xóa nhầm."
        }
        return process(frame, timeline.boxes, timeline.manualStrokes).copy(
            activeTrackIds = timeline.activeTrackIds,
            interpolatedTracks = timeline.interpolatedTracks
        )
    }

    fun process(
        frame: Bitmap,
        glyphBoxes: List<TextGlyphBox>,
        manualStrokes: List<ManualGlyphMaskRasterizer.Stroke> = emptyList()
    ): FrameResult {
        require(!frame.isRecycled) { "Khung hình đầu vào đã được giải phóng." }
        require(glyphBoxes.isNotEmpty()) {
            "Khung hình này không có dữ liệu nét chữ OCR; không tự xóa cả vùng chữ nhật."
        }
        val width = frame.width
        val height = frame.height
        val source = IntArray(width * height)
        frame.getPixels(source, 0, width, 0, 0, width, height)
        val automaticMatte = runCatching {
            GlyphPixelMaskBuilder.build(width, height, source, glyphBoxes)
        }.getOrNull()
        require(automaticMatte != null || manualStrokes.isNotEmpty()) {
            "Không tách được nét chữ khỏi nền và không có nét cọ thủ công; bỏ qua khung hình."
        }
        val baseMask = automaticMatte?.mask ?: BooleanArray(width * height)
        val finalMask = ManualGlyphMaskRasterizer.apply(
            width, height, baseMask, manualStrokes, glyphBoxes
        )
        val selectedPixels = finalMask.count { it }
        val matte = GlyphPixelMaskBuilder.Result(
            finalMask, selectedPixels, selectedPixels.toFloat() / (width.toLong() * height).toFloat()
        )
        val maskBitmap = GlyphPixelMaskBuilder.toBitmap(width, height, matte)
        val rawRepair = try {
            engine.inpaint(frame, maskBitmap)
        } finally {
            maskBitmap.recycle()
        }
        val rawPixels = IntArray(width * height)
        try {
            rawRepair.getPixels(rawPixels, 0, width, 0, 0, width, height)
        } finally {
            rawRepair.recycle()
        }

        val sameGeometry = previousWidth == width && previousHeight == height
        val temporal = TemporalRepairConsistency.stabilize(
            width = width,
            height = height,
            currentSource = source,
            currentRepaired = rawPixels,
            currentMask = matte.mask,
            previousSource = if (sameGeometry) previousSource else null,
            previousRepaired = if (sameGeometry) previousRepaired else null,
            previousMask = if (sameGeometry) previousMask else null
        )
        var changed = 0
        for (index in source.indices) {
            if (matte.mask[index] && source[index] != temporal.pixels[index]) changed++
            if (!matte.mask[index]) {
                check(source[index] == temporal.pixels[index]) {
                    "Kết quả phục hồi làm thay đổi pixel ngoài mặt nạ."
                }
            }
        }
        check(changed > 0) { "Không có pixel nào được phục hồi; từ chối kết quả rỗng." }

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.setPixels(temporal.pixels, 0, width, 0, 0, width, height)
        previousSource = source
        previousRepaired = temporal.pixels
        previousMask = matte.mask
        previousWidth = width
        previousHeight = height

        return FrameResult(
            bitmap = output,
            maskCoverage = matte.coverage,
            repairedPixels = changed,
            temporallyBlendedPixels = temporal.blendedPixels,
            sceneCut = temporal.sceneCut
        )
    }

    fun resetTemporalHistory() {
        previousSource = null
        previousRepaired = null
        previousMask = null
        previousWidth = 0
        previousHeight = 0
    }

    override fun close() = resetTemporalHistory()
}
