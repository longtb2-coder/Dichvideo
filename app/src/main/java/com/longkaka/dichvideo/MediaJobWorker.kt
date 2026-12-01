package com.longkaka.dichvideo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Durable foreground entry point for long-running user-requested media operations. */
class MediaJobWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val action = inputData.getString(KEY_ACTION) ?: return Result.failure()
        return try {
            setForegroundAsync(foregroundInfo("Đang xử lý video…", ongoing = true)).get()
            val output = when (action) {
                ACTION_OCR_BATCH -> runBatchOcr(readUriStrings())
                ACTION_OCR_TRANSLATE -> runOcrAndTranslate()
                ACTION_DOWNLOAD_ASR_MODEL -> runDownloadAsrModel()
                ACTION_ASR_TRANSLATE_DIALOGUE -> runAsrAndTranslateDialogue()
                ACTION_TTS_SAMPLE -> runTtsSample()
                ACTION_TTS_DIALOGUE -> runDialogueTts()
                ACTION_EXPORT_FULL_DIALOGUE -> runDialogueFullExport()
                ACTION_ONE_TAP -> runOneTapPipeline()
                ACTION_EXPORT_SUBTITLES -> runSubtitleExport()
                ACTION_SPLIT -> runSplit()
                ACTION_MERGE -> runMerge(readUriStrings())
                else -> return Result.failure()
            }
            val message = output.getString("message") ?: "Tác vụ đã hoàn thành."
            postCompletionNotification("DICHVIDEO AI đã hoàn thành", message)
            Result.success(output)
        } catch (cancelled: InterruptedException) {
            Thread.currentThread().interrupt()
            if (!isStopped) {
                postCompletionNotification("DICHVIDEO AI đã dừng", "Tác vụ đã được dừng theo yêu cầu.")
            }
            Result.failure(Data.Builder()
                .putString("error_type", "CANCELLED")
                .putString("error", "Tác vụ đã dừng theo yêu cầu.")
                .build())
        } catch (memory: OutOfMemoryError) {
            System.gc()
            val message = "Thiết bị không đủ bộ nhớ. Tác vụ đã dừng an toàn; hãy thử video ngắn hơn hoặc giảm độ phân giải."
            postCompletionNotification("DICHVIDEO AI chưa hoàn thành", message)
            Result.failure(Data.Builder()
                .putString("error_type", "OUT_OF_MEMORY")
                .putString("error", message)
                .build())
        } catch (e: Exception) {
            val message = e.message ?: "Tác vụ nền thất bại."
            postCompletionNotification("DICHVIDEO AI chưa hoàn thành", message)
            Result.failure(Data.Builder().putString("error", message).build())
        }
    }

    /**
     * One-button pipeline: recognize/translate speech, synthesize Vietnamese
     * speech with VieNeu, then export with Chinese text removal and subtitles.
     * No intermediate screen or user action is required.
     */
    private fun runOneTapPipeline(): Data {
        val uri = inputData.getString(KEY_URI)?.let(Uri::parse)
            ?: error("Chưa chọn video để xử lý tự động.")
        setProgressAsync(Data.Builder().putInt("progress", 1)
            .putString("message", "Bắt đầu quy trình tự động: nhận dạng lời thoại…").build())
        val dialogue = runAsrAndTranslateDialogue(uri)
        val speechTimelinePath = dialogue.getString("timeline_path")
            ?: error("Không tạo được bản dịch lời thoại.")

        setProgressAsync(Data.Builder().putInt("progress", 40)
            .putString("message", "Đã nhận dạng lời thoại. Đang quét và dịch chữ xuất hiện trên hình…").build())
        val ocrTimeline = runOcrAndTranslateForOneTap(uri)
        val combinedTimeline = mergeTimelineFiles(speechTimelinePath, ocrTimeline)

        setProgressAsync(Data.Builder().putInt("progress", 60)
            .putString("message", "Đã dịch lời thoại và chữ trên hình. Đang tạo giọng đọc VieNeu…").build())
        val tts = runDialogueTts(speechTimelinePath, progressStart = 60, progressSpan = 15)
        val manifestPath = tts.getString("tts_manifest_path")
            ?: error("Không tạo được giọng đọc VieNeu.")

        setProgressAsync(Data.Builder().putInt("progress", 76)
            .putString("message", "Đang xóa chữ Trung theo từng khung hình, ghép phụ đề và xuất MP4…").build())
        val exported = runDialogueFullExport(
            uri, combinedTimeline.absolutePath, manifestPath,
            progressStart = 76, progressSpan = 23
        )
        setProgressAsync(Data.Builder().putInt("progress", 100)
            .putString("message", "Đã hoàn tất xử lý tự động và kiểm tra MP4 đầu ra.").build())
        return Data.Builder()
            .putString("job_action", ACTION_ONE_TAP)
            .putString("message", "Đã hoàn tất quy trình tự động: nhận dạng và dịch lời thoại, dịch chữ trên hình, giọng VieNeu, xóa chữ Trung và xuất MP4. " +
                (exported.getString("message") ?: ""))
            .putString("output_path", exported.getString("output_path"))
            .putLong("output_duration_ms", exported.getLong("output_duration_ms", 0L))
            .putBoolean("output_has_audio", exported.getBoolean("output_has_audio", false))
            .putInt("voice_count", exported.getInt("voice_count", 0))
            .build()
    }

    /** OCR and translate visible Chinese text as part of the same one-tap job. */
    private fun runOcrAndTranslateForOneTap(uri: Uri): File {
        val scan = FrameTextScanner(applicationContext).scan(uri) { percent, message ->
            val overall = 40 + percent * 8 / 100
            setProgressAsync(Data.Builder().putInt("progress", overall)
                .putString("message", message).build())
            setForegroundAsync(foregroundInfo("$overall% • $message"))
        }
        require(TextRemovalReportCodec.hasGlyphData(scan.tracks)) {
            "Không tách được nét chữ Trung Quốc thành ký tự; dừng để tránh xóa nhầm nền video."
        }
        OnDeviceTextTranslator(applicationContext).translateReport(scan.reportFile) { percent, message ->
            val overall = 48 + percent * 7 / 100
            setProgressAsync(Data.Builder().putInt("progress", overall)
                .putString("message", message).build())
            setForegroundAsync(foregroundInfo("$overall% • $message"))
        }
        val timeline = TranslatedOcrTimelineBuilder.build(applicationContext, scan.reportFile)
        val prefs = applicationContext.getSharedPreferences("dichvideo", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("latest_ocr_report_path", scan.reportFile.absolutePath)
            .putString("latest_ocr_source_uri", uri.toString())
            .apply()
        setProgressAsync(Data.Builder().putInt("progress", 57)
            .putString("message", "Đã tạo phụ đề cho chữ Trung xuất hiện trên hình.").build())
        return timeline
    }

    /** Combines spoken subtitles with translated on-screen text; only spoken items get TTS. */
    private fun mergeTimelineFiles(speechPath: String, ocrTimeline: File): File {
        val speech = DialogueTimelineCodec.fromJson(JSONObject(File(speechPath).readText(Charsets.UTF_8)))
        val onScreen = DialogueTimelineCodec.fromJson(JSONObject(ocrTimeline.readText(Charsets.UTF_8)))
        val combined = DialogueTimelineMerger.merge(speech, onScreen)
        require(combined.isNotEmpty()) { "Không có phụ đề hợp lệ để ghép vào video." }
        val directory = File(applicationContext.filesDir, "dialogue_timelines").apply { mkdirs() }
        val output = File(directory, "combined_${System.currentTimeMillis()}.json")
        output.writeText(DialogueTimelineCodec.toJson(combined).toString(2), Charsets.UTF_8)
        return output
    }

    private fun readUriStrings(): List<String> {
        val manifestId = inputData.getString(KEY_MANIFEST_ID)
        return if (!manifestId.isNullOrBlank()) MediaJobManifestStore.read(applicationContext, manifestId)
        else inputData.getStringArray(KEY_URIS)?.toList() ?: emptyList()
    }

    private fun runBatchOcr(uriStrings: List<String>): Data {
        require(uriStrings.isNotEmpty()) { "Chưa chọn tập phim." }
        val reports = mutableListOf<Pair<String, String>>()
        val failures = mutableListOf<String>()
        uriStrings.forEachIndexed { index, raw ->
            if (isStopped) throw InterruptedException("Tác vụ đã bị dừng.")
            try {
                val uri = Uri.parse(raw)
                var lastProgressStep = -1
                val result = FrameTextScanner(applicationContext).scan(uri) { percent, message ->
                    val overall = ((index * 100 + percent) / uriStrings.size).coerceIn(0, 100)
                    val step = percent / 4
                    if (step != lastProgressStep) {
                        lastProgressStep = step
                        setProgressAsync(Data.Builder().putInt("progress", overall)
                            .putString("message", "Tập ${index + 1}/${uriStrings.size}: $message").build())
                        setForegroundAsync(foregroundInfo("Tập ${index + 1}/${uriStrings.size} • $percent%"))
                    }
                }
                reports += raw to result.reportFile.absolutePath
            } catch (e: Exception) {
                if (isStopped) throw e
                failures += "Tập ${index + 1}: ${e.message ?: "lỗi OCR"}"
            }
            val completed = index + 1
            setProgressAsync(Data.Builder().putInt("progress", completed * 100 / uriStrings.size)
                .putString("message", "Đã xử lý $completed/${uriStrings.size} tập • thành công ${reports.size}, lỗi ${failures.size}").build())
        }
        require(reports.isNotEmpty()) { "Không quét thành công tập nào. Lỗi: ${failures.joinToString("; ")}" }
        val manifestJson = JSONObject().put("schemaVersion", 2).put("items", JSONArray())
        inputData.getString(KEY_PROCESS_PROFILE)?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { manifestJson.put("processingProfile", it) }
        }
        reports.forEach { (sourceUri, reportPath) ->
            manifestJson.getJSONArray("items").put(JSONObject()
                .put("sourceUri", sourceUri)
                .put("reportPath", reportPath))
        }
        val manifestDir = File(applicationContext.filesDir, "scan_reports").apply { mkdirs() }
        val manifestFile = File(manifestDir, "batch_review_${System.currentTimeMillis()}.json")
        manifestFile.writeText(manifestJson.toString(2), Charsets.UTF_8)
        val summary = "OCR hoàn tất: ${reports.size}/${uriStrings.size} tập. Báo cáo: ${reports.joinToString("; ") { it.second }}" +
            if (failures.isEmpty()) "" else " • Lỗi: ${failures.joinToString("; ")}"
        return Data.Builder().putString("message", summary.take(9000))
            .putString("report_path", reports.firstOrNull()?.second)
            .putString("source_uri", reports.firstOrNull()?.first)
            .putString("review_manifest_path", manifestFile.absolutePath)
            .putInt("success_count", reports.size).putInt("failure_count", failures.size).build()
    }

    private fun runOcrAndTranslate(): Data {
        val uri = inputData.getString(KEY_URI)?.let(Uri::parse) ?: error("Chưa chọn video.")
        setProgressAsync(Data.Builder().putInt("progress", 5).putString("message", "Đang quét chữ Trung Quốc…").build())
        val scan = FrameTextScanner(applicationContext).scan(uri) { percent, message ->
            setProgressAsync(Data.Builder().putInt("progress", (percent * 0.55).toInt())
                .putString("message", message).build())
        }
        setProgressAsync(Data.Builder().putInt("progress", 60).putString("message", "Đang tải mô hình dịch Trung–Việt miễn phí…").build())
        val translated = OnDeviceTextTranslator(applicationContext).translateReport(scan.reportFile) { percent, message ->
            setProgressAsync(Data.Builder().putInt("progress", 60 + percent * 39 / 100)
                .putString("message", message).build())
        }
        val timelineFile = TranslatedOcrTimelineBuilder.build(applicationContext, scan.reportFile)
        val message = "Đã quét ${scan.sampledFrames} khung hình, nhận diện ${scan.detections.size} vùng chữ, dịch ${translated} nội dung và tạo timeline phụ đề. Báo cáo: ${scan.reportFile.absolutePath}"
        setProgressAsync(Data.Builder().putInt("progress", 100).putString("message", message).build())
        return Data.Builder().putString("message", message).putString("report_path", scan.reportFile.absolutePath)
            .putString("timeline_path", timelineFile.absolutePath)
            .putInt("translated_count", translated).build()
    }


    private fun runDownloadAsrModel(): Data {
        val directory = SenseVoiceModelStore.download(applicationContext, { isStopped }) { percent, message ->
            setProgressAsync(Data.Builder().putInt("progress", percent).putString("message", message).build())
            setForegroundAsync(foregroundInfo("$percent% • $message"))
        }
        return Data.Builder().putString("message", "Đã tải và xác minh mô hình SenseVoice: ${directory.absolutePath}")
            .putString("model_directory", directory.absolutePath).putInt("progress", 100).build()
    }

    private fun runAsrAndTranslateDialogue(
        uri: Uri = inputData.getString(KEY_URI)?.let(Uri::parse)
            ?: error("Chưa chọn video để nhận dạng lời thoại.")
    ): Data {
        setProgressAsync(Data.Builder().putInt("progress", 1).putString("message", "Đang kiểm tra mô hình nhận dạng…").build())
        val modelDirectory = SenseVoiceModelStore.download(applicationContext, { isStopped }) { percent, message ->
            setProgressAsync(Data.Builder().putInt("progress", percent * 15 / 100).putString("message", message).build())
        }
        if (isStopped) throw InterruptedException("Tác vụ đã dừng.")
        setProgressAsync(Data.Builder().putInt("progress", 18).putString("message", "Đang giải mã track âm thanh của video…").build())
        val decoded = VideoAudioDecoder(applicationContext).decodeToMono16k(uri, { isStopped }) { percent, message ->
            val overall = 18 + percent * 27 / 100
            setProgressAsync(Data.Builder().putInt("progress", overall).putString("message", message).build())
            setForegroundAsync(foregroundInfo("$overall% • $message"))
        }
        val rawSentences = mutableListOf<RawSpeechSentence>()
        try {
            SenseVoiceAsrEngine(modelDirectory, numThreads = 2).use { engine ->
                val windowSamples = 20 * VideoAudioDecoder.TARGET_RATE
                var start = 0L
                while (start < decoded.sampleCount) {
                    if (isStopped) throw InterruptedException("Tác vụ đã dừng.")
                    val count = minOf(windowSamples.toLong(), decoded.sampleCount - start).toInt()
                    if (count < VideoAudioDecoder.TARGET_RATE / 3) break
                    val samples = decoded.readWindow(start, count)
                    if (samples.isEmpty()) break
                    val transcript = engine.recognize(samples)
                    rawSentences += SpeechSentenceSegmenter.split(transcript, start * 1000L / VideoAudioDecoder.TARGET_RATE)
                    start += count
                    val percent = 45 + (start * 25 / decoded.sampleCount.coerceAtLeast(1L)).toInt()
                    setProgressAsync(Data.Builder().putInt("progress", percent)
                        .putString("message", "Đang nhận dạng lời thoại tiếng Trung… ${(start * 100 / decoded.sampleCount).toInt()}%").build())
                    setForegroundAsync(foregroundInfo("$percent% • Đang nhận dạng lời thoại"))
                }
            }
        } finally {
            decoded.close()
        }
        require(rawSentences.isNotEmpty()) { "Không nhận dạng được lời thoại. Video có thể không có tiếng nói rõ ràng." }
        setProgressAsync(Data.Builder().putInt("progress", 72).putString("message", "Đang dịch lời thoại Trung–Việt bằng mô hình trên thiết bị…").build())
        val translated = OnDeviceDialogueTranslator(applicationContext).translate(rawSentences) { percent, message ->
            val overall = 72 + percent * 23 / 100
            setProgressAsync(Data.Builder().putInt("progress", overall).putString("message", message).build())
            setForegroundAsync(foregroundInfo("$overall% • $message"))
        }
        require(translated.isNotEmpty()) { "Nhận dạng được tiếng Trung nhưng không tạo được bản dịch." }
        val directory = File(applicationContext.filesDir, "dialogue_timelines").apply { mkdirs() }
        val timeline = File(directory, "speech_vi_${System.currentTimeMillis()}.json")
        val root = DialogueTimelineCodec.toJson(translated)
            .put("sourceUri", uri.toString())
            .put("engine", "SenseVoice sherpa-onnx + ML Kit on-device")
            .put("sourceLanguage", "zh")
            .put("targetLanguage", "vi")
            .put("segmentCount", translated.size)
        timeline.writeText(root.toString(2), Charsets.UTF_8)
        val message = "Đã nhận dạng và dịch ${translated.size} câu thoại. Timeline: ${timeline.absolutePath}. Giọng đọc VieNeu Turbo và phối âm chưa được ghép ở bước này."
        setProgressAsync(Data.Builder().putInt("progress", 100).putString("message", message).build())
        return Data.Builder().putString("message", message).putString("timeline_path", timeline.absolutePath)
            .putString("source_uri", uri.toString())
            .putInt("segment_count", translated.size).putString("job_action", ACTION_ASR_TRANSLATE_DIALOGUE).build()
    }

    private fun runTtsSample(): Data {
        val selectedVoiceId = VoiceSubtitleSettingsStore.load(applicationContext).voiceId
        val installed = VieNeuModelStore(applicationContext).ensureInstalled(selectedVoiceId, { isStopped }) { percent, message ->
            setProgressAsync(Data.Builder().putInt("progress", percent).putString("message", message).build())
            setForegroundAsync(foregroundInfo("$percent% • $message"))
        }
        val directory = applicationContext.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
            ?: File(applicationContext.filesDir, "Music")
        if (!directory.exists()) check(directory.mkdirs()) { "Không tạo được thư mục lưu âm thanh." }
        val output = File(directory, "DICHVIDEO_vieneu_preview_${System.currentTimeMillis()}/sentence_0001.wav")
        val engine = VietnameseTtsEngine(applicationContext, installed)
        try {
            setProgressAsync(Data.Builder().putInt("progress", 98)
                .putString("message", "Đang tạo câu WAV mẫu bằng VieNeu Turbo BF16…").build())
            engine.synthesizeToFile(
                "Xin chào. Đây là giọng đọc tiếng Việt thử nghiệm của Dịch Video AI.",
                output
            )
        } finally {
            engine.close()
        }
        val duration = engine.readWavDurationMs(output)
        val message = "Đã tạo WAV mẫu bằng VieNeu Turbo BF16 • ${duration} ms • ${output.length()} byte."
        setProgressAsync(Data.Builder().putInt("progress", 100).putString("message", message).build())
        return Data.Builder().putString("message", message)
            .putString("job_action", ACTION_TTS_SAMPLE)
            .putString("output_path", output.absolutePath)
            .putLong("audio_duration_ms", duration)
            .putLong("audio_bytes", output.length()).build()
    }

    private fun runDialogueTts(
        timelinePath: String = inputData.getString(KEY_TIMELINE_PATH)?.takeIf { it.isNotBlank() }
            ?: error("Thiếu timeline lời thoại để tạo giọng."),
        progressStart: Int = 0,
        progressSpan: Int = 100
    ): Data {
        val timelineFile = File(timelinePath)
        require(timelineFile.isFile) { "Không tìm thấy timeline lời thoại." }
        val segments = DialogueTimelineCodec.fromJson(
            JSONObject(timelineFile.readText(Charsets.UTF_8))
        )
        require(segments.isNotEmpty()) { "Timeline chưa có câu dịch hợp lệ." }
        setProgressAsync(Data.Builder().putInt("progress", progressStart + 3 * progressSpan / 100)
            .putString("message", "Đang chuẩn bị mô hình VieNeu Turbo BF16…").build())
        val selectedVoiceId = VoiceSubtitleSettingsStore.load(applicationContext).voiceId
        val installed = VieNeuModelStore(applicationContext).ensureInstalled(selectedVoiceId, { isStopped }) { percent, message ->
            setProgressAsync(Data.Builder().putInt("progress", progressStart + percent * 55 * progressSpan / 10000)
                .putString("message", message).build())
            setForegroundAsync(foregroundInfo("$percent% • $message"))
        }
        if (isStopped) throw InterruptedException("Tác vụ đã dừng.")
        val root = File(applicationContext.filesDir, "dialogue_audio").apply { mkdirs() }
        val outputDirectory = File(root, "tts_${System.currentTimeMillis()}").apply { mkdirs() }
        val engine = VietnameseTtsEngine(applicationContext, installed)
        val wavFiles = try {
            setProgressAsync(Data.Builder().putInt("progress", progressStart + 60 * progressSpan / 100)
                .putString("message", "VieNeu đang tạo ${segments.size} câu WAV riêng biệt…").build())
            engine.synthesizeSentences(segments.map { it.translatedText }, outputDirectory)
        } finally {
            engine.close()
        }
        require(wavFiles.size == segments.size) { "Số WAV tạo ra không khớp số câu thoại." }
        val items = org.json.JSONArray()
        var totalAudioMs = 0L
        wavFiles.forEachIndexed { index, wav ->
            val duration = engine.readWavDurationMs(wav)
            totalAudioMs += duration
            val segment = segments[index]
            items.put(JSONObject()
                .put("segmentId", segment.id)
                .put("startMs", segment.startMs)
                .put("endMs", segment.endMs)
                .put("translatedText", segment.translatedText)
                .put("wavPath", wav.absolutePath)
                .put("wavDurationMs", duration))
        }
        val manifest = File(outputDirectory, "tts_timeline.json")
        manifest.writeText(JSONObject()
            .put("schemaVersion", 1)
            .put("engine", "VieNeu Turbo BF16 + SEA-G2P")
            .put("sourceTimelinePath", timelineFile.absolutePath)
            .put("sampleRate", 48000)
            .put("segmentCount", segments.size)
            .put("totalAudioMs", totalAudioMs)
            .put("items", items).toString(2), Charsets.UTF_8)
        val message = "Đã tạo ${wavFiles.size} tệp WAV riêng theo từng câu bằng VieNeu Turbo. Tổng thời lượng giọng: ${totalAudioMs} ms."
        setProgressAsync(Data.Builder().putInt("progress", progressStart + progressSpan).putString("message", message).build())
        return Data.Builder().putString("message", message)
            .putString("job_action", ACTION_TTS_DIALOGUE)
            .putString("tts_manifest_path", manifest.absolutePath)
            .putString("source_timeline_path", timelineFile.absolutePath)
            .putString("output_path", outputDirectory.absolutePath)
            .putInt("segment_count", wavFiles.size)
            .putLong("audio_duration_ms", totalAudioMs).build()
    }

    private fun runDialogueFullExport(
        uri: Uri = inputData.getString(KEY_URI)?.let(Uri::parse) ?: error("Thiếu video nguồn."),
        timelinePath: String = inputData.getString(KEY_TIMELINE_PATH)?.takeIf { it.isNotBlank() }
            ?: error("Thiếu timeline phụ đề."),
        ttsPath: String = inputData.getString(KEY_TTS_MANIFEST_PATH)?.takeIf { it.isNotBlank() }
            ?: error("Chưa có danh sách WAV VieNeu theo từng câu."),
        progressStart: Int = 24,
        progressSpan: Int = 71
    ): Data {
        val musicUri = inputData.getString(KEY_MUSIC_URI)?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        val settings = VoiceSubtitleSettingsStore.load(applicationContext)
        val prepareEnd = progressStart + progressSpan / 3
        val textAssets = prepareTextRemoval(uri, progressStart, prepareEnd)
        val exportStart = prepareEnd
        val exportSpan = progressStart + progressSpan - exportStart
        val result = DialogueVideoCompositionExporter(applicationContext).export(
            sourceUri = uri,
            timelineFile = File(timelinePath),
            ttsManifestFile = File(ttsPath),
            mode = settings.subtitleMode,
            originalAudioPercent = settings.originalAudioPercent,
            voicePercent = settings.vietnameseVoicePercent,
            musicPercent = settings.backgroundMusicPercent,
            musicUri = musicUri,
            textRemovalTracks = textAssets.first,
            lamaModelFile = textAssets.second
        ) { percent, message ->
            val overall = exportStart + percent * exportSpan / 100
            setProgressAsync(Data.Builder().putInt("progress", overall).putString("message", message).build())
            setForegroundAsync(foregroundInfo("$overall% • $message"))
        }
        val message = "Đã xuất video hoàn chỉnh: xóa chữ Trung + phụ đề + ${result.voiceCount} câu giọng VieNeu" +
            (if (result.hasAudio) " + âm thanh phối trộn" else "") + " • ${result.durationMs} ms."
        return Data.Builder().putString("job_action", ACTION_EXPORT_FULL_DIALOGUE)
            .putString("message", message)
            .putString("output_path", result.file.absolutePath)
            .putLong("output_duration_ms", result.durationMs)
            .putBoolean("output_has_audio", result.hasAudio)
            .putInt("voice_count", result.voiceCount).build()
    }

    private fun runSubtitleExport(): Data {
        val uri = inputData.getString(KEY_URI)?.let(Uri::parse) ?: error("Thiếu video nguồn.")
        val timelinePath = inputData.getString(KEY_TIMELINE_PATH)?.takeIf { it.isNotBlank() }
            ?: error("Thiếu file timeline lời thoại/phụ đề.")
        val mode = runCatching {
            SubtitleMode.valueOf(inputData.getString(KEY_SUBTITLE_MODE) ?: SubtitleMode.SMART_HYBRID.name)
        }.getOrDefault(SubtitleMode.SMART_HYBRID)
        val textAssets = prepareTextRemoval(uri, 2, 24)
        val result = TimedSubtitleVideoExporter(applicationContext).export(
            uri, File(timelinePath), mode,
            textRemovalTracks = textAssets.first,
            lamaModelFile = textAssets.second
        ) { percent, message ->
            val overall = 24 + percent * 71 / 100
            setProgressAsync(Data.Builder().putInt("progress", overall).putString("message", message).build())
            setForegroundAsync(foregroundInfo("$overall% • $message"))
        }
        return Data.Builder().putString("job_action", ACTION_EXPORT_SUBTITLES)
            .putString("message", "Đã xuất video xóa chữ Trung và phụ đề: ${result.file.absolutePath}")
            .putString("output_path", result.file.absolutePath)
            .putLong("output_duration_ms", result.durationMs)
            .putBoolean("output_has_audio", result.hasAudio).build()
    }

    /**
     * Reuses a scan only when it belongs to this exact source video. Otherwise it
     * performs OCR again, then downloads/verifies the local LaMa model.
     */
    private fun prepareTextRemoval(
        sourceUri: Uri,
        progressStart: Int,
        progressEnd: Int
    ): Pair<List<TextRegionTracker.Track>, File> {
        val prefs = applicationContext.getSharedPreferences("dichvideo", Context.MODE_PRIVATE)
        val savedPath = prefs.getString("latest_ocr_report_path", null)
        val savedUri = prefs.getString("latest_ocr_source_uri", null)
        var tracks = if (savedUri == sourceUri.toString() && !savedPath.isNullOrBlank() &&
            File(savedPath).isFile) {
            runCatching { TextRemovalReportCodec.read(File(savedPath)) }.getOrDefault(emptyList())
        } else emptyList()

        if (!TextRemovalReportCodec.hasGlyphData(tracks)) {
            setProgressAsync(Data.Builder().putInt("progress", progressStart)
                .putString("message", "Đang quét chữ Trung Quốc để chuẩn bị xóa…").build())
            val scan = FrameTextScanner(applicationContext).scan(sourceUri) { percent, message ->
                val overall = progressStart + percent * (progressEnd - progressStart) / 200
                setProgressAsync(Data.Builder().putInt("progress", overall).putString("message", message).build())
                setForegroundAsync(foregroundInfo("$overall% • $message"))
            }
            tracks = scan.tracks
            prefs.edit()
                .putString("latest_ocr_report_path", scan.reportFile.absolutePath)
                .putString("latest_ocr_source_uri", sourceUri.toString())
                .apply()
        }
        require(TextRemovalReportCodec.hasGlyphData(tracks)) {
            "OCR không tách được nét chữ Trung Quốc thành các phần tử ký tự. Không thể xóa an toàn; video chưa được xuất."
        }

        // Apply the user's review decisions to the exact source video. Previously the
        // review screen saved approved/rejected tracks, but export ignored that file
        // and could still remove every OCR track, including rejected regions.
        val reviewPath = prefs.getString("latest_text_review", null)
        val reviewFile = reviewPath?.takeIf { it.isNotBlank() }?.let(::File)
        if (reviewFile?.isFile == true) {
            runCatching {
                val review = JSONObject(reviewFile.readText(Charsets.UTF_8))
                if (review.optString("sourceUri") == sourceUri.toString()) {
                    tracks = ReviewedTextTrackApplier.apply(tracks, review)
                    setProgressAsync(Data.Builder().putInt("progress", progressStart)
                        .putString("message", "Đã áp dụng vùng được duyệt, thời gian và khung chữ đã chỉnh: ${tracks.size} vùng.")
                        .build())
                }
            }.onFailure { error ->
                setProgressAsync(Data.Builder().putInt("progress", progressStart)
                    .putString("message", "Không đọc được dữ liệu duyệt vùng chữ; dùng kết quả OCR tự động.").build())
            }
        }

        val modelFile = LaMaModelStore(applicationContext).ensureModel { percent, message ->
            if (isStopped) throw InterruptedException("Đã dừng tải mô hình xóa chữ.")
            val overall = progressStart + (progressEnd - progressStart) / 2 +
                percent * (progressEnd - progressStart) / 200
            setProgressAsync(Data.Builder().putInt("progress", overall).putString("message", message).build())
            setForegroundAsync(foregroundInfo("$overall% • $message"))
        }
        return tracks to modelFile
    }

    private fun runSplit(): Data {
        val uri = inputData.getString(KEY_URI)?.let(Uri::parse) ?: error("Thiếu video nguồn.")
        val start = inputData.getLong(KEY_START_MS, -1L)
        val end = inputData.getLong(KEY_END_MS, -1L)
        val result = VideoClipProcessor(applicationContext).split(uri, start, end)
        val message = "Đã tách video: ${result.file.absolutePath}"
        setProgressAsync(Data.Builder().putInt("progress", 100).putString("message", message).build())
        return Data.Builder().putString("message", message).putString("output_path", result.file.absolutePath).build()
    }

    private fun runMerge(uriStrings: List<String>): Data {
        require(uriStrings.size >= 2) { "Chọn ít nhất hai clip." }
        val result = VideoClipProcessor(applicationContext).merge(uriStrings.map(Uri::parse))
        val message = "Đã ghép video: ${result.file.absolutePath}"
        setProgressAsync(Data.Builder().putInt("progress", 100).putString("message", message).build())
        return Data.Builder().putString("message", message).putString("output_path", result.file.absolutePath).build()
    }

    private fun ensureNotificationChannel(): NotificationManager {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "DICHVIDEO xử lý nền", NotificationManager.IMPORTANCE_DEFAULT))
        }
        return manager
    }

    private fun postCompletionNotification(title: String, message: String) {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(message.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.take(500)))
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        ensureNotificationChannel().notify(NOTIFICATION_ID + 1, notification)
    }

    private fun foregroundInfo(text: String, ongoing: Boolean = true): ForegroundInfo {
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("DICHVIDEO AI đang chạy")
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
        ensureNotificationChannel()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        const val KEY_ACTION = "job_action"
        const val KEY_URIS = "job_uris"
        const val KEY_MANIFEST_ID = "job_manifest_id"
        const val KEY_URI = "job_uri"
        const val KEY_PROCESS_PROFILE = "processing_profile"
        const val KEY_START_MS = "start_ms"
        const val KEY_END_MS = "end_ms"
        const val KEY_TIMELINE_PATH = "timeline_path"
        const val KEY_SUBTITLE_MODE = "subtitle_mode"
        const val KEY_TTS_MANIFEST_PATH = "tts_manifest_path"
        const val KEY_MUSIC_URI = "music_uri"
        const val ACTION_OCR_BATCH = "ocr_batch"
        const val ACTION_OCR_TRANSLATE = "ocr_translate"
        const val ACTION_TTS_SAMPLE = "tts_sample"
        const val ACTION_TTS_DIALOGUE = "tts_dialogue"
        const val ACTION_EXPORT_FULL_DIALOGUE = "export_full_dialogue"
        const val ACTION_ONE_TAP = "one_tap_full_video"
        const val ACTION_DOWNLOAD_ASR_MODEL = "download_asr_model"
        const val ACTION_ASR_TRANSLATE_DIALOGUE = "asr_translate_dialogue"
        const val ACTION_SPLIT = "split"
        const val ACTION_MERGE = "merge"
        const val ACTION_EXPORT_SUBTITLES = "export_subtitles"
        private const val CHANNEL = "dichvideo_media_jobs"
        private const val NOTIFICATION_ID = 4701
    }
}
