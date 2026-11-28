package com.longkaka.dichvideo

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Free, on-device Chinese-to-Vietnamese translation for OCR text; does not translate speech. */
class OnDeviceTextTranslator(context: Context) {
    private val translator = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.CHINESE)
            .setTargetLanguage(TranslateLanguage.VIETNAMESE)
            .build()
    )

    fun translateReport(file: File, onProgress: (Int, String) -> Unit): Int {
        try {
            Tasks.await(translator.downloadModelIfNeeded())
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val detections = root.optJSONArray("detections") ?: JSONArray()
            val tracks = root.optJSONArray("tracks") ?: JSONArray()
            val cache = linkedMapOf<String, String>()
            fun translate(text: String): String {
                val value = text.trim()
                if (value.isEmpty()) return ""
                return cache.getOrPut(value) {
                    Tasks.await(translator.translate(value)).trim()
                }
            }
            val total = detections.length() + tracks.length()
            var done = 0
            for (i in 0 until detections.length()) {
                val item = detections.getJSONObject(i)
                item.put("translatedText", translate(item.optString("text")))
                done++
                onProgress(if (total == 0) 100 else done * 100 / total, "Đang dịch vùng chữ $done/$total")
            }
            for (i in 0 until tracks.length()) {
                val item = tracks.getJSONObject(i)
                item.put("translatedText", translate(item.optString("text")))
                done++
                onProgress(if (total == 0) 100 else done * 100 / total, "Đang dịch nội dung $done/$total")
            }
            root.put("translation", JSONObject()
                .put("sourceLanguage", "zh")
                .put("targetLanguage", "vi")
                .put("engine", "ML Kit on-device")
                .put("note", "Dịch chữ nhận diện trong hình; chưa phải lời thoại.")
                .put("translatedItems", cache.size))
            file.writeText(root.toString(2), Charsets.UTF_8)
            return cache.size
        } finally {
            translator.close()
        }
    }
}
