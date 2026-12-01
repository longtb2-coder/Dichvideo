package com.longkaka.dichvideo

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Downloads pinned, checksum-verified VieNeu Turbo and SEA-G2P assets to private app storage. */
class VieNeuModelStore(context: Context) {
    data class Installed(
        val model: File,
        val dictionary: File,
        val referenceCodes: File,
        val speakerEmbedding: File,
        val voiceId: String,
        val voiceName: String
    )

    private val root = File(context.filesDir, "vieneu_turbo").apply {
        if (!exists()) check(mkdirs()) { "Không tạo được thư mục mô hình VieNeu." }
    }

    /** Fast local check; assets are checksum-verified when first downloaded. */
    fun isInstalled(voiceId: String = VieNeuVoiceCatalog.DEFAULT_ID): Boolean {
        val voice = VieNeuVoiceCatalog.find(voiceId)
        val voiceDir = File(root, "voices/${voice.id}")
        val model = File(root, MODEL_NAME)
        val dictionary = File(root, DICTIONARY_NAME)
        val codes = File(voiceDir, "ref_codes.txt")
        val embedding = File(voiceDir, "speaker.emb.txt")
        return model.isFile && model.length() == MODEL_BYTES &&
            dictionary.isFile && dictionary.length() == DICTIONARY_BYTES &&
            codes.isFile && codes.length() > 100L &&
            embedding.isFile && embedding.length() > 100L
    }

    fun ensureInstalled(
        voiceId: String = VieNeuVoiceCatalog.DEFAULT_ID,
        isCancelled: () -> Boolean = { false },
        progress: (Int, String) -> Unit = { _, _ -> }
    ): Installed = synchronized(INSTALL_LOCK) {
        val lockFile = File(root, ".install.lock")
        java.io.RandomAccessFile(lockFile, "rw").channel.use channelUse@ { channel ->
            // Do not block forever in FileChannel.lock(): a second worker/process
            // may own the install lock. Poll cancellably so the user can stop a
            // queued voice install instead of leaving an unresponsive foreground job.
            while (true) {
                if (isCancelled()) throw InterruptedException("Đã hủy chờ cài đặt VieNeu.")
                val fileLock = try {
                    channel.tryLock()
                } catch (_: java.nio.channels.OverlappingFileLockException) {
                    null
                }
                if (fileLock != null) {
                    val installed = fileLock.use {
                        if (isCancelled()) throw InterruptedException("Đã hủy cài đặt VieNeu.")
                        ensureInstalledLocked(voiceId, isCancelled, progress)
                    }
                    return@channelUse installed
                }
                Thread.sleep(250L)
            }
            error("Không thể lấy khóa cài đặt VieNeu.")
        }
    }

    private fun ensureInstalledLocked(
        voiceId: String,
        isCancelled: () -> Boolean,
        progress: (Int, String) -> Unit
    ): Installed {
        val voice = VieNeuVoiceCatalog.find(voiceId)
        val model = downloadVerified(
            MODEL_URL, File(root, MODEL_NAME), MODEL_BYTES, MODEL_SHA256,
            0, 72, "Mô hình VieNeu Turbo BF16"
        , isCancelled, progress)
        val dictionary = downloadVerified(
            DICTIONARY_URL, File(root, DICTIONARY_NAME), DICTIONARY_BYTES, DICTIONARY_SHA256,
            72, 94, "Từ điển SEA-G2P"
        , isCancelled, progress)
        val voiceDir = File(root, "voices/${voice.id}").apply {
            if (!exists()) check(mkdirs()) { "Không tạo được thư mục giọng ${voice.name}." }
        }
        val codesFile = File(voiceDir, "ref_codes.txt")
        val embeddingFile = File(voiceDir, "speaker.emb.txt")
        var codes = downloadVoice(voiceUrl(voice.id, "ref_codes.txt"), codesFile, isCancelled) { p ->
            progress(94 + p * 3 / 100, "Đang tải giọng ${voice.name}…")
        }
        var embedding = downloadVoice(voiceUrl(voice.id, "speaker.emb.txt"), embeddingFile, isCancelled) { p ->
            progress(97 + p * 2 / 100, "Đang tải thông số giọng ${voice.name}…")
        }
        try {
            validateVoice(codes, embedding)
        } catch (invalid: Exception) {
            codes.delete()
            embedding.delete()
            codes = downloadVoice(voiceUrl(voice.id, "ref_codes.txt"), codesFile, isCancelled) { }
            embedding = downloadVoice(voiceUrl(voice.id, "speaker.emb.txt"), embeddingFile, isCancelled) { }
            validateVoice(codes, embedding)
        }
        progress(100, "Đã tải và kiểm tra mô hình VieNeu Turbo cùng giọng ${voice.name}.")
        return Installed(model, dictionary, codes, embedding, voice.id, voice.name)
    }

