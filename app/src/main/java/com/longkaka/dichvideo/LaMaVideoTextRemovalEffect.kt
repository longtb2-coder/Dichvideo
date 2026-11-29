package com.longkaka.dichvideo

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.media3.common.GlTextureInfo
import androidx.media3.common.util.GlRect
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.ByteBufferGlEffect
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Media3 CPU frame effect backed by the on-device LaMa model.
 *
 * Frames are read from Media3, repaired in presentation-time order on one worker
 * thread, then written back to the output GL texture. The source audio remains
 * under Media3's normal composition pipeline.
 */
@UnstableApi
class LaMaVideoTextRemovalEffect(
    modelFile: File,
    private val tracks: List<TextRegionTracker.Track>
) : ByteBufferGlEffect<Bitmap>(
    Processor(modelFile, tracks)
) {
    private class Processor(
        modelFile: File,
        private val tracks: List<TextRegionTracker.Track>
    ) : ByteBufferGlEffect.Processor<Bitmap> {
        private val engine = LaMaInpaintingEngine(modelFile)
        private val session = TemporalTextRemovalFrameSession(engine)
        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "DICHVIDEO-LaMa-FrameRepair").apply { priority = Thread.NORM_PRIORITY - 1 }
        }
        private var width = 0
        private var height = 0
        private var released = false

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            check(!released) { "Bộ phục hồi khung hình đã được giải phóng." }
            require(inputWidth > 0 && inputHeight > 0)
            width = inputWidth
            height = inputHeight
            return Size(inputWidth, inputHeight)
        }

        override fun getScaledRegion(presentationTimeUs: Long): GlRect =
            GlRect(width, height)

        override fun processImage(
            image: ByteBufferGlEffect.Image,
            presentationTimeUs: Long
        ): ListenableFuture<Bitmap> {
            check(!released) { "Bộ phục hồi khung hình đã được giải phóng." }
            require(image.width == width && image.height == height) {
                "Kích thước khung hình Media3 thay đổi ngoài cấu hình."
            }
            val source = image.copyToBitmap()
            val future = SettableFuture.create<Bitmap>()
            val timeMs = presentationTimeUs.coerceAtLeast(0L) / 1000L
            try {
                executor.execute {
                    try {
                        val timeline = TextRemovalTimeline.at(tracks, timeMs, width, height)
                        if (timeline.boxes.isEmpty()) {
                            session.resetTemporalHistory()
                            future.set(source)
                        } else {
                            val repaired = session.process(source, timeline.boxes).bitmap
                            source.recycle()
                            future.set(repaired)
                        }
                    } catch (error: Throwable) {
                        if (!source.isRecycled) source.recycle()
                        future.setException(error)
                    }
                }
            } catch (error: Throwable) {
                source.recycle()
                future.setException(error)
            }
            return future
        }

        override fun finishProcessingAndBlend(
            outputFrame: GlTextureInfo,
            presentationTimeUs: Long,
            result: Bitmap
        ) {
            try {
                require(result.width == outputFrame.width && result.height == outputFrame.height) {
                    "Kích thước ảnh phục hồi không khớp texture đầu ra."
                }
                // ByteBufferGlEffect input is converted from GL's bottom-left layout
                // to Android's top-left Bitmap layout. Flip back before uploading.
                val flip = Matrix().apply { setScale(1f, -1f) }
                val glLayoutBitmap = Bitmap.createBitmap(
                    result, 0, 0, result.width, result.height, flip, false
                )
                try {
                    GlUtil.setTexture(outputFrame.texId, glLayoutBitmap)
                } finally {
                    glLayoutBitmap.recycle()
                }
            } finally {
                result.recycle()
            }
        }

        override fun release() {
            if (released) return
            released = true
            executor.shutdown()
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                executor.shutdownNow()
            }
            session.close()
            engine.close()
        }
    }
}
