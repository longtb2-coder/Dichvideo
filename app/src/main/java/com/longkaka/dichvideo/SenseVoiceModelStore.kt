package com.longkaka.dichvideo

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Downloads pinned SenseVoice INT8 assets and verifies exact size + SHA-256 before activation. */
object SenseVoiceModelStore {
    const val MODEL_BYTES = 239_233_841L
    const val TOKENS_BYTES = 315_894L
    const val MODEL_SHA256 = "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51"
    const val TOKENS_SHA256 = "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc"
    private const val REVISION = "2365baeacb507f821a0c8120fcee3d484dba7a07"
    private const val BASE = "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/$REVISION/"

    fun directory(context: Context): File =
        File(context.filesDir, "models/sensevoice").apply { if (!exists()) check(mkdirs()) }

    fun isReady(context: Context): Boolean {
        val dir = directory(context)
        return verify(File(dir, "model.int8.onnx"), MODEL_BYTES, MODEL_SHA256) &&
            verify(File(dir, "tokens.txt"), TOKENS_BYTES, TOKENS_SHA256)
    }

    fun download(context: Context, isStopped: () -> Boolean = { false },
                 onProgress: (Int, String) -> Unit = { _, _ -> }): File {
        val dir = directory(context)
        val model = File(dir, "model.int8.onnx")
        val tokens = File(dir, "tokens.txt")
        if (!verify(tokens, TOKENS_BYTES, TOKENS_SHA256)) {
            downloadOne(BASE + "tokens.txt", tokens, TOKENS_BYTES, TOKENS_SHA256, isStopped) { p ->
                onProgress((p * 1) / 100, "Đang tải từ vựng SenseVoice… $p%")
            }
        }
        if (!verify(model, MODEL_BYTES, MODEL_SHA256)) {
            downloadOne(BASE + "model.int8.onnx", model, MODEL_BYTES, MODEL_SHA256, isStopped) { p ->
                onProgress(p, "Đang tải mô hình SenseVoice… $p%")
            }
        }
        check(isReady(context)) { "Mô hình SenseVoice chưa vượt qua kiểm tra SHA-256." }
        onProgress(100, "Mô hình nhận dạng tiếng Trung đã sẵn sàng.")
        return dir
    }

    private fun downloadOne(url: String, target: File, expectedBytes: Long, expectedSha: String,
                            isStopped: () -> Boolean, onProgress: (Int) -> Unit) {
        val partial = File(target.parentFile, target.name + ".part")
        partial.delete()
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 45_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "DICHVIDEO-AI/1.0")
                connect()
            }
            check(connection.responseCode in 200..299) { "Không tải được mô hình (HTTP ${connection.responseCode})." }
            val length = connection.contentLengthLong
            if (length > 0L) check(length == expectedBytes) { "Kích thước tệp mô hình thay đổi; đã dừng để tránh dùng sai phiên bản." }
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            connection.inputStream.use { input ->
                partial.outputStream().buffered(256 * 1024).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var lastPercent = -1
                    while (true) {
                        if (isStopped()) throw InterruptedException("Đã dừng tải mô hình.")
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        copied += count
                        val percent = ((copied * 100L) / expectedBytes).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) { lastPercent = percent; onProgress(percent) }
                    }
                }
            }
            check(copied == expectedBytes) { "Tải thiếu dữ liệu mô hình: $copied/$expectedBytes byte." }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualSha.equals(expectedSha, ignoreCase = true)) { "SHA-256 mô hình không khớp; tệp tải về đã bị loại bỏ." }
            if (target.exists()) target.delete()
            check(partial.renameTo(target)) { "Không thể hoàn tất lưu mô hình." }
        } catch (e: Exception) {
            partial.delete()
            throw e
        } finally {
            connection?.disconnect()
        }
    }

    private fun verify(file: File, bytes: Long, sha: String): Boolean {
        if (!file.isFile || file.length() != bytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(256 * 1024).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.equals(sha, true)
    }
}
