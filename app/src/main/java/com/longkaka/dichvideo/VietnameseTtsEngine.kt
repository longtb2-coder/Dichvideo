package com.longkaka.dichvideo

import android.content.Context
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/** VieNeu Turbo BF16 on-device TTS through the bundled audio.cpp and SEA-G2P C ABIs. */
class VietnameseTtsEngine(
    context: Context,
    private val installed: VieNeuModelStore.Installed
) : Closeable {
    private val nativeLibraryDirectory = context.applicationInfo.nativeLibraryDir

    init {
        check(File(nativeLibraryDirectory, "libaudiocpp.so").isFile) {
            "Ứng dụng chưa có thư viện VieNeu Turbo. Hãy cập nhật bản ứng dụng mới."
        }
        check(File(nativeLibraryDirectory, "libsea_g2p_rs.so").isFile) {
            "Ứng dụng chưa có thư viện chuyển văn bản SEA-G2P."
        }
        System.loadLibrary("sea_g2p_rs")
        System.loadLibrary("audiocpp")
        System.loadLibrary("vieneu_jni")
    }

    fun synthesizeToFile(text: String, output: File): File {
        val files = synthesizeSentences(listOf(text), output.parentFile ?: output.absoluteFile.parentFile!!)
        val generated = files.single()
        if (generated != output) {
            check(generated.renameTo(output)) { "Không thể đổi tên tệp WAV giọng đọc." }
        }
        return output
    }

    /** One native model/session is reused for the whole batch; each sentence gets its own WAV. */
    fun synthesizeSentences(sentences: List<String>, outputDirectory: File): List<File> {
        val clean = sentences.map { it.trim() }
        require(clean.isNotEmpty() && clean.size <= 2000) { "Danh sách câu thoại không hợp lệ." }
        require(clean.all { it.isNotEmpty() && it.length <= 1200 }) {
            "Có câu thoại trống hoặc quá dài; hãy chia câu trước khi tạo giọng."
        }
        if (!outputDirectory.exists()) check(outputDirectory.mkdirs()) { "Không tạo được thư mục WAV." }
        val output = nativeSynthesizeBatch(
            installed.model.absolutePath,
            installed.dictionary.absolutePath,
            installed.referenceCodes.absolutePath,
            installed.speakerEmbedding.absolutePath,
            "$nativeLibraryDirectory/libsea_g2p_rs.so",
            clean.toTypedArray(),
            outputDirectory.absolutePath,
            4
        )
        check(output.isNullOrBlank()) { output ?: "Không tạo được giọng VieNeu Turbo." }
        val files = clean.indices.map { index -> File(outputDirectory, "sentence_%04d.wav".format(index + 1)) }
        files.forEachIndexed { index, file ->
            check(file.isFile && file.length() > 16000L) { "WAV câu ${index + 1} không hợp lệ." }
            readWavDurationMs(file)
        }
        return files
    }

    fun readWavDurationMs(file: File): Long {
        RandomAccessFile(file, "r").use { wav ->
            require(wav.length() >= 44L) { "Tệp WAV quá ngắn." }
            wav.seek(22)
            val channels = Short.reverseBytes(wav.readShort()).toInt()
            val sampleRate = Integer.reverseBytes(wav.readInt())
            wav.seek(40)
            val dataBytes = Integer.reverseBytes(wav.readInt()).toLong() and 0xffffffffL
            require(channels in 1..2 && sampleRate > 0 && dataBytes > 0L) { "Thông tin WAV không hợp lệ." }
            return dataBytes * 1000L / (sampleRate.toLong() * channels * 2L)
        }
    }

    private external fun nativeSynthesizeBatch(
        modelPath: String,
        dictionaryPath: String,
        referenceCodesPath: String,
        speakerEmbeddingPath: String,
        g2pLibraryPath: String,
        texts: Array<String>,
        outputDirectory: String,
        threads: Int
    ): String?

    override fun close() = Unit
}
