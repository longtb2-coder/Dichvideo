#include <jni.h>
#include <audiocpp.h>
#include <cstdio>
#include <cstdint>
#include <string>
#include <vector>
#include <sys/stat.h>

namespace {
std::string from_jstring(JNIEnv *env, jstring value) {
    if (!value) return {};
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}
void write_u16(FILE *file, uint16_t value) {
    const uint8_t bytes[2] = {static_cast<uint8_t>(value), static_cast<uint8_t>(value >> 8)};
    std::fwrite(bytes, 1, sizeof(bytes), file);
}
void write_u32(FILE *file, uint32_t value) {
    const uint8_t bytes[4] = {static_cast<uint8_t>(value), static_cast<uint8_t>(value >> 8),
                              static_cast<uint8_t>(value >> 16), static_cast<uint8_t>(value >> 24)};
    std::fwrite(bytes, 1, sizeof(bytes), file);
}
bool write_wav(const std::string &path, const float *samples, size_t frames, int rate, int channels) {
    if (!samples || frames == 0 || rate <= 0 || channels <= 0 || channels > 2) return false;
    const uint64_t bytes64 = static_cast<uint64_t>(frames) * channels * 2;
    if (bytes64 > 0xffffffffULL - 36) return false;
    FILE *file = std::fopen(path.c_str(), "wb");
    if (!file) return false;
    const uint32_t bytes = static_cast<uint32_t>(bytes64);
    std::fwrite("RIFF", 1, 4, file); write_u32(file, 36 + bytes);
    std::fwrite("WAVEfmt ", 1, 8, file); write_u32(file, 16);
    write_u16(file, 1); write_u16(file, static_cast<uint16_t>(channels));
    write_u32(file, static_cast<uint32_t>(rate));
    write_u32(file, static_cast<uint32_t>(rate * channels * 2));
    write_u16(file, static_cast<uint16_t>(channels * 2)); write_u16(file, 16);
    std::fwrite("data", 1, 4, file); write_u32(file, bytes);
    for (size_t i = 0; i < frames * static_cast<size_t>(channels); ++i) {
        float sample = samples[i];
        if (sample > 1.0f) sample = 1.0f;
        if (sample < -1.0f) sample = -1.0f;
        const auto pcm = static_cast<int16_t>(sample < 0 ? sample * 32768.0f : sample * 32767.0f);
        write_u16(file, static_cast<uint16_t>(pcm));
    }
    const bool flushed = std::fflush(file) == 0;
    const bool closed = std::fclose(file) == 0;
    return flushed && closed;
}
std::string last_error(const char *where) {
    const char *detail = audiocpp_last_error();
    return std::string(where) + (detail && *detail ? std::string(": ") + detail : "");
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_longkaka_dichvideo_VietnameseTtsEngine_nativeSynthesizeBatch(
    JNIEnv *env, jobject, jstring model_path, jstring dictionary_path, jstring codes_path,
    jstring embedding_path, jstring g2p_library_path, jobjectArray texts, jstring output_dir, jint threads) {
    const std::string model = from_jstring(env, model_path);
    const std::string dictionary = from_jstring(env, dictionary_path);
    const std::string codes = from_jstring(env, codes_path);
    const std::string embedding = from_jstring(env, embedding_path);
    const std::string g2p_library = from_jstring(env, g2p_library_path);
    const std::string directory = from_jstring(env, output_dir);
    if (model.empty() || dictionary.empty() || codes.empty() || embedding.empty() ||
        g2p_library.empty() || directory.empty() || !texts) {
        return env->NewStringUTF("Thiếu đường dẫn mô hình, từ điển, gói giọng hoặc văn bản.");
    }
    const jsize count = env->GetArrayLength(texts);
    if (count <= 0 || count > 2000) return env->NewStringUTF("Danh sách câu thoại không hợp lệ.");

    audiocpp_registry *registry = nullptr;
    audiocpp_model *loaded_model = nullptr;
    audiocpp_session *session = nullptr;
    audiocpp_options *session_options = nullptr;
    std::string error;
    auto fail = [&](const char *step) {
        error = last_error(step);
    };

    if ((audiocpp_abi_version() >> 16) != AUDIOCPP_ABI_VERSION_MAJOR) {
        error = "Phiên bản giao diện audio.cpp không tương thích.";
        goto cleanup;
    }
    if (audiocpp_registry_create(nullptr, &registry) != AUDIOCPP_OK) {
        fail("Không khởi tạo được bộ nạp mô hình"); goto cleanup;
    }
    {
        audiocpp_model_config config = {"vieneu_v3_turbo", nullptr, nullptr, nullptr};
        if (audiocpp_model_load(registry, model.c_str(), &config, nullptr, &loaded_model) != AUDIOCPP_OK) {
            fail("Không nạp được mô hình VieNeu Turbo BF16"); goto cleanup;
        }
    }
    session_options = audiocpp_options_create();
    if (!session_options) { error = "Không cấp phát được tùy chọn SEA-G2P."; goto cleanup; }
    if (audiocpp_options_set(session_options, "vieneu_v3_turbo.g2p_library", g2p_library.c_str()) != AUDIOCPP_OK ||
        audiocpp_options_set(session_options, "vieneu_v3_turbo.g2p_dict_file", dictionary.c_str()) != AUDIOCPP_OK) {
        fail("Không cấu hình được SEA-G2P"); goto cleanup;
    }
    {
        audiocpp_backend_config backend = {"cpu", 0, threads > 0 ? threads : 4};
        if (audiocpp_session_create(loaded_model, "tts", "offline", &backend,
                                    session_options, &session) != AUDIOCPP_OK) {
            fail("Không tạo được phiên đọc VieNeu"); goto cleanup;
        }
    }
    {
        struct stat info {};
        if (stat(directory.c_str(), &info) != 0 || !S_ISDIR(info.st_mode)) {
            error = "Thư mục lưu WAV không tồn tại."; goto cleanup;
        }
    }
    for (jsize index = 0; index < count; ++index) {
        jstring text_value = static_cast<jstring>(env->GetObjectArrayElement(texts, index));
        const std::string input_text = from_jstring(env, text_value);
        if (text_value) env->DeleteLocalRef(text_value);
        if (input_text.empty()) { error = "Có câu thoại trống trong danh sách."; break; }
        audiocpp_request *request = audiocpp_request_create();
        audiocpp_result *result = nullptr;
        if (!request) { error = "Không tạo được yêu cầu đọc."; break; }
        const bool request_ok =
            audiocpp_request_set_text(request, input_text.c_str(), "vi") == AUDIOCPP_OK &&
            audiocpp_request_set_option(request, "reference_codes_file", codes.c_str()) == AUDIOCPP_OK &&
            audiocpp_request_set_option(request, "speaker_embedding_file", embedding.c_str()) == AUDIOCPP_OK;
        if (!request_ok) {
            fail("Không thiết lập được câu đọc và gói giọng");
            audiocpp_request_free(request);
            break;
        }
        if (audiocpp_session_run(session, request, &result) != AUDIOCPP_OK) {
            fail("VieNeu Turbo không tạo được âm thanh");
            audiocpp_request_free(request);
            break;
        }
        const float *samples = nullptr;
        size_t frames = 0;
        int sample_rate = 0, channels = 0;
        char filename[64];
        std::snprintf(filename, sizeof(filename), "/sentence_%04d.wav", static_cast<int>(index + 1));
        const std::string output = directory + filename;
        const bool audio_ok = audiocpp_result_audio(result, &samples, &frames, &sample_rate, &channels) == AUDIOCPP_OK &&
                              write_wav(output, samples, frames, sample_rate, channels);
        audiocpp_result_free(result);
        audiocpp_request_free(request);
        if (!audio_ok) { error = "Không ghi được WAV cho câu thoại số " + std::to_string(index + 1); break; }
    }

cleanup:
    audiocpp_session_free(session);
    audiocpp_options_free(session_options);
    audiocpp_model_free(loaded_model);
    audiocpp_registry_free(registry);
    return error.empty() ? nullptr : env->NewStringUTF(error.c_str());
}
