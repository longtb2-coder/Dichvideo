package com.longkaka.dichvideo

import android.content.Context
import org.json.JSONObject

data class VoiceSubtitleSettings(
    val voiceMode: VoiceMode = VoiceMode.SINGLE_NARRATOR,
    val voiceId: String = VieNeuVoiceCatalog.DEFAULT_ID,
    val subtitleMode: SubtitleMode = SubtitleMode.SMART_HYBRID,
    val originalAudioPercent: Int = 20,
    val vietnameseVoicePercent: Int = 100,
    val backgroundMusicPercent: Int = 25
)

object VoiceSubtitleSettingsStore {
    private const val PREFS = "dichvideo_voice_subtitle"

    fun load(context: Context): VoiceSubtitleSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return VoiceSubtitleSettings(
            voiceMode = runCatching { VoiceMode.valueOf(p.getString("voice_mode", null) ?: "") }
                .getOrDefault(VoiceMode.SINGLE_NARRATOR),
            voiceId = VieNeuVoiceCatalog.find(p.getString("voice_id", VieNeuVoiceCatalog.DEFAULT_ID) ?: VieNeuVoiceCatalog.DEFAULT_ID).id,
            subtitleMode = runCatching { SubtitleMode.valueOf(p.getString("subtitle_mode", null) ?: "") }
                .getOrDefault(SubtitleMode.SMART_HYBRID),
            originalAudioPercent = p.getInt("original_audio", 20).coerceIn(0, 100),
            vietnameseVoicePercent = p.getInt("vietnamese_voice", 100).coerceIn(0, 100),
            backgroundMusicPercent = p.getInt("background_music", 25).coerceIn(0, 100)
        )
    }

    fun profileJson(context: Context): String {
        val settings = load(context)
        return JSONObject()
            .put("profileVersion", 1)
            .put("voiceMode", settings.voiceMode.name)
            .put("subtitleMode", settings.subtitleMode.name)
            .put("originalAudioPercent", settings.originalAudioPercent)
            .put("vietnameseVoicePercent", settings.vietnameseVoicePercent)
            .put("backgroundMusicPercent", settings.backgroundMusicPercent)
            .put("textRemovalMode", "REVIEW")
            .put("textRemovalQuality", "HIGH")
            .put("processingMode", "HYBRID")
            .toString()
    }

    fun save(context: Context, settings: VoiceSubtitleSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("voice_mode", settings.voiceMode.name)
            .putString("voice_id", VieNeuVoiceCatalog.find(settings.voiceId).id)
            .putString("subtitle_mode", settings.subtitleMode.name)
            .putInt("original_audio", settings.originalAudioPercent.coerceIn(0, 100))
            .putInt("vietnamese_voice", settings.vietnameseVoicePercent.coerceIn(0, 100))
            .putInt("background_music", settings.backgroundMusicPercent.coerceIn(0, 100))
            .apply()
    }
}
