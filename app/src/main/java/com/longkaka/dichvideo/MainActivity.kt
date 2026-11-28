package com.longkaka.dichvideo

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.content.ContentResolver
import android.database.Cursor
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var updateButton: Button
    private lateinit var progress: ProgressBar
    private lateinit var updater: AppUpdater
    private lateinit var selectedVideo: TextView
    private lateinit var scanButton: Button
    private lateinit var scanResultText: TextView
    private var currentVideoUri: Uri? = null
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private val mergePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.size >= 2) startMerge(uris)
        else if (uris.isNotEmpty()) status.text = "Hãy chọn ít nhất hai clip để ghép."
    }
    private val batchScanPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) startBatchOcr(uris)
    }
    private val videoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            currentVideoUri = uri
            getSharedPreferences("dichvideo", MODE_PRIVATE).edit().putString("video_uri", uri.toString()).apply()
            showVideo(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updater = AppUpdater(this)
        buildUi()
        observeBackgroundQueue()
        checkUpdate(silent = true)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(36), dp(24), dp(24))
            setBackgroundColor(0xFF101820.toInt())
        }
        val title = TextView(this).apply {
            text = "DICHVIDEO AI"
            textSize = 28f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Ba mô-đun độc lập: Dịch video • Tách video • Ghép video"
            textSize = 15f
            setTextColor(0xFFB8C7D9.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(28))
        }
        status = TextView(this).apply {
            text = "Đang khởi tạo…"
            textSize = 16f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(18))
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = android.view.View.GONE
            isIndeterminate = true
        }
        updateButton = Button(this).apply {
            text = "Kiểm tra cập nhật"
            setOnClickListener { checkUpdate(silent = false) }
        }
        val pickVideoButton = Button(this).apply {
            text = "Chọn video cho mô-đun Dịch video"
            setOnClickListener { videoPicker.launch(arrayOf("video/*")) }
        }
        selectedVideo = TextView(this).apply {
            text = "Chưa chọn video"
            textSize = 14f
            setTextColor(0xFFB8C7D9.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(8))
        }
        scanButton = Button(this).apply {
            text = "Dịch video · Bước hiện có: Quét chữ Trung Quốc (OCR)"
            setOnClickListener { startChineseOcrScan() }
        }
        scanResultText = TextView(this).apply {
            text = "Chưa có kết quả quét"
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }
        val info = TextView(this).apply {
            text = "Tách/ghép có xử lý remux trên thiết bị với định dạng tương thích. Dịch video chưa có xóa chữ, giọng Việt hoặc xuất bản dịch."
            textSize = 13f
            setTextColor(0xFF9FB0C0.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(28), 0, 0)
        }
        root.addView(title, matchWrap())
        root.addView(subtitle, matchWrap())
        root.addView(status, matchWrap())
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)))
        root.addView(pickVideoButton, matchWrap().apply { topMargin = dp(10) })
        root.addView(selectedVideo, matchWrap())
        root.addView(scanButton, matchWrap().apply { topMargin = dp(10) })
        val batchScanButton = Button(this).apply {
            text = "Quét OCR nhiều tập (chuẩn bị dịch hàng loạt)"
            setOnClickListener { batchScanPicker.launch(arrayOf("video/*")) }
        }
        root.addView(batchScanButton, matchWrap().apply { topMargin = dp(8) })
        root.addView(scanResultText, matchWrap())
        val splitModuleButton = Button(this).apply {
            text = "Tách video"
            setOnClickListener { showSplitDialog() }
        }
        val mergeModuleButton = Button(this).apply {
            text = "Ghép video"
            setOnClickListener { mergePicker.launch(arrayOf("video/*")) }
        }
        root.addView(splitModuleButton, matchWrap().apply { topMargin = dp(10) })
        root.addView(mergeModuleButton, matchWrap().apply { topMargin = dp(10) })
        root.addView(updateButton, matchWrap().apply { topMargin = dp(18) })
        root.addView(info, matchWrap())
        setContentView(root)
        getSharedPreferences("dichvideo", MODE_PRIVATE).getString("video_uri", null)?.let { saved ->
            try { currentVideoUri = Uri.parse(saved); showVideo(currentVideoUri!!) } catch (_: Exception) { }
        }
    }

    private fun showSplitDialog() {
        val uri = currentVideoUri
        if (uri == null) {
            status.text = "Trước tiên hãy chọn video, sau đó bấm Tách video."
            videoPicker.launch(arrayOf("video/*"))
            return
        }
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val start = EditText(this).apply {
            hint = "Điểm bắt đầu (giây)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText("0")
        }
        val end = EditText(this).apply {
            hint = "Điểm kết thúc (giây)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        fields.addView(start, matchWrap())
        fields.addView(end, matchWrap())
        AlertDialog.Builder(this)
            .setTitle("Tách video thành một đoạn")
            .setMessage("Nhập thời gian bằng giây. Cắt trực tiếp bắt đầu ở keyframe gần trước mốc để giữ khả năng phát.")
            .setView(fields)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Cắt và lưu") { _, _ ->
                val from = start.text.toString().toDoubleOrNull()
                val to = end.text.toString().toDoubleOrNull()
                if (from == null || to == null || from < 0 || to <= from) {
                    status.text = "Mốc thời gian không hợp lệ."
                } else startSplit(uri, (from * 1000).toLong(), (to * 1000).toLong())
            }.show()
    }

    private fun startSplit(uri: Uri, startMs: Long, endMs: Long) {
        enqueueBackgroundJob(
            Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_SPLIT)
                .putString(MediaJobWorker.KEY_URI, uri.toString())
                .putLong(MediaJobWorker.KEY_START_MS, startMs)
                .putLong(MediaJobWorker.KEY_END_MS, endMs).build(),
            "Đã đưa tác vụ tách video vào hàng đợi nền. Bạn có thể chuyển ứng dụng."
        )
    }

    private fun startMerge(uris: List<Uri>) {
        if (uris.size < 2) {
            status.text = "Chọn ít nhất hai clip."
            return
        }
        uris.forEach { uri ->
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        }
        enqueueBackgroundJob(
            Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_MERGE)
                .putStringArray(MediaJobWorker.KEY_URIS, uris.map { it.toString() }.toTypedArray()).build(),
            "Đã đưa ghép ${uris.size} clip vào hàng đợi nền theo thứ tự chọn."
        )
    }

    private fun startBatchOcr(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach { uri ->
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        }
        enqueueBackgroundJob(
            Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_OCR_BATCH)
                .putStringArray(MediaJobWorker.KEY_URIS, uris.map { it.toString() }.toTypedArray()).build(),
            "Đã đưa quét OCR ${uris.size} tập vào hàng đợi nền. Chuyển ứng dụng không làm mất tác vụ."
        )
    }

    private fun observeBackgroundQueue() {
        WorkManager.getInstance(applicationContext)
            .getWorkInfosByTagLiveData("dichvideo_media_job")
            .observe(this) { infos ->
                val active = infos.firstOrNull { it.state == androidx.work.WorkInfo.State.RUNNING || it.state == androidx.work.WorkInfo.State.ENQUEUED }
                if (active != null) {
                    progress.visibility = android.view.View.VISIBLE
                    if (active.state == androidx.work.WorkInfo.State.RUNNING) {
                        progress.isIndeterminate = false
                        progress.progress = active.progress.getInt("progress", 0)
                        status.text = active.progress.getString("message") ?: "Tác vụ đang chạy dưới nền…"
                    } else {
                        progress.isIndeterminate = true
                        status.text = "Tác vụ đã lưu trong hàng đợi; Android sẽ chạy khi điều kiện phù hợp."
                    }
                }
            }
    }

    private fun enqueueBackgroundJob(data: Data, message: String) {
        val request = OneTimeWorkRequestBuilder<MediaJobWorker>()
            .setInputData(data)
            .addTag("dichvideo_media_job")
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork("dichvideo_media_queue", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        status.text = message
        scanResultText.text = "Tác vụ được lưu trong hàng đợi Android. Theo dõi thông báo DICHVIDEO AI; mở lại app để tiếp tục quản lý."
        progress.visibility = android.view.View.VISIBLE
        progress.isIndeterminate = true
        WorkManager.getInstance(applicationContext).getWorkInfoByIdLiveData(request.id).observe(this) { info ->
            if (info == null) return@observe
            when (info.state) {
                androidx.work.WorkInfo.State.RUNNING -> {
                    progress.isIndeterminate = false
                    progress.progress = info.progress.getInt("progress", 0)
                    status.text = info.progress.getString("message") ?: "DICHVIDEO AI đang xử lý nền…"
                }
                androidx.work.WorkInfo.State.SUCCEEDED -> {
                    progress.visibility = android.view.View.GONE
                    status.text = info.outputData.getString("message") ?: "Tác vụ nền hoàn tất."
                }
                androidx.work.WorkInfo.State.FAILED -> {
                    progress.visibility = android.view.View.GONE
                    status.text = "Tác vụ nền lỗi: ${info.outputData.getString("error") ?: "Không rõ nguyên nhân"}"
                }
                androidx.work.WorkInfo.State.CANCELLED -> {
                    progress.visibility = android.view.View.GONE
                    status.text = "Tác vụ nền đã bị hủy."
                }
                else -> status.text = "Tác vụ đang chờ hệ thống chạy…"
            }
        }
    }

    private fun showVideo(uri: Uri) {
        var displayName = uri.lastPathSegment ?: "Video đã chọn"
        var cursor: Cursor? = null
        try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (cursor?.moveToFirst() == true) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) displayName = cursor.getString(index) ?: displayName
            }
        } catch (_: Exception) { } finally { cursor?.close() }
        selectedVideo.text = "Video đã chọn: $displayName"
    }

    private fun checkUpdate(silent: Boolean) {
        updateButton.isEnabled = false
        if (!silent) status.text = "Đang kiểm tra phiên bản…"
        progress.visibility = android.view.View.VISIBLE
        updater.check { result ->
            runOnUiThread {
                progress.visibility = android.view.View.GONE
                updateButton.isEnabled = true
                when (result) {
                    is AppUpdater.Result.UpdateAvailable -> {
                        status.text = "Có bản mới ${result.version}\n${result.notes.take(500)}"
                        updateButton.text = "Tải và cập nhật ${result.version}"
                        updateButton.setOnClickListener { downloadUpdate(result.apkUrl) }
                    }
                    is AppUpdater.Result.UpToDate -> {
                        status.text = "Bạn đang dùng phiên bản mới nhất (${BuildConfig.VERSION_NAME})."
                        updateButton.text = "Kiểm tra lại"
                        updateButton.setOnClickListener { checkUpdate(silent = false) }
                    }
                    is AppUpdater.Result.Error -> {
                        status.text = if (silent) "Chưa kiểm tra được phiên bản. ${result.message}" else "Không kiểm tra được cập nhật: ${result.message}"
                        updateButton.text = "Thử kiểm tra lại"
                        updateButton.setOnClickListener { checkUpdate(silent = false) }
                    }
                }
            }
        }
    }


    private fun startChineseOcrScan() {
        val uri = currentVideoUri
        if (uri == null) {
            status.text = "Trước tiên hãy chọn video phim."
            return
        }
        scanButton.isEnabled = false
        progress.visibility = android.view.View.VISIBLE
        progress.isIndeterminate = false
        progress.progress = 0
        status.text = "Đang chuẩn bị quét chữ Trung Quốc…"
        scanResultText.text = "OCR chạy trên thiết bị; video gốc không bị thay đổi."
        scanExecutor.execute {
            try {
                val result = FrameTextScanner(this).scan(uri) { percent, message ->
                    runOnUiThread {
                        progress.progress = percent
                        status.text = message
                    }
                }
                runOnUiThread {
                    progress.visibility = android.view.View.GONE
                    progress.isIndeterminate = true
                    scanButton.isEnabled = true
                    val count = result.detections.size
                    val trackCount = result.tracks.size
                    scanResultText.text = "OCR: $count lượt phát hiện → $trackCount nhóm vùng chữ theo thời gian trong ${result.sampledFrames} khung hình.\nBáo cáo: ${result.reportFile.name}\nMới phát hiện và theo dõi; chưa xóa chữ hoặc xuất video."
                    status.text = if (count > 0) "Quét hoàn tất. Có dữ liệu vùng chữ để phát triển bước phục hồi nền." else "Quét hoàn tất nhưng chưa nhận diện được chữ Trung Quốc ở các khung đã lấy mẫu."
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progress.visibility = android.view.View.GONE
                    progress.isIndeterminate = true
                    scanButton.isEnabled = true
                    status.text = "Quét OCR thất bại: ${e.message ?: "Lỗi không xác định"}"
                    scanResultText.text = "Kiểm tra video có thể đọc được và thử lại."
                }
            }
        }
    }

    private fun downloadUpdate(url: String) {
        if (!packageManager.canRequestPackageInstalls()) {
            status.text = "Cho phép DICHVIDEO cài bản cập nhật trong cài đặt Android."
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        updateButton.isEnabled = false
        status.text = "Đang tải APK cập nhật…"
        progress.visibility = android.view.View.VISIBLE
        updater.downloadAndInstall(url) { message ->
            runOnUiThread {
                status.text = message
                progress.visibility = android.view.View.GONE
                updateButton.isEnabled = true
            }
        }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
