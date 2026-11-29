package com.longkaka.dichvideo

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import kotlin.math.floor

/** Decodes the selected video's audio track to mono 16 kHz signed PCM16 for SenseVoice. */
class VideoAudioDecoder(private val context: Context) {
    data class DecodedAudio(val pcmFile: File, val sampleCount: Long, val durationMs: Long) {
        fun readWindow(startSample: Long, count: Int): FloatArray {
            require(startSample >= 0L && count > 0)
            val output = FloatArray(count)
            java.io.RandomAccessFile(pcmFile, "r").use { file ->
                file.seek(startSample * 2L)
                val bytes = ByteArray(count * 2)
                val read = runCatching { file.readFully(bytes); bytes.size }.getOrDefault(0)
                if (read <= 0) return FloatArray(0)
                val samples = read / 2
                val buffer = java.nio.ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until samples) output[i] = buffer.short / 32768.0f
                return if (samples == count) output else output.copyOf(samples)
            }
        }
        fun close() { pcmFile.delete() }
    }

    fun decodeToMono16k(uri: Uri, isStopped: () -> Boolean = { false },
                        progress: (Int, String) -> Unit = { _, _ -> }): DecodedAudio {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        val output = File(context.cacheDir, "asr_audio_${System.currentTimeMillis()}.pcm")
        try {
            extractor.setDataSource(context, uri, null)
            val audioTrack = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("Video này không có track âm thanh.")
            extractor.selectTrack(audioTrack)
            val inputFormat = extractor.getTrackFormat(audioTrack)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("Không xác định được định dạng âm thanh.")
            val sourceDurationUs = inputFormat.getLong(MediaFormat.KEY_DURATION).takeIf { it > 0L } ?: 0L
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            var inputDone = false
            var outputDone = false
            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = android.media.AudioFormat.ENCODING_PCM_16BIT
            var sourceFrameIndex = 0L
            var nextTargetPosition = 0.0
            var previousSample = 0f
            var hasPreviousSample = false
            var targetCount = 0L
            var ratio = sampleRate.toDouble() / TARGET_RATE
            BufferedOutputStream(FileOutputStream(output), 256 * 1024).use { sink ->
                val info = MediaCodec.BufferInfo()
                while (!outputDone) {
                    if (isStopped()) throw InterruptedException("Đã dừng giải mã âm thanh.")
                    if (!inputDone) {
                        val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (inputIndex >= 0) {
                            val inputBuffer = decoder.getInputBuffer(inputIndex)!!
                            val size = extractor.readSampleData(inputBuffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    when (val outputIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val format = decoder.outputFormat
                            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) pcmEncoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            ratio = sampleRate.toDouble() / TARGET_RATE
                        }
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        else -> if (outputIndex >= 0) {
                            val buffer = decoder.getOutputBuffer(outputIndex)!!
                            if (info.size > 0) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                val pcm = buffer.slice().order(ByteOrder.LITTLE_ENDIAN)
                                val bytesPerSample = if (pcmEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                                val frameBytes = channels * bytesPerSample
                                val frameCount = info.size / frameBytes
                                for (frame in 0 until frameCount) {
                                    var mono = 0f
                                    for (channel in 0 until channels) {
                                        mono += if (bytesPerSample == 4) pcm.float else pcm.short / 32768.0f
                                    }
                                    val currentSample = (mono / channels).coerceIn(-1f, 1f)
                                    if (hasPreviousSample) {
                                        while (nextTargetPosition <= sourceFrameIndex.toDouble()) {
                                            val fraction = (nextTargetPosition - (sourceFrameIndex - 1).toDouble()).coerceIn(0.0, 1.0).toFloat()
                                            val sample = (previousSample + (currentSample - previousSample) * fraction).coerceIn(-1f, 1f)
                                            val value = (sample * 32767f).toInt().coerceIn(-32768, 32767)
                                            sink.write(value and 0xFF)
                                            sink.write((value shr 8) and 0xFF)
                                            targetCount++
                                            nextTargetPosition += ratio
                                        }
                                    }
                                    previousSample = currentSample
                                    hasPreviousSample = true
                                    sourceFrameIndex++
                                }
                            }
                            outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            decoder.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                    if (sourceDurationUs > 0L && sourceFrameIndex > 0L) {
                        val percent = ((sourceFrameIndex * 1_000_000L / sampleRate) * 100L / (sourceDurationUs / 1000L).coerceAtLeast(1L)).toInt().coerceIn(0, 99)
                        progress(percent, "Đang giải mã âm thanh video… $percent%")
                    }
                }
            }
            check(targetCount > TARGET_RATE / 2) { "Không giải mã được âm thanh từ video." }
            progress(100, "Đã chuyển âm thanh sang mono 16 kHz.")
            return DecodedAudio(output, targetCount, targetCount * 1000L / TARGET_RATE)
        } catch (e: Exception) {
            output.delete()
            throw e
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            extractor.release()
        }
    }

    companion object {
        const val TARGET_RATE = 16_000
        private const val TIMEOUT_US = 10_000L
    }
}
