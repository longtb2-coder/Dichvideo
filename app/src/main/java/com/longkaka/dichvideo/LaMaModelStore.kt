package com.longkaka.dichvideo

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads the Apache-2.0 LaMa ONNX model on demand.
 * The model is kept in app-private storage and is never bundled in the APK.
 */
class LaMaModelStore(context: Context) {
    private val modelDirectory = File(context.filesDir, "models").apply { mkdirs() }
    private val modelFile = File(modelDirectory, MODEL_NAME)

    fun ensureModel(onProgress: (Int, String) -> Unit = { _, _ -> }): File {
        if (modelFile.isFile && modelFile.length() == MODEL_BYTES &&
            sha256(modelFile).equals(MODEL_SHA256, ignoreCase = true)) {
            onProgress(100, "Mô hình phục hồi nền đã sẵn sàng.")
            return modelFile
        }

        modelFile.delete()
        val partial = File(modelDirectory, "$MODEL_NAME.part")
        partial.delete()
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 25_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "DICHVIDEO-Android")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) {
                "Không tải được mô hình LaMa (HTTP ${connection.responseCode})."
            }
            val expectedLength = connection.contentLengthLong
            BufferedInputStream(connection.inputStream, 256 * 1024).use { input ->
                BufferedOutputStream(FileOutputStream(partial), 256 * 1024).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var total = 0L
                    while (true) {
                        if (Thread.currentThread().isInterrupted) {
                            throw InterruptedException("Đã dừng tải mô hình phục hồi nền.")
                        }
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        total += count
                        val denominator = if (expectedLength > 0) expectedLength else MODEL_BYTES
                        val percent = ((total * 100L) / denominator).toInt().coerceIn(0, 99)
                        onProgress(percent, "Đang tải mô hình phục hồi nền: ${formatBytes(total)}")
                    }
                    output.flush()
                }
            }
            check(partial.length() == MODEL_BYTES) {
                "Dung lượng mô hình không đúng: ${partial.length()} byte."
            }
            check(sha256(partial).equals(MODEL_SHA256, ignoreCase = true)) {
                "Mã kiểm tra SHA-256 của mô hình không khớp; đã hủy tệp tải."
            }
            check(partial.renameTo(modelFile)) { "Không thể lưu mô hình vào bộ nhớ ứng dụng." }
            onProgress(100, "Đã tải và xác minh mô hình LaMa.")
            return modelFile
        } catch (error: Throwable) {
            partial.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val MODEL_NAME = "lama_fp16w.onnx"
        const val MODEL_BYTES = 102_527_873L
        const val MODEL_SHA256 = "3000bc2ada170e1a4dc5b1926c9a7cefc3bf66892069cbf7e2a2736cb3ccf84a"
        const val MODEL_URL =
            "https://huggingface.co/AUXOUT-TEAM/agit-lama-inpainting/resolve/main/lama_fp16w.onnx"

        fun isValidModel(file: File): Boolean =
            file.isFile && file.length() == MODEL_BYTES &&
                runCatching { sha256File(file).equals(MODEL_SHA256, ignoreCase = true) }.getOrDefault(false)

        private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(256 * 1024).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    private fun formatBytes(value: Long): String =
        if (value >= 1024L * 1024L) "%.1f MB".format(value / (1024.0 * 1024.0))
        else "${value / 1024L} KB"

}
