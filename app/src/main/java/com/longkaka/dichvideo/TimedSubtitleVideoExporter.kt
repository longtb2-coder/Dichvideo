package com.longkaka.dichvideo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaFormat
import android.net.Uri
import android.os.Environment
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.CanvasOverlay
import androidx.media3.transformer.Effects
import androidx.media3.effect.OverlayEffect
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.ProgressHolder
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min

/** First render stage: writes time-coded subtitle cues into frames and keeps source audio.
 * TTS mixing and Chinese background reconstruction are separate, unfinished stages. */
@OptIn(UnstableApi::class)
class TimedSubtitleVideoExporter(private val context: Context) {
    data class Exported(val file: File, val durationMs: Long, val hasAudio: Boolean)

    fun export(
        sourceUri: Uri,
        timelineFile: File,
        mode: SubtitleMode,
        textRemovalTracks: List<TextRegionTracker.Track> = emptyList(),
        lamaModelFile: File? = null,
        progress: (Int, String) -> Unit = { _, _ -> }
    ): Exported {
        require(timelineFile.isFile) { "Không tìm thấy dữ liệu lời thoại/phụ đề." }
        val segments = DialogueTimelineCodec.fromJson(JSONObject(timelineFile.readText(Charsets.UTF_8)))
        val cues = DialogueTimelinePlanner.buildSubtitleCues(segments, mode)
        require(cues.isNotEmpty()) { "Timeline chưa có câu dịch hợp lệ để xuất video." }
        val sourceDuration = durationOf(sourceUri)
        require(sourceDuration > 0L) { "Không đọc được thời lượng video nguồn." }
        val sourceHasAudio = hasTrack(sourceUri, "audio/")
        val overlay = TimedSubtitleOverlay(cues)
        val videoEffects = mutableListOf<androidx.media3.common.Effect>()
        if (textRemovalTracks.isNotEmpty()) {
            val verifiedModel = lamaModelFile
                ?: error("Thiếu mô hình LaMa để xóa chữ Trung Quốc theo từng khung hình.")
            require(LaMaModelStore.isValidModel(verifiedModel)) {
                "Mô hình LaMa không vượt qua kiểm tra SHA-256."
            }
            videoEffects += LaMaVideoTextRemovalEffect(verifiedModel, textRemovalTracks)
        }
        videoEffects += OverlayEffect(listOf(overlay))
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(sourceUri))
            .setEffects(Effects(emptyList(), videoEffects))
            .build()
        val directory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(context.filesDir, "Movies")
        if (!directory.exists()) check(directory.mkdirs()) { "Không tạo được thư mục xuất video." }
        val output = File(directory, "DICHVIDEO_subtitled_${System.currentTimeMillis()}.mp4")
        val latch = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        progress(8, "Đang chuẩn bị bộ dựng video và phụ đề theo thời gian…")
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val transformerRef = AtomicReference<Transformer?>(null)
        val progressPoller = object : Runnable {
            override fun run() {
                val transformer = transformerRef.get() ?: return
                val holder = ProgressHolder()
                val state = transformer.getProgress(holder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val percent = (15 + holder.progress * 75 / 100).coerceIn(15, 90)
                    progress(percent, "Đang ghi phụ đề vào video: ${holder.progress}%")
                }
                if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    mainHandler.postDelayed(this, 500L)
                }
            }
        }
        try {
            progress(15, "Đang dựng hình và ghi phụ đề vào video…")
            mainHandler.post {
                try {
                    val transformer = Transformer.Builder(context)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                                latch.countDown()
                            }
                            override fun onError(composition: androidx.media3.transformer.Composition,
                                exportResult: ExportResult, exportException: ExportException) {
                                failure.set(exportException)
                                latch.countDown()
                            }
                        }).build()
                    transformerRef.set(transformer)
                    transformer.start(edited, output.absolutePath)
                    mainHandler.postDelayed(progressPoller, 500L)
                } catch (e: Exception) {
                    failure.set(e)
                    latch.countDown()
                }
            }
            if (!latch.await(2, TimeUnit.HOURS)) {
                mainHandler.post { transformerRef.get()?.cancel() }
                error("Xuất video quá thời gian cho phép.")
            }
            failure.get()?.let { throw IllegalStateException("Media3 không xuất được video: ${it.message}", it) }
            progress(90, "Đang kiểm tra file MP4 vừa xuất…")
            val verified = verifyOutput(output, sourceDuration, sourceHasAudio)
            progress(100, "Đã xuất và kiểm tra video MP4.")
            return Exported(output, verified.first, verified.second)
        } catch (e: Exception) {
            output.delete()
            throw e
        } finally {
            val cleanup = CountDownLatch(1)
            mainHandler.post {
                mainHandler.removeCallbacks(progressPoller)
                try { transformerRef.get()?.removeAllListeners() } finally {
                    overlay.release()
                    cleanup.countDown()
                }
            }
            cleanup.await(10, TimeUnit.SECONDS)
        }
    }

    private fun durationOf(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally { retriever.release() }
    }

    private fun hasTrack(uri: Uri, prefix: String): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            (0 until extractor.trackCount).any { index ->
                (extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: "").startsWith(prefix)
            }
        } finally { extractor.release() }
    }

    private fun verifyOutput(file: File, expectedDurationMs: Long, sourceHasAudio: Boolean): Pair<Long, Boolean> {
        require(file.isFile && file.length() > 16_000L) { "File MP4 xuất ra quá nhỏ hoặc không tồn tại." }
        val retriever = MediaMetadataRetriever()
        val actualDuration = try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally { retriever.release() }
        require(actualDuration > 0L) { "MP4 không có thời lượng đọc được." }
        require(kotlin.math.abs(actualDuration - expectedDurationMs) <= max(2500L, expectedDurationMs / 20)) {
            "Thời lượng video xuất bị lệch quá mức cho phép."
        }
        val audio = hasTrack(Uri.fromFile(file), "audio/")
        require(hasTrack(Uri.fromFile(file), "video/")) { "MP4 xuất không có track hình ảnh." }
        if (sourceHasAudio) require(audio) { "Video nguồn có âm thanh nhưng file xuất bị mất track tiếng." }
        return actualDuration to audio
    }

    private class TimedSubtitleOverlay(private val cues: List<SubtitleCue>) : CanvasOverlay(true) {
        private var canvasWidth = 1080
        private var canvasHeight = 1920
        private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB9000000.toInt() }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 42f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            setShadowLayer(2f, 1f, 1f, Color.BLACK)
        }

        override fun onDraw(canvas: Canvas, presentationTimeUs: Long) {
            val canvasWidth = max(1, canvas.width)
            val canvasHeight = max(1, canvas.height)
            val timeMs = presentationTimeUs / 1000L
            val active = cues.filter { timeMs >= it.startMs && timeMs < it.endMs }
            var bottomStack = 0
            active.forEach { cue ->
                val isOriginalBox = cue.placement == SubtitlePlacement.ORIGINAL_BOX &&
                    cue.sourceBox?.isValid() == true
                drawCue(canvas, cue, canvasWidth, canvasHeight, if (isOriginalBox) 0 else bottomStack++)
            }
        }

        private fun drawCue(canvas: Canvas, cue: SubtitleCue, canvasWidth: Int, canvasHeight: Int, stackIndex: Int) {
            val box = cue.sourceBox
            val maxTextWidth: Float
            val centerX: Float
            val baselineStart: Float
            if (cue.placement == SubtitlePlacement.ORIGINAL_BOX && box != null && box.isValid()) {
                val left = box.left * canvasWidth
                val top = box.top * canvasHeight
                val right = box.right * canvasWidth
                val bottom = box.bottom * canvasHeight
                maxTextWidth = max(80f, right - left)
                centerX = (left + right) / 2f
                baselineStart = top + (bottom - top) * 0.62f
            } else {
                maxTextWidth = canvasWidth * 0.88f
                centerX = canvasWidth / 2f
                baselineStart = canvasHeight * 0.86f - stackIndex * textPaint.textSize * 3.4f
            }
            val lines = wrap(cue.text, maxTextWidth)
            val lineHeight = textPaint.textSize * 1.18f
            val widest = lines.maxOfOrNull { textPaint.measureText(it) } ?: 0f
            val halfWidth = min(maxTextWidth, widest + 40f) / 2f
            val rect = RectF(centerX - halfWidth,
                baselineStart - lineHeight * lines.size - 12f,
                centerX + halfWidth,
                baselineStart + 12f)
            canvas.drawRoundRect(rect, 14f, 14f, backgroundPaint)
            lines.forEachIndexed { index, line ->
                canvas.drawText(line, centerX, baselineStart - lineHeight * (lines.size - 1 - index), textPaint)
            }
        }

        private fun wrap(text: String, width: Float): List<String> {
            val result = mutableListOf<String>()
            var current = ""
            text.trim().split(Regex("\\s+")).forEach { word ->
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (textPaint.measureText(candidate) <= width || current.isEmpty()) current = candidate
                else { result += current; current = word }
            }
            if (current.isNotEmpty()) result += current
            return result.take(3)
        }
    }
}