    private fun downloadVerified(
        url: String, target: File, expectedBytes: Long, expectedSha: String,
        base: Int, span: Int, label: String, isCancelled: () -> Boolean,
        progress: (Int, String) -> Unit
    ): File {
        if (target.isFile && target.length() == expectedBytes && sha256(target) == expectedSha) return target
        target.delete()
        val part = File(target.parentFile, target.name + ".part")
        if (part.length() > expectedBytes) part.delete()
        var lastError: Exception? = null

        // Resume partial downloads: the BF16 model is large and mobile networks may drop.
        for (attempt in 1..4) {
            if (isCancelled()) throw InterruptedException("Đã hủy tải $label.")
            var connection: HttpURLConnection? = null
            try {
                val offset = part.length()
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30000
                    readTimeout = 90000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "DICHVIDEO-AI/1.1")
                    if (offset > 0L) setRequestProperty("Range", "bytes=$offset-")
                }
                connection.connect()
                val response = connection.responseCode
                check(response == HttpURLConnection.HTTP_OK || response == HttpURLConnection.HTTP_PARTIAL) {
                    "Không tải được $label (HTTP $response, lần $attempt/4)."
                }

                val append = if (offset > 0L && response == HttpURLConnection.HTTP_PARTIAL) {
                    val range = connection.getHeaderField("Content-Range")
                    val rangeStart = Regex("bytes\\s+(\\d+)-", RegexOption.IGNORE_CASE)
                        .find(range.orEmpty())?.groupValues?.getOrNull(1)?.toLongOrNull()
                    check(rangeStart == offset) {
                        "$label: máy chủ trả sai vị trí tiếp tục tải (đã có $offset byte, máy chủ bắt đầu $rangeStart)."
                    }
                    true
                } else {
                    if (offset > 0L) part.delete()
                    false
                }

                val initial = if (append) offset else 0L
                connection.inputStream.use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var received = initial
                        while (true) {
                            if (isCancelled()) throw InterruptedException("Đã hủy tải $label.")
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            received += count
                            if (received > expectedBytes) {
                                throw IllegalStateException("$label nhận vượt dung lượng dự kiến ($received/$expectedBytes byte).")
                            }
                            val percent = (received * 100 / expectedBytes).toInt().coerceIn(0, 100)
                            progress(base + percent * span / 100, "$label: $percent% • lần tải $attempt/4")
                        }
                        output.fd.sync()
                    }
                }

                check(part.length() == expectedBytes) {
                    "$label tải chưa đủ hoặc sai kích thước (${part.length()}/$expectedBytes byte, lần $attempt/4)."
                }
                check(sha256(part) == expectedSha) {
                    "$label tải đủ dung lượng nhưng không khớp SHA-256; đang tải lại."
                }
                check(part.renameTo(target)) { "Không thể hoàn tất lưu $label." }
                return target
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (part.length() >= expectedBytes || e.message?.contains("SHA-256") == true ||
                    e.message?.contains("vượt dung lượng") == true) {
                    part.delete()
                }
                if (attempt == 4) break
            } finally {
                connection?.disconnect()
            }
        }
        throw IllegalStateException(
            "Không tải hoàn chỉnh được $label sau 4 lần thử. Tệp tạm hiện có " + part.length() + "/" + expectedBytes + " byte. " +
                (lastError?.message ?: "Vui lòng thử lại khi mạng ổn định."),
            lastError
        )
    }

    private fun downloadVoice(
        url: String, target: File, isCancelled: () -> Boolean, progress: (Int) -> Unit
    ): File {
        if (target.isFile && target.length() > 100L) return target
        val part = File(target.parentFile, target.name + ".part")
        part.delete()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "DICHVIDEO-AI/1.0")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Không tải được dữ liệu giọng đọc (HTTP ${connection.responseCode})." }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var received = 0L
                    while (true) {
                        if (isCancelled()) throw InterruptedException("Đã hủy tải gói giọng đọc.")
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        received += count
                        progress(if (total > 0L) (received * 100 / total).toInt().coerceIn(0, 100) else 50)
                    }
                    output.fd.sync()
                }
            }
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            connection.disconnect()
        }
        check(part.length() > 100L) { "Tệp dữ liệu giọng đọc rỗng." }
        check(part.renameTo(target)) { "Không thể lưu dữ liệu giọng đọc." }
        return target
    }

    private fun validateVoice(codes: File, embedding: File) {
        val rows = codes.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
        check(rows.isNotEmpty() && rows.all { row ->
            row.trim().split(Regex("\\s+")).size == 16 &&
                row.trim().split(Regex("\\s+")).all { it.toIntOrNull() != null }
        }) { "Gói mã giọng đọc không đúng định dạng 16 mã mỗi dòng." }
        val values = embedding.readText(Charsets.UTF_8).trim()
            .split(Regex("[,\\s]+")).filter { it.isNotBlank() }
        check(values.size == 192 && values.all { it.toFloatOrNull()?.isFinite() == true }) {
            "Thông số giọng đọc không đủ 192 giá trị hợp lệ."
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        // All workers in this app share one install lock, preventing concurrent
        // sample/video jobs from downloading the same model and voice files twice.
        private val INSTALL_LOCK = Any()
        private const val REV = "61b85e3d937fbbacb387714180e8182823512523"
        private const val MODEL_NAME = "vieneu-v3-turbo-bf16.gguf"
        private const val MODEL_BYTES = 292024608L
        private const val MODEL_SHA256 = "74a8205a2fde0d3d32fedc7879135265079f80284a785f59b2ac8c4837793ad2"
        private const val DICTIONARY_NAME = "sea_g2p.bin"
        private const val DICTIONARY_BYTES = 62829820L
        private const val DICTIONARY_SHA256 = "4346e690d0711ebc5231e7a42c5c88aaf6e40377e894b4617c018fd81c6f4096"
        private const val MODEL_URL = "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/$REV/gguf/$MODEL_NAME"
        private const val DICTIONARY_URL = "https://github.com/pnnbao97/sea-g2p/releases/download/v0.11.0/$DICTIONARY_NAME"
        private const val VOICE_BASE = "https://huggingface.co/pnnbao-ump/VieNeu-TTS-v3-Turbo/resolve/$REV/gguf/voices/"

        private fun voiceUrl(id: String, file: String): String = "$VOICE_BASE$id/$file"
    }
}
