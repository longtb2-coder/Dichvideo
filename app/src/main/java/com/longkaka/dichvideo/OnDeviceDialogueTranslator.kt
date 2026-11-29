package com.longkaka.dichvideo

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

/** Translates recognized spoken Chinese, independently from the on-screen OCR track. */
class OnDeviceDialogueTranslator(context: Context) {
    private val translator = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.CHINESE)
            .setTargetLanguage(TranslateLanguage.VIETNAMESE)
            .build()
    )

    fun translate(sentences: List<RawSpeechSentence>,
                  onProgress: (Int, String) -> Unit = { _, _ -> }): List<TimedDialogueSegment> {
        try {
            Tasks.await(translator.downloadModelIfNeeded())
            val cache = mutableMapOf<String, String>()
            return sentences.mapIndexedNotNull { index, sentence ->
                val source = sentence.text.trim()
                if (source.isEmpty()) return@mapIndexedNotNull null
                val translated = cache.getOrPut(source) {
                    Tasks.await(translator.translate(source)).trim()
                }
                onProgress((index + 1) * 100 / sentences.size.coerceAtLeast(1),
                    "Đang dịch lời thoại ${index + 1}/${sentences.size}")
                if (translated.isBlank()) null else TimedDialogueSegment(
                    id = sentence.id,
                    startMs = sentence.startMs,
                    endMs = sentence.endMs.coerceAtLeast(sentence.startMs + 250L),
                    sourceText = source,
                    translatedText = translated,
                    contentType = DialogueContentType.SPOKEN_DIALOGUE
                )
            }
        } finally {
            translator.close()
        }
    }
}
