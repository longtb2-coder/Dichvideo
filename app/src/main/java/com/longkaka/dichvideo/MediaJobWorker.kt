package com.longkaka.dichvideo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.Worker
import androidx.work.WorkerParameters

/** Durable foreground entry point for long-running user-requested media operations. */
class MediaJobWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val action = inputData.getString(KEY_ACTION) ?: return Result.failure()
        return try {
            setForegroundAsync(foregroundInfo("Đang xử lý video…")).get()
            when (action) {
                ACTION_OCR_BATCH -> runBatchOcr(readUriStrings())
                ACTION_SPLIT -> runSplit()
                ACTION_MERGE -> runMerge(inputData.getStringArray(KEY_URIS)?.toList() ?: emptyList())
                else -> return Result.failure()
            }
            Result.success(Data.Builder().putString("message", "Tác vụ nền đã hoàn tất.").build())
        } catch (e: Exception) {
            Result.failure(Data.Builder().putString("error", e.message ?: "Tác vụ nền thất bại").build())
        }
    }

    private fun readUriStrings(): List<String> {
        val manifestId = inputData.getString(KEY_MANIFEST_ID)
        return if (!manifestId.isNullOrBlank()) MediaJobManifestStore.read(applicationContext, manifestId)
        else inputData.getStringArray(KEY_URIS)?.toList() ?: emptyList()
    }

    private fun runBatchOcr(uriStrings: List<String>) {
        require(uriStrings.isNotEmpty()) { "Chưa chọn tập phim." }
        uriStrings.forEachIndexed { index, raw ->
            if (isStopped) throw InterruptedException("Tác vụ đã bị dừng.")
            val uri = Uri.parse(raw)
            var lastProgressStep = -1
            val result = FrameTextScanner(applicationContext).scan(uri) { percent, message ->
                val overall = ((index * 100 + percent) / uriStrings.size).coerceIn(0, 100)
                val step = percent / 4
                if (step != lastProgressStep) {
                    lastProgressStep = step
                    setProgressAsync(Data.Builder().putInt("progress", overall)
                        .putString("message", "Tập ${index + 1}/${uriStrings.size}: $message").build())
                    setForegroundAsync(foregroundInfo("Tập ${index + 1}/${uriStrings.size} • $percent%"))
                }
            }
            setProgressAsync(Data.Builder().putInt("progress", ((index + 1) * 100 / uriStrings.size))
                .putString("message", "Đã quét ${index + 1}/${uriStrings.size} tập • ${result.reportFile.name}").build())
        }
    }

    private fun runSplit() {
        val uri = inputData.getString(KEY_URI)?.let(Uri::parse) ?: error("Thiếu video nguồn.")
        val start = inputData.getLong(KEY_START_MS, -1L)
        val end = inputData.getLong(KEY_END_MS, -1L)
        val result = VideoClipProcessor(applicationContext).split(uri, start, end)
        setProgressAsync(Data.Builder().putInt("progress", 100).putString("message", "Đã tách: ${result.file.name}").build())
    }

    private fun runMerge(uriStrings: List<String>) {
        require(uriStrings.size >= 2) { "Chọn ít nhất hai clip." }
        val result = VideoClipProcessor(applicationContext).merge(uriStrings.map(Uri::parse))
        setProgressAsync(Data.Builder().putInt("progress", 100).putString("message", "Đã ghép: ${result.file.name}").build())
    }

    private fun foregroundInfo(text: String): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "DICHVIDEO xử lý nền", NotificationManager.IMPORTANCE_LOW))
        }
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("DICHVIDEO AI đang chạy")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        const val KEY_ACTION = "job_action"
        const val KEY_URIS = "job_uris"
        const val KEY_MANIFEST_ID = "job_manifest_id"
        const val KEY_URI = "job_uri"
        const val KEY_START_MS = "start_ms"
        const val KEY_END_MS = "end_ms"
        const val ACTION_OCR_BATCH = "ocr_batch"
        const val ACTION_SPLIT = "split"
        const val ACTION_MERGE = "merge"
        private const val CHANNEL = "dichvideo_media_jobs"
        private const val NOTIFICATION_ID = 4701
    }
}
