package com.longkaka.dichvideo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Stores long lists of selected content URIs outside WorkManager's 10 KB Data payload. */
object MediaJobManifestStore {
    fun save(context: Context, uris: List<String>): String {
        require(uris.isNotEmpty()) { "Danh sách video trống." }
        val id = UUID.randomUUID().toString()
        val directory = File(context.filesDir, "media_job_manifests").apply {
            if (!exists() && !mkdirs()) throw IllegalStateException("Không tạo được thư mục manifest tác vụ.")
        }
        val target = File(directory, "$id.json")
        val temp = File(directory, "$id.tmp")
        val items = JSONArray()
        uris.forEach { items.put(it) }
        temp.writeText(JSONObject().put("schemaVersion", 1).put("uris", items).toString(), Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IllegalStateException("Không lưu được danh sách video cho tác vụ nền.")
        }
        return id
    }

    fun read(context: Context, id: String): List<String> {
        require(id.matches(Regex("[0-9a-fA-F-]{36}"))) { "ID manifest không hợp lệ." }
        val file = File(File(context.filesDir, "media_job_manifests"), "$id.json")
        require(file.isFile) { "Không tìm thấy danh sách tập đã lưu." }
        val array = JSONObject(file.readText(Charsets.UTF_8)).getJSONArray("uris")
        return (0 until array.length()).map { array.getString(it) }
    }
}
