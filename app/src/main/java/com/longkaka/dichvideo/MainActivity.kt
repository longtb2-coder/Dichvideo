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
    private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) status.text = "Bạn đã từ chối thông báo. Tác vụ nền vẫn được hệ thống quản lý, nhưng tiến độ có thể không hiện trên thanh thông báo."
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
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        checkUpdate(silent = true)
    }

    private lateinit var screenRoot: LinearLayout

    private fun buildUi() {
        val scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(0xFF101820.toInt())
        }
        screenRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
        }
        scroll.addView(screenRoot, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        setContentView(scroll)
        showHome()
        getSharedPreferences("dichvideo", MODE_PRIVATE).getString("video_uri", null)?.let { saved ->
            try { currentVideoUri = Uri.parse(saved); showVideo(currentVideoUri!!) } catch (_: Exception) { }
        }
    }

    private fun resetScreen(titleText: String, subtitleText: String) {
        screenRoot.removeAllViews()
        val title = TextView(this).apply {
            text = titleText
            textSize = 26f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = subtitleText
            textSize = 14f
            setTextColor(0xFFB8C7D9.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(18))
        }
        status = TextView(this).apply {
            text = "Sẵn sàng"
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(12))
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = android.view.View.GONE
            isIndeterminate = true
        }
        screenRoot.addView(title, matchWrap())
        screenRoot.addView(subtitle, matchWrap())
        screenRoot.addView(status, matchWrap())
        screenRoot.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)))
    }

    private fun addAction(label: String, onClick: () -> Unit) {
        val button = Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }
        screenRoot.addView(button, matchWrap().apply { topMargin = dp(9) })
    }

    private fun addSectionNote(message: String) {
        val note = TextView(this).apply {
            text = message
            textSize = 13f
            setTextColor(0xFF9FB0C0.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(12), dp(4), dp(8))
        }
        screenRoot.addView(note, matchWrap())
    }

    private fun addBackButton() = addAction("← Quay về trang chủ", { showHome() })

    private fun showHome() {
        resetScreen("DICHVIDEO AI", "Chọn đúng mô-đun để thao tác riêng, giao diện gọn và không chồng chức năng.")
        addAction("① Video nguồn\nChọn video / tải video", { showSourceModule() })
        addAction("② Dịch video", { showTranslateModule() })
        addAction("③ Tách video", { showSplitModule() })
        addAction("④ Ghép video", { showMergeModule() })
        addAction("Hàng đợi tác vụ nền", {
            status.text = "Các tác vụ OCR, tách và ghép được quản lý bởi hàng đợi Android; xem thông báo DICHVIDEO AI để theo dõi."
        })
        updateButton = Button(this).apply {
            text = "Kiểm tra cập nhật"
            setOnClickListener { checkUpdate(silent = false) }
        }
        screenRoot.addView(updateButton, matchWrap().apply { topMargin = dp(16) })
        addSectionNote("Tách và ghép hiện xử lý video cục bộ. Phần tải phim từ Hongguo và quy trình dịch hoàn chỉnh đang tiếp tục phát triển.")
    }

    private fun showSourceModule() {
        resetScreen("VIDEO NGUỒN", "Quản lý đầu vào — tách biệt khỏi xử lý dịch, tách và ghép.")
        selectedVideo = TextView(this).apply {
            text = currentVideoUri?.let { "Đã chọn: ${it.lastPathSegment ?: "video"}" } ?: "Chưa chọn video"
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(8))
        }
        screenRoot.addView(selectedVideo, matchWrap())
        addAction("Mở Hongguo trong DICHVIDEO AI", {\n            startActivity(Intent(this, HongguoBrowserActivity::class.java))\n        })\n        addAction("Chọn video từ điện thoại", { videoPicker.launch(arrayOf("video/*")) })
        val linkInput = EditText(this).apply {
            hint = "Dán liên kết tập phim / Hongguo"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9FB0C0.toInt())
            setSingleLine(true)
        }
        screenRoot.addView(linkInput, matchWrap().apply { topMargin = dp(12) })
        addAction("Mở liên kết phim trong trình duyệt tích hợp", {
            val link = linkInput.text.toString().trim()
            if (link.isEmpty()) {
                status.text = "Hãy dán link phim Hongguo trước."
            } else {
                startActivity(Intent(this, HongguoBrowserActivity::class.java).putExtra(HongguoBrowserActivity.EXTRA_URL, link))
            }
        })
        addSectionNote("Hongguo mở trong trình duyệt tích hợp. Khi website cung cấp file tải trực tiếp và phát sinh thao tác tải, Android Download Manager sẽ tiếp tục tải nền. Link trang phim không tự động chuyển thành MP4; tải nhiều tập/cả bộ cần website hỗ trợ từng file hoặc danh sách tải.")
        addBackButton()
    }

    private fun showTranslateModule() {
        resetScreen("DỊCH VIDEO", "Các thao tác dịch được gom tại đây; không lẫn với công cụ tách hoặc ghép.")
        selectedVideo = TextView(this).apply {
            text = currentVideoUri?.let { "Video hiện chọn: ${it.lastPathSegment ?: "video"}" } ?: "Chưa chọn video"
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }
        screenRoot.addView(selectedVideo, matchWrap())
        scanButton = Button(this).apply {
            text = "Quét chữ Trung Quốc (OCR)"
            setOnClickListener { startChineseOcrScan() }
        }
        screenRoot.addView(scanButton, matchWrap().apply { topMargin = dp(8) })
        addAction("Quét OCR nhiều video / nhiều tập", { batchScanPicker.launch(arrayOf("video/*")) })
        scanResultText = TextView(this).apply {
            text = "Kết quả OCR sẽ hiển thị tại đây."
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }
        screenRoot.addView(scanResultText, matchWrap())
        addSectionNote("Hiện có OCR và báo cáo vùng chữ. Xóa chữ bằng tái tạo nền, dịch lời thoại, giọng Việt đồng bộ và xuất video dịch chưa hoàn thiện.")
        addBackButton()
    }

    private fun showSplitModule() {
        resetScreen("TÁCH VIDEO", "Chọn một video rồi xác định đoạn cần cắt.")
        selectedVideo = TextView(this).apply {
            text = currentVideoUri?.let { "Video hiện chọn: ${it.lastPathSegment ?: "video"}" } ?: "Chưa chọn video"
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(8))
        }
        screenRoot.addView(selectedVideo, matchWrap())
        addAction("Chọn video", { videoPicker.launch(arrayOf("video/*")) })
        addAction("Đặt thời gian và tách", { showSplitDialog() })
        addSectionNote("Tách hiện dùng cắt theo keyframe gần trước mốc; chưa cam kết chính xác từng khung hình.")
        addBackButton()
    }

    private fun showMergeModule() {
        resetScreen("GHÉP VIDEO", "Chọn từ hai clip trở lên theo đúng thứ tự bạn muốn ghép.")
        addAction("Chọn các video để ghép", { mergePicker.launch(arrayOf("video/*")) })
        addSectionNote("Ghép hiện remux khi các clip có codec và cấu trúc track tương thích. File xuất hiện trong thư mục Movies riêng của ứng dụng.")
        addBackButton()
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
                .putString(MediaJobWorker.KEY_MANIFEST_ID, MediaJobManifestStore.save(this, uris.map { it.toString() })).build(),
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
                .putString(MediaJobWorker.KEY_MANIFEST_ID, MediaJobManifestStore.save(this, uris.map { it.toString() })).build(),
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
                    status.text = info.progress.getString("message") ?: info.outputData.getString("message") ?: "Tác vụ nền hoàn tất."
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
        startBatchOcr(listOf(uri))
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
