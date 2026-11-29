package com.longkaka.dichvideo

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import java.io.Closeable
import java.io.File

/**
 * Offline Mandarin/Cantonese ASR adapter.
 *
 * Audio must be decoded/resampled to mono 16 kHz FloatArray by the media pipeline.
 * Model files are downloaded separately and are never bundled into the APK.
 */
data class RecognizedSpeechToken(
    val text: String,
    val startMs: Long
)

data class SenseVoiceTranscript(
    val text: String,
    val language: String,
    val emotion: String,
    val event: String,
    val tokens: List<RecognizedSpeechToken>
)

class SenseVoiceAsrEngine(
    modelDirectory: File,
    numThreads: Int = 2
) : Closeable {
    private val recognizer: OfflineRecognizer

    init {
        val model = File(modelDirectory, MODEL_FILE)
        val tokens = File(modelDirectory, TOKENS_FILE)
        require(model.isFile && model.length() > MIN_MODEL_BYTES) {
            "Chưa có mô hình nhận dạng tiếng Trung. Hãy tải mô hình SenseVoice trước."
        }
        require(tokens.isFile && tokens.length() > 1024L) {
            "Thiếu tệp từ vựng SenseVoice (tokens.txt)."
        }

        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = model.absolutePath,
                    language = "auto",
                    useInverseTextNormalization = true
                ),
                tokens = tokens.absolutePath,
                numThreads = numThreads.coerceIn(1, 4),
                provider = "cpu"
            )
        )
        recognizer = OfflineRecognizer(config = config)
    }

    /**
     * Recognizes one bounded audio window. Callers should split long recordings into
     * speech windows and add each window's source offset to returned token times.
     */
    fun recognize(samples: FloatArray, sampleRate: Int = SAMPLE_RATE): SenseVoiceTranscript {
        require(sampleRate == SAMPLE_RATE) {
            "Âm thanh phải được chuyển về mono 16 kHz trước khi nhận dạng."
        }
        require(samples.isNotEmpty()) { "Đoạn âm thanh rỗng." }

        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, sampleRate)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            val timedTokens = result.tokens.mapIndexedNotNull { index, token ->
                val seconds = result.timestamps.getOrNull(index) ?: return@mapIndexedNotNull null
                if (token.isBlank() || !seconds.isFinite() || seconds < 0f) return@mapIndexedNotNull null
                RecognizedSpeechToken(token, (seconds * 1000f).toLong())
            }
            return SenseVoiceTranscript(
                text = result.text.trim(),
                language = result.lang,
                emotion = result.emotion,
                event = result.event,
                tokens = timedTokens
            )
        } finally {
            stream.release()
        }
    }

    override fun close() {
        recognizer.release()
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val MODEL_FILE = "model.int8.onnx"
        const val TOKENS_FILE = "tokens.txt"
        private const val MIN_MODEL_BYTES = 10L * 1024L * 1024L
    }
}
