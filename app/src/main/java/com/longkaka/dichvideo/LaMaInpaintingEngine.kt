package com.longkaka.dichvideo

import android.graphics.Bitmap
import android.graphics.Color
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Single-frame LaMa inpainting backend.
 *
 * The caller must supply a glyph-level binary mask. OCR rectangles must never be
 * passed directly as masks. Only pixels selected by the supplied mask are copied
 * back, so every pixel outside the mask remains unchanged in the returned bitmap.
 */
class LaMaInpaintingEngine(modelFile: File, threads: Int = 4) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        require(LaMaModelStore.isValidModel(modelFile)) {
            "Thiếu mô hình LaMa hợp lệ. Hãy tải và xác minh mô hình trước."
        }
        val options = OrtSession.SessionOptions()
        try {
            options.setIntraOpNumThreads(threads.coerceIn(1, 8))
            session = environment.createSession(modelFile.absolutePath, options)
        } finally {
            options.close()
        }
        require(session.inputNames.containsAll(setOf("image", "mask"))) {
            "Mô hình LaMa không có đúng đầu vào image/mask."
        }
        require(session.outputNames.contains("output")) {
            "Mô hình LaMa không có đầu ra output."
        }
    }

    /**
     * @param source original frame
     * @param glyphMask white/opaque pixels mark text strokes to reconstruct; black means keep
     * @return repaired frame, or throws if mask/model/input is invalid
     */
    fun inpaint(source: Bitmap, glyphMask: Bitmap): Bitmap {
        require(source.width == glyphMask.width && source.height == glyphMask.height) {
            "Kích thước mặt nạ không khớp khung hình."
        }
        val imageWidth = source.width
        val imageHeight = source.height
        val maskPixels = IntArray(imageWidth * imageHeight)
        val sourcePixels = IntArray(imageWidth * imageHeight)
        glyphMask.getPixels(maskPixels, 0, imageWidth, 0, 0, imageWidth, imageHeight)
        // Read the frame once through the bulk Bitmap API. Calling getPixel() for
        // every crop pixel crosses the JNI boundary millions of times per video.
        source.getPixels(sourcePixels, 0, imageWidth, 0, 0, imageWidth, imageHeight)

        var minX = imageWidth
        var minY = imageHeight
        var maxX = -1
        var maxY = -1
        for (y in 0 until imageHeight) {
            val row = y * imageWidth
            for (x in 0 until imageWidth) {
                if (isMasked(maskPixels[row + x])) {
                    minX = min(minX, x); minY = min(minY, y)
                    maxX = max(maxX, x); maxY = max(maxY, y)
                }
            }
        }
        require(maxX >= minX && maxY >= minY) { "Mặt nạ chữ đang trống; không chạy phục hồi." }

        // A long subtitle line needs context above/below, not hundreds of
        // unnecessary pixels on both horizontal sides.
        val glyphWidth = maxX - minX + 1
        val glyphHeight = maxY - minY + 1
        val margin = max(32, min(128, min(glyphWidth, glyphHeight) * 2))
        val left = max(0, minX - margin)
        val top = max(0, minY - margin)
        val right = min(imageWidth, maxX + margin + 1)
        val bottom = min(imageHeight, maxY + margin + 1)
        val cropWidth = roundUp8(right - left)
        val cropHeight = roundUp8(bottom - top)
        require(cropWidth <= MAX_MODEL_SIDE && cropHeight <= MAX_MODEL_SIDE &&
            cropWidth.toLong() * cropHeight.toLong() <= MAX_MODEL_PIXELS) {
            "Vùng chữ quá lớn để xử lý an toàn trong một lượt LaMa."
        }

        val sourceCrop = IntArray(cropWidth * cropHeight)
        val croppedMask = FloatArray(cropWidth * cropHeight)
        for (y in 0 until cropHeight) {
            val sourceY = (top + y).coerceAtMost(bottom - 1)
            for (x in 0 until cropWidth) {
                val sourceX = (left + x).coerceAtMost(right - 1)
                val index = y * cropWidth + x
                sourceCrop[index] = sourcePixels[sourceY * imageWidth + sourceX]
                if (isMasked(maskPixels[sourceY * imageWidth + sourceX])) {
                    croppedMask[index] = 1f
                }
            }
        }

        val pixelCount = cropWidth * cropHeight
        val imageFloats = ByteBuffer.allocateDirect(pixelCount * 3 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        val maskFloats = ByteBuffer.allocateDirect(pixelCount * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (channel in 0..2) {
            for (pixel in 0 until pixelCount) {
                val color = sourceCrop[pixel]
                val component = when (channel) {
                    0 -> Color.red(color)
                    1 -> Color.green(color)
                    else -> Color.blue(color)
                }
                imageFloats.put(component / 255f)
            }
        }
        maskFloats.put(croppedMask)
        imageFloats.rewind()
        maskFloats.rewind()

        val shapeImage = longArrayOf(1, 3, cropHeight.toLong(), cropWidth.toLong())
        val shapeMask = longArrayOf(1, 1, cropHeight.toLong(), cropWidth.toLong())
        OnnxTensor.createTensor(environment, imageFloats, shapeImage).use { imageTensor ->
            OnnxTensor.createTensor(environment, maskFloats, shapeMask).use { maskTensor ->
                session.run(mapOf("image" to imageTensor, "mask" to maskTensor)).use { result ->
                    val output = result.get("output").orElseThrow {
                        IllegalStateException("LaMa không trả về ảnh đã phục hồi.")
                    } as OnnxTensor
                    val values = output.floatBuffer
                    require(values.remaining() >= pixelCount * 3) {
                        "Kích thước ảnh LaMa trả về không hợp lệ."
                    }
                    val row = FloatArray(pixelCount * 3)
                    values.get(row)
                    // Update the crop buffer in memory, then write the valid crop
                    // back in one bulk call. This avoids a setPixel() JNI call for
                    // every glyph pixel while leaving the rest of the frame intact.
                    for (y in 0 until (bottom - top)) {
                        for (x in 0 until (right - left)) {
                            val sourceIndex = (top + y) * imageWidth + left + x
                            if (!isMasked(maskPixels[sourceIndex])) continue
                            val p = y * cropWidth + x
                            val red = row[p].toInt().coerceIn(0, 255)
                            val green = row[pixelCount + p].toInt().coerceIn(0, 255)
                            val blue = row[pixelCount * 2 + p].toInt().coerceIn(0, 255)
                            sourceCrop[p] = Color.rgb(red, green, blue)
                        }
                    }
                    val repaired = source.copy(Bitmap.Config.ARGB_8888, true)
                    repaired.setPixels(
                        sourceCrop, 0, cropWidth, left, top, right - left, bottom - top
                    )
                    return repaired
                }
            }
        }
    }

    override fun close() {
        session.close()
    }

    private fun isMasked(color: Int): Boolean {
        val luminance = (Color.red(color) * 299 + Color.green(color) * 587 +
            Color.blue(color) * 114) / 1000
        return luminance >= MASK_THRESHOLD
    }

    private fun roundUp8(value: Int): Int = ((value + 7) / 8) * 8

    companion object {
        private const val MASK_THRESHOLD = 128
        private const val MAX_MODEL_SIDE = 4096
        private const val MAX_MODEL_PIXELS = 1_500_000L
    }
}
