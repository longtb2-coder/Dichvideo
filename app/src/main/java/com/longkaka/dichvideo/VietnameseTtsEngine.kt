package com.longkaka.dichvideo

import android.content.Context
import java.io.Closeable
import java.io.File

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
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "Nội dung giọng đọc đang trống." }
        require(cleanText.length <= 1200) { "Câu thoại quá dài; hãy chia nhỏ trước khi tạo giọng." }
        output.parentFile?.let { if (!it.exists()) check(it.mkdirs()) }
        output.delete()
        val error = nativeSynthesize(
            installed.model.absolutePath,
            installed.dictionary.absolutePath,
            installed.referenceCodes.absolutePath,
            installed.speakerEmbedding.absolutePath,
            "$nativeLibraryDirectory/libsea_g2p_rs.so",
            cleanText,
            output.absolutePath,
            4
        )
        check(error.isNullOrBlank()) { error ?: "Không tạo được giọng VieNeu Turbo." }
        check(output.isFile && output.length() > 16000L) { "VieNeu không tạo được tệp WAV hợp lệ." }
        return output
    }

    private external fun nativeSynthesize(
        modelPath: String,
        dictionaryPath: String,
        referenceCodesPath: String,
        speakerEmbeddingPath: String,
        g2pLibraryPath: String,
        text: String,
        outputPath: String,
        threads: Int
    ): String?

    override fun close() = Unit
}
