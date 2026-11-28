package com.longkaka.dichvideo

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.Closeable
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Uses the device's installed Android speech engine. No paid API or API key.
 * A Vietnamese voice must be installed in Android's Text-to-speech settings.
 */
class VietnameseTtsEngine(context: Context) : Closeable {
    private val ready = CountDownLatch(1)
    private val initStatus = AtomicReference(TextToSpeech.ERROR)
    private val engine: TextToSpeech

    init {
        engine = TextToSpeech(context.applicationContext) { status ->
            initStatus.set(status)
            ready.countDown()
        }
        check(ready.await(30, TimeUnit.SECONDS)) { "Khởi tạo bộ giọng đọc quá thời gian." }
        check(initStatus.get() == TextToSpeech.SUCCESS) { "Không khởi tạo được bộ đọc văn bản của Android." }
        configureVietnameseVoice()
    }

    private fun configureVietnameseVoice() {
        val locale = Locale("vi", "VN")
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            val installedVietnamese = engine.voices
                ?.filter { it.locale.language == "vi" }
                ?.sortedBy { it.isNetworkConnectionRequired }
                ?.firstOrNull()
            if (installedVietnamese != null) engine.voice = installedVietnamese
        }
        val result = engine.setLanguage(locale)
        check(result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
            "Thiết bị chưa có giọng tiếng Việt. Hãy mở cài đặt chuyển văn bản thành giọng nói và tải giọng Việt."
        }
    }

    fun synthesizeToFile(text: String, output: File, timeoutSeconds: Long = 120): File {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "Nội dung giọng đọc đang trống." }
        require(cleanText.length <= 4000) { "Đoạn thử quá dài; hãy chia thành các câu ngắn." }
        output.parentFile?.let { if (!it.exists()) check(it.mkdirs()) { "Không tạo được thư mục lưu giọng đọc." } }
        output.delete()
        val utteranceId = "dichvideo_tts_${System.nanoTime()}"
        val completed = CountDownLatch(1)
        val error = AtomicReference<String?>(null)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) {
                if (id == utteranceId) completed.countDown()
            }
            @Deprecated("Deprecated in Android")
            override fun onError(id: String) {
                if (id == utteranceId) {
                    error.set("Bộ giọng đọc gặp lỗi khi tạo âm thanh.")
                    completed.countDown()
                }
            }
            override fun onError(id: String, errorCode: Int) {
                if (id == utteranceId) {
                    error.set("Không tạo được giọng đọc (mã lỗi $errorCode).")
                    completed.countDown()
                }
            }
        })
        val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId) }
        val result = engine.synthesizeToFile(cleanText, params, output, utteranceId)
        check(result == TextToSpeech.SUCCESS) { "Bộ giọng đọc không nhận được yêu cầu tạo âm thanh." }
        check(completed.await(timeoutSeconds, TimeUnit.SECONDS)) {
            "Tạo giọng đọc quá thời gian chờ. Hãy kiểm tra gói giọng tiếng Việt đã cài."
        }
        error.get()?.let { throw IllegalStateException(it) }
        check(output.isFile && output.length() > 0L) { "Bộ giọng đọc không tạo ra file âm thanh hợp lệ." }
        return output
    }

    override fun close() {
        try { engine.stop() } catch (_: Exception) { }
        try { engine.shutdown() } catch (_: Exception) { }
    }
}
