package com.longkaka.dichvideo

import android.app.Activity
import android.media.MediaPlayer
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.content.ContentResolver
import android.database.Cursor
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import org.json.JSONObject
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
    private var ttsPreviewPath: String? = null
    private var lastOutputActionPath: String? = null
    private var cancelActionShown = false
    private var ttsPreviewPlayer: MediaPlayer? = null
    private val importedVideos = mutableListOf<Uri>()
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private val sourceVideoPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                if (importedVideos.none { it.toString() == uri.toString() }) importedVideos.add(uri)
            }
            currentVideoUri = importedVideos.firstOrNull()
            currentVideoUri?.let { getSharedPreferences("dichvideo", MODE_PRIVATE).edit().putString("video_uri", it.toString()).apply() }
            saveImportedVideoList()
            showTranslateModule()
            status.text = "Đã nhập thêm ${uris.size} video. Tổng cộng ${importedVideos.size} video đã lưu để xử lý sau."
        }
    }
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
    private val musicPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            getSharedPreferences("dichvideo", MODE_PRIVATE).edit()
                .putString("background_music_uri", uri.toString()).apply()
            status.text = "Đã chọn nhạc nền: ${getVideoDisplayName(uri)}"
            showVoiceSubtitleSettings()
        }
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
        restoreImportedVideoList()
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

    private fun panelBackground(colors: IntArray, radius: Int = 20): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), 0x334FC3F7)
        }

    private fun resetScreen(titleText: String, subtitleText: String) {
        lastOutputActionPath = null
        cancelActionShown = false
        screenRoot.removeAllViews()
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        val logo = TextView(this).apply {
            text = "中\n▶"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            background = panelBackground(intArrayOf(0xFF0878F9.toInt(), 0xFF13C5E8.toInt()), 15)
            elevation = dp(5).toFloat()
        }
        brandRow.addView(logo, LinearLayout.LayoutParams(dp(52), dp(52)))
        val brandText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        brandText.addView(TextView(this).apply {
            text = "DICHVIDEO AI"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }, matchWrap())
        brandText.addView(TextView(this).apply {
            text = "TRUNG QUỐC  →  VIỆT NAM"
            textSize = 10f
            letterSpacing = 0.12f
            setTextColor(0xFF65DDF4.toInt())
        }, matchWrap())
        brandRow.addView(brandText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        screenRoot.addView(brandRow, matchWrap())

        val title = TextView(this).apply {
            text = titleText
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFF4F8FF.toInt())
            gravity = Gravity.START
            setPadding(0, dp(5), 0, 0)
        }
        val subtitle = TextView(this).apply {
            text = subtitleText
            textSize = 13f
            setTextColor(0xFFAABBD2.toInt())
            gravity = Gravity.START
            setPadding(0, dp(5), 0, dp(15))
        }
        status = TextView(this).apply {
            text = "●  Sẵn sàng"
            textSize = 12f
            setTextColor(0xFF8FE6C2.toInt())
            gravity = Gravity.START
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = panelBackground(intArrayOf(0xFF14253D.toInt(), 0xFF172D48.toInt()), 12)
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = android.view.View.GONE
            isIndeterminate = true
        }
        screenRoot.addView(title, matchWrap())
        screenRoot.addView(subtitle, matchWrap())
        screenRoot.addView(status, matchWrap())
        screenRoot.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })
    }

    private fun addAction(label: String, onClick: () -> Unit) {
        val action = TextView(this).apply {
            text = label
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(17), dp(16), dp(17), dp(16))
            background = panelBackground(intArrayOf(0xFF1769D2.toInt(), 0xFF153D79.toInt()), 17)
            elevation = dp(3).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        screenRoot.addView(action, matchWrap().apply {
            topMargin = dp(8)
            bottomMargin = dp(2)
        })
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
        resetScreen("Trung tâm xử lý video", "Nhập video, xử lý và quản lý các công cụ trong một nơi.")
        val hero = TextView(this).apply {
            text = "DỊCH VIDEO TRUNG QUỐC\nNhanh gọn • Dễ dùng • Chạy nền"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.START
            setPadding(dp(18), dp(20), dp(18), dp(20))
            background = panelBackground(intArrayOf(0xFF0757B9.toInt(), 0xFF087FC5.toInt(), 0xFF13AFC5.toInt()), 20)
        }
        screenRoot.addView(hero, matchWrap().apply { topMargin = dp(8); bottomMargin = dp(10) })
        addAction("01   DỊCH VIDEO                    ›\nNhập video, chọn giọng, chỉnh khung và xử lý", { showTranslateModule() })
        addAction("02   GHÉP / TÁCH VIDEO             ›\nChọn nhiều video để ghép hoặc cắt từng đoạn", { showSplitMergeModule() })
        updateButton = Button(this).apply {
            text = "KIỂM TRA CẬP NHẬT"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = panelBackground(intArrayOf(0xFF0C9C86.toInt(), 0xFF087A77.toInt()), 16)
            setOnClickListener { checkUpdate(silent = false) }
        }
        screenRoot.addView(updateButton, matchWrap().apply { topMargin = dp(16) })
        addSectionNote("Các chức năng đang được hoàn thiện theo từng giai đoạn. Chỉ hiển thị những thao tác hiện có trong ứng dụng.")
        restoreLastExportAction()
    }

    private fun showSourceModule() {
        resetScreen("NHẬP VIDEO", "Chọn một video, nhiều video hoặc nhập cả loạt. Chưa chạy dịch ở bước này.")
        selectedVideo = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.START
            setPadding(dp(4), dp(14), dp(4), dp(8))
        }
        screenRoot.addView(selectedVideo, matchWrap())
        addAction("CHỌN NHIỀU VIDEO TỪ ĐIỆN THOẠI", {
            sourceVideoPicker.launch(arrayOf("video/*"))
        })
        addAction("XÓA DANH SÁCH ĐÃ NHẬP", {
            importedVideos.clear()
            currentVideoUri = null
            getSharedPreferences("dichvideo", MODE_PRIVATE).edit()
                .remove("video_uri").remove("source_video_manifest_id").apply()
            renderImportedVideos()
            status.text = "Đã xóa danh sách video đã nhập."
        })
        renderImportedVideos()
        addSectionNote("Video được lưu vào danh sách đầu vào của ứng dụng để dùng cho bước dịch sau. Việc nhập video không tự tải từ website và không tự chạy OCR/dịch.")
        addAction("← Quay lại Dịch video", { showTranslateModule() })
    }

    private fun restoreImportedVideoList() {
        val prefs = getSharedPreferences("dichvideo", MODE_PRIVATE)
        val id = prefs.getString("source_video_manifest_id", null) ?: return
        runCatching {
            importedVideos.clear()
            importedVideos.addAll(MediaJobManifestStore.read(this, id).map(Uri::parse))
            currentVideoUri = importedVideos.firstOrNull()
        }.onFailure {
            prefs.edit().remove("source_video_manifest_id").apply()
        }
    }

    private fun saveImportedVideoList() {
        if (importedVideos.isEmpty()) return
        val id = MediaJobManifestStore.save(this, importedVideos.map(Uri::toString))
        getSharedPreferences("dichvideo", MODE_PRIVATE).edit()
            .putString("source_video_manifest_id", id).apply()
    }

    private fun renderImportedVideos() {
        if (!::selectedVideo.isInitialized) return
        if (importedVideos.isEmpty()) {
            selectedVideo.text = "Chưa có video nào được nhập."
            return
        }
        val names = importedVideos.take(12).mapIndexed { index, uri ->
            "${index + 1}. ${getVideoDisplayName(uri)}"
        }
        selectedVideo.text = buildString {
            append("ĐÃ NHẬP ${importedVideos.size} VIDEO")
            append("\n\n")
            append(names.joinToString("\n"))
            if (importedVideos.size > names.size) append("\n… và ${importedVideos.size - names.size} video khác")
        }
    }

    private fun getVideoDisplayName(uri: Uri): String {
        var name = uri.lastPathSegment ?: "Video"
        var cursor: Cursor? = null
        try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (cursor?.moveToFirst() == true) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) name = cursor.getString(index) ?: name
            }
        } catch (_: Exception) { } finally { cursor?.close() }
        return name
    }

    private fun showTranslateModule() {
        resetScreen("DỊCH VIDEO TỰ ĐỘNG", "Chọn video, nhấn một lần. DICHVIDEO tự chạy các công đoạn trong nền.")
        selectedVideo = TextView(this).apply {
            text = when {
                importedVideos.size > 1 -> "Đã chọn ${importedVideos.size} video. Hiện luồng tự động xử lý video đầu tiên: ${getVideoDisplayName(importedVideos.first())}"
                currentVideoUri != null -> "Video đã chọn: ${getVideoDisplayName(currentVideoUri!!)}"
                else -> "Chưa chọn video. Hãy nhập video để bắt đầu."
            }
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(16), dp(8), dp(12))
            background = panelBackground(intArrayOf(0xFF14253D.toInt(), 0xFF172D48.toInt()), 14)
        }
        screenRoot.addView(selectedVideo, matchWrap())
        addAction("CHỌN VIDEO TỪ ĐIỆN THOẠI", {
            sourceVideoPicker.launch(arrayOf("video/*"))
        })
        addAction("▶  BẮT ĐẦU TỰ ĐỘNG — XỬ LÝ TRỌN VIDEO", {
            startOneTapFullProcessing()
        })
        addAction("⚙  CÀI ĐẶT GIỌNG ĐỌC / ÂM LƯỢNG (TÙY CHỌN)", {
            showVoiceSubtitleSettings()
        })
        scanResultText = TextView(this).apply {
            text = "Sẵn sàng xử lý. Sau khi bắt đầu, tiến độ và kết quả sẽ hiển thị tại đây."
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(16), dp(10), dp(16))
            background = panelBackground(intArrayOf(0xFF14253D.toInt(), 0xFF172D48.toInt()), 14)
        }
        screenRoot.addView(scanResultText, matchWrap())
        addSectionNote("Tự động: nhận dạng và dịch lời thoại → tạo giọng VieNeu → xử lý chữ Trung bằng OCR/LaMa → ghép âm thanh, phụ đề và xuất MP4. Các công cụ chuyên sâu không còn chen vào màn hình chính.")
        addBackButton()
        restoreLastExportAction()
    }

    private fun showVoiceSubtitleSettings() {
        val settings = VoiceSubtitleSettingsStore.load(this)
        resetScreen("GIỌNG ĐỌC & PHỤ ĐỀ", "Lưu lựa chọn cho bước xử lý thoại và phụ đề của video.")
        val summary = TextView(this).apply {
            text = "Giọng VieNeu: ${VieNeuVoiceCatalog.find(settings.voiceId).name}\n" +
                "Phụ đề: ${subtitleModeLabel(settings.subtitleMode)}\n" +
                "Âm thanh gốc: ${settings.originalAudioPercent}%  •  Giọng Việt: ${settings.vietnameseVoicePercent}%  •  Nhạc: ${settings.backgroundMusicPercent}%"
            textSize = 14f
            setTextColor(0xFFEAF2F8.toInt())
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }
        screenRoot.addView(summary, matchWrap())
        addAction("CHỌN GIỌNG ĐỌC TIẾNG VIỆT", { chooseVietnameseVoice(settings.voiceId) })
        addAction("CÀI GIỌNG HỆ THỐNG DỰ PHÒNG", {
            status.text = "Mở cài đặt giọng đọc Android. Chọn bộ đọc tiếng Việt và tải giọng ngoại tuyến nếu thiết bị hỗ trợ."
            try {
                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (_: Exception) {
                status.text = "Thiết bị không mở được trang cài giọng đọc. Hãy vào Cài đặt Android → Trợ năng hoặc Ngôn ngữ & nhập liệu → Đầu ra chuyển văn bản thành giọng nói."
            }
        })
        addAction("TẢI MÔ HÌNH + TẠO GIỌNG MẪU VIE NEU TURBO BF16", {
            val voiceId = VoiceSubtitleSettingsStore.load(applicationContext).voiceId
            if (VieNeuModelStore(applicationContext).isInstalled(voiceId)) {
                status.text = "Gói VieNeu và giọng đã chọn đã có sẵn trên máy. Không cần tải lại; hãy bấm NGHE GIỌNG ĐỌC MẪU VỪA TẠO nếu đã có bản nghe thử."
            } else {
                enqueueBackgroundJob(
                    Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_TTS_SAMPLE).build(),
                    "Đang kiểm tra gói VieNeu. Tệp đã tải đủ sẽ được dùng lại; chỉ tải phần còn thiếu."
                )
            }
        })
        addAction("NGHE GIỌNG ĐỌC MẪU VỪA TẠO", { playTtsPreview() })
        addAction("CHỌN KIỂU PHỤ ĐỀ", { chooseSubtitleMode(settings.subtitleMode) })
        addAction("ĐIỀU CHỈNH ÂM LƯỢNG", { showVoiceSubtitleVolumes(settings) })
        val selectedMusic = getSharedPreferences("dichvideo", MODE_PRIVATE).getString("background_music_uri", null)
        addAction(if (selectedMusic.isNullOrBlank()) "CHỌN NHẠC NỀN (TÙY CHỌN)" else "ĐỔI NHẠC NỀN ĐÃ CHỌN", {
            musicPicker.launch(arrayOf("audio/*"))
        })
        if (!selectedMusic.isNullOrBlank()) {
            addAction("BỎ CHỌN NHẠC NỀN", {
                getSharedPreferences("dichvideo", MODE_PRIVATE).edit().remove("background_music_uri").apply()
                showVoiceSubtitleSettings()
            })
        }
        addSectionNote("VieNeu Turbo BF16 có 25 giọng tiếng Việt dựng sẵn. Chọn giọng bên trên; ứng dụng chỉ tải gói giọng đang chọn, lưu trong máy và dùng lại ở các lần sau. Mô hình và từ điển chỉ tải một lần, không cần API trả phí.")
        addAction("← Quay lại Dịch video", { showTranslateModule() })
    }

    private fun voiceModeLabel(mode: VoiceMode): String = when (mode) {
        VoiceMode.SINGLE_NARRATOR -> "Một giọng đọc xuyên suốt"
        VoiceMode.MALE_FEMALE -> "Phân giọng nam / nữ theo vai"
        VoiceMode.CHARACTER_VOICE -> "Gán giọng riêng cho từng nhân vật"
    }

    private fun subtitleModeLabel(mode: SubtitleMode): String = when (mode) {
        SubtitleMode.SMART_HYBRID -> "Thông minh kết hợp (khuyên dùng)"
        SubtitleMode.BOTTOM_ONLY -> "Phụ đề ở dưới màn hình"
        SubtitleMode.ORIGINAL_POSITION -> "Dịch tại vị trí chữ gốc"
    }

    private fun chooseVoiceMode(current: VoiceMode) {
        val options = arrayOf(
            "Một giọng đọc xuyên suốt",
            "Phân giọng nam / nữ theo vai",
            "Gán giọng riêng cho từng nhân vật"
        )
        AlertDialog.Builder(this).setTitle("Cách đọc tiếng Việt")
            .setSingleChoiceItems(options, current.ordinal) { dialog, which ->
                val selected = VoiceMode.values()[which]
                VoiceSubtitleSettingsStore.save(this, VoiceSubtitleSettingsStore.load(this).copy(voiceMode = selected))
                dialog.dismiss()
                showVoiceSubtitleSettings()
            }.setNegativeButton("Đóng", null).show()
    }

    private fun chooseVietnameseVoice(currentId: String) {
        val voices = VieNeuVoiceCatalog.all
        val selectedIndex = voices.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle("Chọn giọng đọc VieNeu")
            .setSingleChoiceItems(voices.map { "${it.name} — ${it.label}" }.toTypedArray(), selectedIndex) { dialog, which ->
                val selected = voices[which]
                VoiceSubtitleSettingsStore.save(
                    this,
                    VoiceSubtitleSettingsStore.load(this).copy(voiceId = selected.id)
                )
                dialog.dismiss()
                showVoiceSubtitleSettings()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun chooseSubtitleMode(current: SubtitleMode) {
        val options = arrayOf(
            "Thông minh kết hợp (khuyên dùng)",
            "Phụ đề ở dưới màn hình",
            "Dịch tại vị trí chữ gốc"
        )
        AlertDialog.Builder(this).setTitle("Kiểu hiển thị phụ đề")
            .setSingleChoiceItems(options, current.ordinal) { dialog, which ->
                val selected = SubtitleMode.values()[which]
                VoiceSubtitleSettingsStore.save(this, VoiceSubtitleSettingsStore.load(this).copy(subtitleMode = selected))
                dialog.dismiss()
                showVoiceSubtitleSettings()
            }.setNegativeButton("Đóng", null).show()
    }

    private fun showVoiceSubtitleVolumes(settings: VoiceSubtitleSettings) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val originalLabel = TextView(this)
        val voiceLabel = TextView(this)
        val musicLabel = TextView(this)
        fun addRow(label: TextView, title: String, value: Int): SeekBar {
            label.text = "$title: $value%"
            label.setTextColor(0xFFEAF2F8.toInt())
            label.textSize = 14f
            panel.addView(label, matchWrap())
            val bar = SeekBar(this).apply {
                max = 100
                progress = value
            }
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    label.text = "$title: $progress%"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            panel.addView(bar, matchWrap())
            return bar
        }
        val original = addRow(originalLabel, "Âm thanh gốc", settings.originalAudioPercent)
        val voice = addRow(voiceLabel, "Giọng Việt", settings.vietnameseVoicePercent)
        val music = addRow(musicLabel, "Nhạc nền", settings.backgroundMusicPercent)
        AlertDialog.Builder(this).setTitle("Âm lượng phối trộn")
            .setView(panel)
            .setPositiveButton("Lưu") { _, _ ->
                VoiceSubtitleSettingsStore.save(this, settings.copy(
                    originalAudioPercent = original.progress,
                    vietnameseVoicePercent = voice.progress,
                    backgroundMusicPercent = music.progress
                ))
                showVoiceSubtitleSettings()
            }
            .setNegativeButton("Hủy", null).show()
    }

    private fun openLatestOcrReview() {
        val prefs = getSharedPreferences("dichvideo", MODE_PRIVATE)
        val manifestPath = prefs.getString("latest_ocr_review_manifest", null)
        if (!manifestPath.isNullOrBlank() && java.io.File(manifestPath).isFile) {
            try {
                val items = JSONObject(java.io.File(manifestPath).readText(Charsets.UTF_8)).optJSONArray("items")
                if (items != null && items.length() > 0) {
                    val valid = (0 until items.length()).mapNotNull { index ->
                        val item = items.optJSONObject(index) ?: return@mapNotNull null
                        val uri = item.optString("sourceUri")
                        val report = item.optString("reportPath")
                        if (uri.isBlank() || report.isBlank() || !java.io.File(report).isFile) null else uri to report
                    }
                    if (valid.size == 1) {
                        launchTextReview(valid[0].first, valid[0].second)
                    } else if (valid.size > 1) {
                        val names = valid.mapIndexed { index, pair ->
                            "${index + 1}. ${getVideoDisplayName(Uri.parse(pair.first))}"
                        }.toTypedArray()
                        AlertDialog.Builder(this)
                            .setTitle("Chọn video cần duyệt")
                            .setItems(names) { _, which -> launchTextReview(valid[which].first, valid[which].second) }
                            .setNegativeButton("Đóng", null)
                            .show()
                    } else {
                        status.text = "Danh sách báo cáo OCR không còn hợp lệ. Hãy quét lại video."
                    }
                    return
                }
            } catch (e: Exception) {
                status.text = "Không đọc được danh sách báo cáo: ${e.message}"
                return
            }
        }
        val reportPath = prefs.getString("latest_ocr_report_path", null)
        val savedUri = prefs.getString("latest_ocr_source_uri", null)
        val uri = savedUri ?: currentVideoUri?.toString()
        if (reportPath.isNullOrBlank() || uri.isNullOrBlank() || !java.io.File(reportPath).isFile) {
            status.text = "Chưa có báo cáo OCR để duyệt. Hãy chọn video và quét OCR trước."
        } else launchTextReview(uri, reportPath)
    }

    private fun launchTextReview(uri: String, reportPath: String) {
        startActivity(Intent(this, TextRemovalReviewActivity::class.java)
            .putExtra(TextRemovalReviewActivity.EXTRA_URI, uri)
            .putExtra(TextRemovalReviewActivity.EXTRA_REPORT, reportPath))
    }

    private fun showSplitMergeModule() {
        resetScreen("GHÉP / TÁCH VIDEO", "Hai công cụ riêng trong cùng một khu vực.")
        addAction("TÁCH VIDEO", { showSplitModule() })
        addAction("GHÉP NHIỀU VIDEO", { showMergeModule() })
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
                val active = infos.firstOrNull {
                    it.state == androidx.work.WorkInfo.State.RUNNING ||
                        it.state == androidx.work.WorkInfo.State.ENQUEUED ||
                        it.state == androidx.work.WorkInfo.State.BLOCKED
                }
                val latest = active ?: infos.firstOrNull()
                if (latest != null) renderBackgroundJobInfo(latest)
            }
    }

    private fun enqueueBackgroundJob(data: Data, message: String) {
        val request = OneTimeWorkRequestBuilder<MediaJobWorker>()
            .setInputData(data)
            .addTag("dichvideo_media_job")
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        val workManager = WorkManager.getInstance(applicationContext)
        val isVoiceSample = data.getString(MediaJobWorker.KEY_ACTION) == MediaJobWorker.ACTION_TTS_SAMPLE
        if (isVoiceSample) {
            val uniqueName = "dichvideo_vieneu_install_and_sample"
            workManager.enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, request)
            status.text = message
            progress.visibility = android.view.View.VISIBLE
            progress.isIndeterminate = true
            workManager.getWorkInfosForUniqueWorkLiveData(uniqueName).observe(this) { infos ->
                val info = infos.firstOrNull { it.state == androidx.work.WorkInfo.State.RUNNING }
                    ?: infos.firstOrNull { it.state == androidx.work.WorkInfo.State.ENQUEUED || it.state == androidx.work.WorkInfo.State.BLOCKED }
                    ?: infos.firstOrNull()
                renderBackgroundJobInfo(info)
            }
            return
        }
        workManager.enqueueUniqueWork("dichvideo_media_queue", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        status.text = message
        if (::scanResultText.isInitialized) {
            scanResultText.text = "Tác vụ được lưu trong hàng đợi Android. Theo dõi thông báo DICHVIDEO AI; mở lại app để tiếp tục quản lý."
        }
        progress.visibility = android.view.View.VISIBLE
        progress.isIndeterminate = true
        workManager.getWorkInfoByIdLiveData(request.id).observe(this) { info ->
            renderBackgroundJobInfo(info)
        }
    }

    private fun renderBackgroundJobInfo(info: androidx.work.WorkInfo?) {
        if (info == null) return
        if ((info.state == androidx.work.WorkInfo.State.RUNNING ||
                info.state == androidx.work.WorkInfo.State.ENQUEUED ||
                info.state == androidx.work.WorkInfo.State.BLOCKED) && !cancelActionShown) {
            cancelActionShown = true
            addAction("⏹  DỪNG TÁC VỤ ĐANG CHẠY", { confirmCancelBackgroundJobs() })
            addSectionNote("Bạn có thể dừng tải giọng hoặc xử lý video tại đây. Rời màn hình không làm tác vụ tự dừng.")
        }
        when (info.state) {
                androidx.work.WorkInfo.State.RUNNING -> {
                    progress.isIndeterminate = false
                    progress.progress = info.progress.getInt("progress", 0)
                    status.text = info.progress.getString("message") ?: "DICHVIDEO AI đang xử lý nền…"
                }
                androidx.work.WorkInfo.State.SUCCEEDED -> {
                    progress.visibility = android.view.View.GONE
                    info.outputData.getString("report_path")?.let { path ->
                        getSharedPreferences("dichvideo", MODE_PRIVATE).edit()
                            .putString("latest_ocr_report_path", path)
                            .putString("latest_ocr_source_uri", info.outputData.getString("source_uri"))
                            .putString("latest_ocr_review_manifest", info.outputData.getString("review_manifest_path"))
                            .apply()
                    }
                    info.outputData.getString("timeline_path")?.let { timeline ->
                        val prefs = getSharedPreferences("dichvideo", MODE_PRIVATE).edit()
                        if (info.outputData.getString("job_action") == MediaJobWorker.ACTION_ASR_TRANSLATE_DIALOGUE) {
                            prefs.putString("latest_dialogue_timeline_path", timeline)
                            prefs.putString("latest_dialogue_source_uri", info.outputData.getString("source_uri"))
                        } else {
                            prefs.putString("latest_timeline_path", timeline)
                        }
                        prefs.apply()
                    }
                    val outputPath = info.outputData.getString("output_path")
                    val completedAction = info.outputData.getString("job_action")
                    val videoExportActions = setOf(
                        MediaJobWorker.ACTION_EXPORT_FULL_DIALOGUE,
                        MediaJobWorker.ACTION_ONE_TAP,
                        MediaJobWorker.ACTION_EXPORT_SUBTITLES
                    )
                    val exportedVideo = completedAction != null &&
                        completedAction in videoExportActions &&
                        !outputPath.isNullOrBlank() && File(outputPath).isFile
                    if (exportedVideo) {
                        getSharedPreferences("dichvideo", MODE_PRIVATE).edit()
                            .putString("latest_exported_video_path", outputPath)
                            .apply()
                        status.text = "Đã xuất MP4 thành công: ${File(outputPath!!).name}"
                        addOutputAction(outputPath!!)
                    }
                    info.outputData.getString("tts_manifest_path")?.let { path ->
                        getSharedPreferences("dichvideo", MODE_PRIVATE).edit()
                            .putString("latest_tts_manifest_path", path)
                            .putString("latest_tts_source_timeline_path", info.outputData.getString("source_timeline_path"))
                            .apply()
                    }
                    if (completedAction == MediaJobWorker.ACTION_TTS_SAMPLE && !outputPath.isNullOrBlank()) {
                        ttsPreviewPath = outputPath
                        status.text = "Đã tạo giọng đọc thử. Bấm NGHE GIỌNG ĐỌC MẪU VỪA TẠO để nghe."
                    } else if (!exportedVideo) {
                        status.text = info.outputData.getString("message")
                            ?: info.progress.getString("message")
                            ?: "Tác vụ nền hoàn tất."
                    }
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

    private fun confirmCancelBackgroundJobs() {
        AlertDialog.Builder(this)
            .setTitle("Dừng tác vụ đang chạy?")
            .setMessage("Ứng dụng sẽ dừng tác vụ tải VieNeu hoặc xử lý video hiện tại và các tác vụ đang chờ. Những tệp đã tải hoàn chỉnh vẫn được giữ lại để dùng lần sau.")
            .setNegativeButton("Tiếp tục chạy", null)
            .setPositiveButton("Dừng tác vụ") { _, _ ->
                WorkManager.getInstance(applicationContext)
                    .cancelAllWorkByTag("dichvideo_media_job")
                WorkManager.getInstance(applicationContext)
                    .cancelUniqueWork("dichvideo_vieneu_install_and_sample")
                progress.visibility = android.view.View.GONE
                status.text = "Đang gửi yêu cầu dừng tác vụ. Tệp VieNeu đã tải hoàn chỉnh sẽ được giữ lại."
            }
            .show()
    }

    private fun restoreLastExportAction() {
        val path = getSharedPreferences("dichvideo", MODE_PRIVATE)
            .getString("latest_exported_video_path", null) ?: return
        addOutputAction(path)
    }

    private fun addOutputAction(path: String) {
        val file = File(path)
        if (!file.isFile || !file.canRead()) return
        if (lastOutputActionPath == path) return
        lastOutputActionPath = path
        addAction("▶  MỞ VIDEO MP4 ĐÃ XUẤT", { openExportedVideo(path) })
        addSectionNote("Video đã lưu tại: ${file.absolutePath}")
    }

    private fun openExportedVideo(path: String) {
        val file = File(path)
        if (!file.isFile || !file.canRead()) {
            status.text = "Không tìm thấy video đã xuất. Có thể tệp đã bị xóa."
            lastOutputActionPath = null
            return
        }
        try {
            val contentUri = FileProvider.getUriForFile(
                this, "${BuildConfig.APPLICATION_ID}.fileprovider", file
            )
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(viewIntent, "Mở video đã xuất"))
        } catch (error: Exception) {
            status.text = "Không mở được video: ${error.message ?: "thiết bị không có trình phát phù hợp"}"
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
        if (::selectedVideo.isInitialized) selectedVideo.text = "Video đã chọn: $displayName"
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



    private fun downloadSenseVoiceModel() {
        enqueueBackgroundJob(
            Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_DOWNLOAD_ASR_MODEL).build(),
            "Đã đưa tải mô hình SenseVoice vào hàng đợi. Dung lượng mô hình khoảng 239 MB; ứng dụng sẽ kiểm tra SHA-256 trước khi sử dụng."
        )
    }

    private fun startOneTapFullProcessing() {
        val uri = currentVideoUri ?: importedVideos.firstOrNull()
        if (uri == null) {
            status.text = "Trước tiên hãy nhập video cần xử lý."
            videoPicker.launch(arrayOf("video/*"))
            return
        }
        enqueueBackgroundJob(
            Data.Builder()
                .putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_ONE_TAP)
                .putString(MediaJobWorker.KEY_URI, uri.toString())
                .build(),
            "Đã bắt đầu xử lý tự động. Ứng dụng sẽ tự nhận dạng, dịch, tạo giọng VieNeu, xóa chữ Trung và xuất MP4 mà không cần chạy từng bước."
        )
    }

    private fun startAsrDialogueTranslation() {
        val uri = currentVideoUri ?: importedVideos.firstOrNull()
        if (uri == null) {
            status.text = "Trước tiên hãy nhập hoặc chọn video có lời thoại tiếng Trung."
            videoPicker.launch(arrayOf("video/*"))
            return
        }
        enqueueBackgroundJob(
            Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_ASR_TRANSLATE_DIALOGUE)
                .putString(MediaJobWorker.KEY_URI, uri.toString()).build(),
            "Đã đưa nhận dạng và dịch lời thoại vào hàng đợi nền. Tác vụ sẽ tải mô hình nếu điện thoại chưa có."
        )
    }

    private fun startDialogueTts() {
        val timelinePath = getSharedPreferences("dichvideo", MODE_PRIVATE)
            .getString("latest_dialogue_timeline_path", null)
        if (timelinePath.isNullOrBlank() || !java.io.File(timelinePath).isFile) {
            status.text = "Chưa có timeline lời thoại. Hãy chạy bước nhận dạng + dịch lời thoại trước."
            return
        }
        enqueueBackgroundJob(
            Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_TTS_DIALOGUE)
                .putString(MediaJobWorker.KEY_TIMELINE_PATH, timelinePath).build(),
            "Đã đưa tạo giọng VieNeu theo từng câu vào hàng đợi nền."
        )
    }

    private fun startDialogueFullExport() {
        val prefs = getSharedPreferences("dichvideo", MODE_PRIVATE)
        val timelinePath = prefs.getString("latest_dialogue_timeline_path", null)
        val uri = prefs.getString("latest_dialogue_source_uri", null)?.let(Uri::parse)
            ?: currentVideoUri ?: importedVideos.firstOrNull()
        val ttsManifestPath = prefs.getString("latest_tts_manifest_path", null)
        val ttsSourceTimeline = prefs.getString("latest_tts_source_timeline_path", null)
        if (uri == null) {
            status.text = "Trước tiên hãy nhập video cần xuất."
            return
        }
        if (timelinePath.isNullOrBlank() || !java.io.File(timelinePath).isFile) {
            status.text = "Chưa có timeline phụ đề. Hãy nhận dạng và dịch lời thoại trước."
            return
        }
        if (ttsManifestPath.isNullOrBlank() || !java.io.File(ttsManifestPath).isFile ||
            ttsSourceTimeline != timelinePath) {
            status.text = "WAV VieNeu chưa được tạo từ timeline hiện tại. Hãy chạy bước 09 lại trước."
            return
        }
        val musicUri = prefs.getString("background_music_uri", null)
        val data = Data.Builder()
            .putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_EXPORT_FULL_DIALOGUE)
            .putString(MediaJobWorker.KEY_URI, uri.toString())
            .putString(MediaJobWorker.KEY_TIMELINE_PATH, timelinePath)
            .putString(MediaJobWorker.KEY_TTS_MANIFEST_PATH, ttsManifestPath)
        if (!musicUri.isNullOrBlank()) data.putString(MediaJobWorker.KEY_MUSIC_URI, musicUri)
        enqueueBackgroundJob(
            data.build(),
            "Đã đưa xuất video hoàn chỉnh vào hàng đợi: phụ đề, giọng VieNeu, tiếng gốc và nhạc nền nếu đã chọn."
        )
    }

    private fun startDialogueSubtitleExport() {
        val uri = currentVideoUri ?: importedVideos.firstOrNull()
        val timelinePath = getSharedPreferences("dichvideo", MODE_PRIVATE)
            .getString("latest_dialogue_timeline_path", null)
        if (uri == null || timelinePath.isNullOrBlank() || !java.io.File(timelinePath).isFile) {
            status.text = "Chưa có timeline lời thoại. Hãy chạy bước 04 trước."
            return
        }
        val mode = VoiceSubtitleSettingsStore.load(this).subtitleMode
        enqueueBackgroundJob(
            Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_EXPORT_SUBTITLES)
                .putString(MediaJobWorker.KEY_URI, uri.toString())
                .putString(MediaJobWorker.KEY_TIMELINE_PATH, timelinePath)
                .putString(MediaJobWorker.KEY_SUBTITLE_MODE, mode.name).build(),
            "Đang đưa xuất phụ đề lời thoại vào hàng đợi. Bước này chưa ghép giọng đọc VieNeu Turbo."
        )
    }

    private fun startOcrTranslate() {
        val uri = currentVideoUri
        if (uri == null) {
            status.text = "Trước tiên hãy chọn video phim."
            videoPicker.launch(arrayOf("video/*"))
            return
        }
        enqueueBackgroundJob(
            Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_OCR_TRANSLATE)
                .putString(MediaJobWorker.KEY_URI, uri.toString()).build(),
            "Đã đưa tác vụ quét và dịch chữ trong hình vào hàng đợi nền."
        )
    }

    private fun startSubtitleExport() {
        val uri = currentVideoUri
        if (uri == null) {
            status.text = "Trước tiên hãy nhập/chọn video."
            return
        }
        val timelinePath = getSharedPreferences("dichvideo", MODE_PRIVATE)
            .getString("latest_timeline_path", null)
        if (timelinePath.isNullOrBlank() || !java.io.File(timelinePath).isFile) {
            status.text = "Chưa có timeline phụ đề. Hãy chạy bước 05 QUÉT VÀ DỊCH CHỮ TRÊN HÌNH trước."
            return
        }
        val mode = VoiceSubtitleSettingsStore.load(this).subtitleMode
        enqueueBackgroundJob(
            Data.Builder().putString(MediaJobWorker.KEY_ACTION, MediaJobWorker.ACTION_EXPORT_SUBTITLES)
                .putString(MediaJobWorker.KEY_URI, uri.toString())
                .putString(MediaJobWorker.KEY_TIMELINE_PATH, timelinePath)
                .putString(MediaJobWorker.KEY_SUBTITLE_MODE, mode.name).build(),
            "Đã đưa xuất video phụ đề vào hàng đợi nền. Âm thanh gốc sẽ được giữ nguyên ở bước này."
        )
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

    private fun playTtsPreview() {
        val path = ttsPreviewPath
        if (path.isNullOrBlank() || !java.io.File(path).isFile) {
            status.text = "Chưa có file giọng đọc thử. Hãy bấm TẠO GIỌNG ĐỌC THỬ trước."
            return
        }
        try {
            ttsPreviewPlayer?.release()
            ttsPreviewPlayer = MediaPlayer().apply {
                setDataSource(path)
                setOnCompletionListener { player ->
                    player.release()
                    if (ttsPreviewPlayer === player) ttsPreviewPlayer = null
                }
                prepare()
                start()
            }
            status.text = "Đang phát giọng đọc thử tiếng Việt."
        } catch (e: Exception) {
            ttsPreviewPlayer?.release()
            ttsPreviewPlayer = null
            status.text = "Không phát được file giọng đọc: ${e.message}"
        }
    }

    override fun onDestroy() {
        try { ttsPreviewPlayer?.release() } catch (_: Exception) { }
        ttsPreviewPlayer = null
        scanExecutor.shutdown()
        super.onDestroy()
    }

    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
