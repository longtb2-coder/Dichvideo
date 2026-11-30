package com.longkaka.dichvideo

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.DefaultGainProvider
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.ToInt16PcmAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.CanvasOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.ProgressHolder
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil
import kotlin.math.max

/** Builds a real multi-sequence MP4: video/subtitles + source audio + timed VieNeu voice + optional looping music. */
@OptIn(UnstableApi::class)
class DialogueVideoCompositionExporter(private val context: Context) {
    data class Exported(val file: File, val durationMs: Long, val hasAudio: Boolean, val voiceCount: Int)

    private data class VoiceItem(
        val segmentId: String,
        val startMs: Long,
        val endMs: Long,
        val wav: File,
        val durationMs: Long
    )

    fun export(
        sourceUri: Uri,
        timelineFile: File,
        ttsManifestFile: File,
        mode: SubtitleMode,
        originalAudioPercent: Int,
        voicePercent: Int,
        musicPercent: Int,
        musicUri: Uri? = null,
        textRemovalTracks: List<TextRegionTracker.Track> = emptyList(),
        lamaModelFile: File? = null,
        progress: (Int, String) -> Unit = { _, _ -> }
    ): Exported {
        require(timelineFile.isFile) { "Không tìm thấy timeline phụ đề lời thoại." }
        require(ttsManifestFile.isFile) { "Chưa có danh sách WAV VieNeu theo từng câu." }
        val segments = DialogueTimelineCodec.fromJson(JSONObject(timelineFile.readText(Charsets.UTF_8)))
        require(segments.isNotEmpty()) { "Timeline chưa có câu thoại hợp lệ." }
        val cues = DialogueTimelinePlanner.buildSubtitleCues(segments, mode)
        val voiceItems = readVoiceItems(ttsManifestFile)
        require(voiceItems.isNotEmpty()) { "Chưa có WAV giọng Việt để ghép." }
        val sourceDuration = durationOf(sourceUri)
        require(sourceDuration > 0L) { "Không đọc được thời lượng video nguồn." }
        voiceItems.forEach { item ->
            require(item.startMs < sourceDuration && item.endMs <= sourceDuration + 100L) {
                "Câu thoại ${item.segmentId} nằm ngoài thời lượng video."
            }
        }
        val sourceHasAudio = hasTrack(sourceUri, "audio/")
        val overlay = TimedSubtitleOverlay(cues)
        val sequences = mutableListOf<EditedMediaItemSequence>()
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
        val videoItem = EditedMediaItem.Builder(MediaItem.fromUri(sourceUri))
            .setRemoveAudio(true)
            .setEffects(Effects(emptyList(), videoEffects))
            .build()
        sequences += EditedMediaItemSequence.withVideoFrom(listOf(videoItem))

        if (sourceHasAudio && originalAudioPercent > 0) {
            val original = EditedMediaItem.Builder(MediaItem.fromUri(sourceUri))
                .setRemoveVideo(true)
                .setEffects(audioEffects(originalAudioPercent, 1.0f))
                .build()
            sequences += EditedMediaItemSequence.withAudioFrom(listOf(original))
        }

        val voiceSequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
        var cursorMs = 0L
        voiceItems.forEachIndexed { index, item ->
            if (item.startMs < cursorMs) {
                error("Mốc câu thoại ${item.segmentId} bị chồng lên câu trước. Cần kiểm tra lại căn thời gian.")
            }
            val slotMs = item.endMs - item.startMs
            require(slotMs > 0L) { "Khoảng thời gian câu thoại không hợp lệ." }
            val ratio = item.durationMs.toDouble() / slotMs.toDouble()
            require(ratio <= 1.15) {
                "Câu ${index + 1} dài hơn khung thoại trên 15%. Cần rút gọn bản dịch trước khi xuất để không làm giọng đọc méo hoặc nói chồng."
            }
            val speed = max(1.0, ratio).toFloat()
            if (item.startMs > cursorMs) voiceSequence.addGap((item.startMs - cursorMs) * 1000L)
            val voice = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(item.wav)))
                .setRemoveVideo(true)
                .setEffects(audioEffects(voicePercent, speed))
                .build()
            voiceSequence.addItem(voice)
            val playedMs = ceil(item.durationMs.toDouble() / speed.toDouble()).toLong()
            cursorMs = item.startMs + playedMs
            require(cursorMs <= sourceDuration + 100L) { "Giọng đọc câu ${item.segmentId} vượt quá thời lượng video." }
        }
        sequences += voiceSequence.build()

        if (musicUri != null && musicPercent > 0) {
            val music = EditedMediaItem.Builder(MediaItem.fromUri(musicUri))
                .setRemoveVideo(true)
                .setEffects(audioEffects(musicPercent, 1.0f))
                .build()
            sequences += EditedMediaItemSequence.withAudioFrom(listOf(music)).buildUpon()
                .setIsLooping(true).build()
        }

        val outputDirectory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(context.filesDir, "Movies")
        if (!outputDirectory.exists()) check(outputDirectory.mkdirs()) { "Không tạo được thư mục video đầu ra." }
        val output = File(outputDirectory, "DICHVIDEO_full_${System.currentTimeMillis()}.mp4")
        val composition = Composition.Builder(sequences).setTransmuxAudio(false).build()
        val latch = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val transformerRef = AtomicReference<Transformer?>(null)
        val progressPoller = object : Runnable {
            override fun run() {
                val transformer = transformerRef.get() ?: return
                val holder = ProgressHolder()
                val state = transformer.getProgress(holder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val percent = (5 + holder.progress * 87 / 100).coerceIn(5, 92)
                    progress(percent, "Đang xuất video và phối âm: ${holder.progress}%")
                }
                if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    mainHandler.postDelayed(this, 500L)
                }
            }
        }
        try {
            progress(5, "Đang dựng video, phụ đề và các lớp âm thanh…")
            mainHandler.post {
                try {
                    val transformer = Transformer.Builder(context)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                latch.countDown()
                            }
                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                failure.set(exportException)
                                latch.countDown()
                            }
                        }).build()
                    transformerRef.set(transformer)
                    transformer.start(composition, output.absolutePath)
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
            failure.get()?.let { throw IllegalStateException("Media3 không ghép được video và âm thanh: ${it.message}", it) }
            progress(92, "Đang kiểm tra hình, tiếng và thời lượng MP4…")
            val verified = verifyOutput(output, sourceDuration, sourceHasAudio || voiceItems.isNotEmpty() || musicUri != null)
            progress(100, "Video hoàn chỉnh đã được xuất và kiểm tra cấu trúc.")
            return Exported(output, verified.first, verified.second, voiceItems.size)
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

    private fun audioEffects(percent: Int, speed: Float): Effects {
        val sonic = SonicAudioProcessor().apply {
            setOutputSampleRateHz(48000)
            setSpeed(speed)
            setPitch(1.0f)
        }
        val channels = ChannelMixingAudioProcessor().apply {
            for (inputChannels in 1..6) {
                putChannelMixingMatrix(ChannelMixingMatrix.createForConstantPower(inputChannels, 2))
            }
        }
        val gain = GainProcessor(DefaultGainProvider.Builder(percent.coerceIn(0, 100) / 100f).build())
        return Effects(listOf(sonic, ToInt16PcmAudioProcessor(), channels, gain), emptyList())
    }

    private fun readVoiceItems(manifestFile: File): List<VoiceItem> {
        val root = JSONObject(manifestFile.readText(Charsets.UTF_8))
        require(root.optString("engine") == "VieNeu Turbo BF16 + SEA-G2P") {
            "Danh sách WAV không được tạo bằng bộ máy VieNeu Turbo đã tích hợp."
        }
        val items = root.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val wav = File(item.optString("wavPath"))
            val start = item.optLong("startMs", -1L)
            val end = item.optLong("endMs", -1L)
            val duration = item.optLong("wavDurationMs", -1L)
            require(wav.isFile && wav.length() > 16000L) { "Không tìm thấy WAV câu ${index + 1}." }
            require(start >= 0L && end > start && duration > 0L) { "Dữ liệu thời gian câu ${index + 1} không hợp lệ." }
            VoiceItem(item.optString("segmentId"), start, end, wav, duration)
        }.sortedBy { it.startMs }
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

    private fun verifyOutput(file: File, expectedDurationMs: Long, expectedAudio: Boolean): Pair<Long, Boolean> {
        require(file.isFile && file.length() > 100_000L) { "MP4 đầu ra không tồn tại hoặc dung lượng bất thường." }
        val retriever = MediaMetadataRetriever()
        val actualDuration = try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally { retriever.release() }
        require(actualDuration > 0L) { "Không đọc được thời lượng MP4 đầu ra." }
        require(kotlin.math.abs(actualDuration - expectedDurationMs) <= max(3000L, expectedDurationMs / 20)) {
            "Thời lượng MP4 lệch quá mức so với video nguồn."
        }
        val uri = Uri.fromFile(file)
        require(hasTrack(uri, "video/")) { "MP4 đầu ra bị thiếu track hình ảnh." }
        verifyDecodedVideoFrames(file, actualDuration)
        val audio = hasTrack(uri, "audio/")
        if (expectedAudio) {
            require(audio) { "MP4 đầu ra bị thiếu track âm thanh." }
            require(hasReadableAudioSample(uri)) {
                "MP4 có track âm thanh nhưng không đọc được gói âm thanh đầu tiên."
            }
        }
        return actualDuration to audio
    }

    /** Decode actual frames at the beginning, middle and end, not metadata alone. */
    private fun verifyDecodedVideoFrames(file: File, durationMs: Long) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val sampleTimesMs = listOf(0L, durationMs / 2L, (durationMs - 500L).coerceAtLeast(0L)).distinct()
            sampleTimesMs.forEach { timeMs ->
                val frame = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: error("Không giải mã được khung hình MP4 tại " + timeMs + " ms.")
                try {
                    require(frame.width > 0 && frame.height > 0) {
                        "Khung hình MP4 giải mã được nhưng kích thước không hợp lệ."
                    }
                } finally {
                    frame.recycle()
                }
            }
        } finally {
            retriever.release()
        }
    }

    /** Confirm that the encoded audio track contains readable media packets. */
    private fun hasReadableAudioSample(uri: Uri): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            val audioTrack = (0 until extractor.trackCount).firstOrNull { index ->
                (extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")
            } ?: return false
            extractor.selectTrack(audioTrack)
            val buffer = java.nio.ByteBuffer.allocate(64 * 1024)
            extractor.readSampleData(buffer, 0) > 0
        } finally {
            extractor.release()
        }
    }
    private class TimedSubtitleOverlay(private val cues: List<SubtitleCue>) : CanvasOverlay(true) {
        private val backgroundPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xB9000000.toInt()
        }
        private val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 42f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            textAlign = android.graphics.Paint.Align.CENTER
            setShadowLayer(2f, 1f, 1f, android.graphics.Color.BLACK)
        }

        override fun onDraw(canvas: android.graphics.Canvas, presentationTimeUs: Long) {
            val width = max(1, canvas.width)
            val height = max(1, canvas.height)
            val timeMs = presentationTimeUs / 1000L
            val active = cues.filter { timeMs >= it.startMs && timeMs < it.endMs }
            var bottomStack = 0
            active.forEach { cue ->
                val box = cue.boxAt(timeMs)
                val originalBox = cue.placement == SubtitlePlacement.ORIGINAL_BOX && box?.isValid() == true
                val maxWidth: Float
                val centerX: Float
                val baseline: Float
                if (originalBox && box != null) {
                    val left = box.left * width
                    val top = box.top * height
                    val right = box.right * width
                    val bottom = box.bottom * height
                    maxWidth = max(80f, right - left)
                    centerX = (left + right) / 2f
                    baseline = top + (bottom - top) * 0.62f
                } else {
                    maxWidth = width * 0.88f
                    centerX = width / 2f
                    baseline = height * 0.86f - bottomStack++ * textPaint.textSize * 3.4f
                }
                val lines = wrap(cue.text, maxWidth)
                val lineHeight = textPaint.textSize * 1.18f
                val widest = lines.maxOfOrNull { textPaint.measureText(it) } ?: 0f
                val half = minOf(maxWidth, widest + 40f) / 2f
                val rect = android.graphics.RectF(centerX - half, baseline - lineHeight * lines.size - 12f,
                    centerX + half, baseline + 12f)
                canvas.drawRoundRect(rect, 14f, 14f, backgroundPaint)
                lines.forEachIndexed { index, line ->
                    canvas.drawText(line, centerX, baseline - lineHeight * (lines.size - 1 - index), textPaint)
                }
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
