package com.longkaka.dichvideo

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Checks public GitHub Releases and downloads the APK attached to the latest release. */
class AppUpdater(private val context: Context) {
    sealed class Result {
        data class UpdateAvailable(val version: String, val apkUrl: String, val notes: String) : Result()
        data object UpToDate : Result()
        data class Error(val message: String) : Result()
    }

    fun check(callback: (Result) -> Unit) {
        Thread {
            try {
                val connection = (URL(RELEASE_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "DICHVIDEO-Android-Updater")
                }
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("GitHub trả mã HTTP $code")
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val tag = json.optString("tag_name").removePrefix("v")
                val assetList = json.optJSONArray("assets") ?: throw IllegalStateException("Release chưa đính kèm APK")
                var apkUrl: String? = null
                for (i in 0 until assetList.length()) {
                    val asset = assetList.getJSONObject(i)
                    if (asset.optString("name").equals(APK_NAME, ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url")
                        break
                    }
                }
                val downloadUrl = apkUrl ?: throw IllegalStateException("Không tìm thấy $APK_NAME trong GitHub Release")
                val current = BuildConfig.VERSION_NAME.substringBefore("-")
                val newer = compareVersions(tag, current) > 0
                callback(if (newer) Result.UpdateAvailable(tag, downloadUrl, json.optString("body", "Có bản cập nhật mới.")) else Result.UpToDate)
                connection.disconnect()
            } catch (e: Exception) {
                callback(Result.Error(e.message ?: "Lỗi kết nối"))
            }
        }.start()
    }

    fun downloadAndInstall(url: String, callback: (String) -> Unit) {
        try {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle("DICHVIDEO AI - cập nhật")
                .setDescription("Đang tải bản cập nhật ứng dụng")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, APK_NAME)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
            val downloadId = manager.enqueue(request)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) != downloadId) return
                    try {
                        val uri = manager.getUriForDownloadedFile(downloadId)
                            ?: throw IllegalStateException("Tải APK không thành công")
                        val install = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(install)
                        callback("Đã tải xong. Android đang mở trình cài đặt; xác nhận Cài đặt để cập nhật.")
                    } catch (e: Exception) {
                        callback("Không mở được trình cài đặt: ${e.message}")
                    }
                    try { context.unregisterReceiver(this) } catch (_: Exception) { }
                }
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_NOT_EXPORTED)
            callback("Đã bắt đầu tải APK. Bạn có thể xem tiến độ trong thông báo Android.")
        } catch (e: Exception) {
            callback("Không thể tải bản cập nhật: ${e.message}")
        }
    }

    private fun compareVersions(a: String, b: String): Int {
        val left = Regex("\\d+").findAll(a).map { it.value.toIntOrNull() ?: 0 }.toList()
        val right = Regex("\\d+").findAll(b).map { it.value.toIntOrNull() ?: 0 }.toList()
        for (i in 0 until maxOf(left.size, right.size)) {
            val x = left.getOrElse(i) { 0 }
            val y = right.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    companion object {
        private const val RELEASE_API = "https://api.github.com/repos/longtb2-coder/Dichvideo/releases/latest"
        private const val APK_NAME = "DICHVIDEO.apk"
    }
}
