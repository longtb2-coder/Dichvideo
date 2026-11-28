package com.longkaka.dichvideo

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Human review of OCR tracks before a future pixel-restoration stage.
 * This screen stores approval and editable normalized-frame coordinates only.
 * It intentionally does not claim to erase pixels or export a repaired video.
 */
class TextRemovalReviewActivity : Activity() {
    private lateinit var sourceUri: Uri
    private lateinit var report: JSONObject
    private lateinit var preview: ImageView
    private lateinit var overlay: BoxOverlayView
    private var sourceFrameWidth = 1
    private var sourceFrameHeight = 1
    private lateinit var heading: TextView
    private lateinit var trackList: LinearLayout
    private lateinit var include: CheckBox
    private lateinit var startTime: EditText
    private lateinit var endTime: EditText
    private lateinit var left: EditText
    private lateinit var top: EditText
    private lateinit var right: EditText
    private lateinit var bottom: EditText
    private lateinit var saveButton: Button
    private val tracks = mutableListOf<JSONObject>()
    private val decisions = mutableMapOf<Int, JSONObject>()
    private var selectedIndex = -1
    private var previewBitmap: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uriText = intent.getStringExtra(EXTRA_URI) ?: run { finish(); return }
        val reportPath = intent.getStringExtra(EXTRA_REPORT) ?: run { finish(); return }
        sourceUri = Uri.parse(uriText)
        try {
            report = JSONObject(File(reportPath).readText(Charsets.UTF_8))
            val array = report.optJSONArray("tracks") ?: JSONArray()
            for (i in 0 until array.length()) tracks += array.getJSONObject(i)
            require(tracks.isNotEmpty()) { "Báo cáo không có vùng chữ để duyệt." }
        } catch (e: Exception) {
            Toast.makeText(this, "Không mở được báo cáo OCR: ${e.message}", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        buildScreen()
        renderTrackList()
        selectTrack(0)
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.rgb(16, 24, 32)) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(24))
        }
        scroll.addView(root)
        setContentView(scroll)
        root.addView(TextView(this).apply {
            text = "DUYỆT VÙNG CHỮ TRUNG QUỐC"
            textSize = 20f; setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Chọn từng vùng để chấp nhận, bỏ qua hoặc chỉnh tọa độ. Đây là bước duyệt mặt nạ đề xuất; chưa xóa điểm ảnh."
            textSize = 13f; setTextColor(0xFFB6C7D8.toInt()); setPadding(0, dp(6), 0, dp(12))
        })
        val previewContainer = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = ImageView(this).apply {
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.TRANSPARENT)
        }
        overlay = BoxOverlayView()
        previewContainer.addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        previewContainer.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(previewContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(220)))
        heading = TextView(this).apply {
            textSize = 15f; setTextColor(0xFF75DDF2.toInt()); setPadding(0, dp(10), 0, dp(6))
        }
        root.addView(heading)
        trackList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(trackList)
        include = CheckBox(this).apply {
            text = "Chấp nhận vùng chữ này để chuẩn bị xóa"
            setTextColor(Color.WHITE)
        }
        root.addView(include)
        root.addView(label("Thời gian bắt đầu (giây)"))
        startTime = field("0")
        root.addView(startTime)
        root.addView(label("Thời gian kết thúc (giây)"))
        endTime = field("0")
        root.addView(endTime)
        root.addView(label("Tọa độ vùng đề xuất (theo tỷ lệ khung hình 0–1)"))
        val row1 = row()
        left = field("Trái"); top = field("Trên")
        row1.addView(left, weightParams()); row1.addView(top, weightParams()); root.addView(row1)
        val row2 = row()
        right = field("Phải"); bottom = field("Dưới")
        row2.addView(right, weightParams()); row2.addView(bottom, weightParams()); root.addView(row2)
        listOf(left, top, right, bottom).forEach { input ->
            input.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshOverlayFromFields()
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
        }
        saveButton = Button(this).apply {
            text = "LƯU DUYỆT VÙNG NÀY"
            setOnClickListener { saveCurrentDecision() }
        }
        root.addView(saveButton, fullParams())
        val all = Button(this).apply {
            text = "LƯU TẤT CẢ VÀ HOÀN TẤT DUYỆT"
            setOnClickListener {
                saveCurrentDecision(showToast = false)
                saveReview()
            }
        }
        root.addView(all, fullParams())
        root.addView(Button(this).apply {
            text = "Quay lại"
            setOnClickListener { finish() }
        }, fullParams())
    }

    private fun renderTrackList() {
        trackList.removeAllViews()
        tracks.forEachIndexed { index, track ->
            val saved = decisions[index]
            val accepted = saved?.optBoolean("approved", false) ?: false
            val button = Button(this).apply {
                text = "${if (index == selectedIndex) "▶ " else ""}Vùng ${index + 1} • ${track.optString("text").take(48)} • ${format(track.optLong("firstSeenMs"))}–${format(track.optLong("lastSeenMs"))} • ${if (accepted) "ĐÃ DUYỆT" else "CHƯA DUYỆT"}"
                isAllCaps = false
                setOnClickListener { saveCurrentDecision(showToast = false); selectTrack(index) }
            }
            trackList.addView(button, fullParams())
        }
    }

    private fun selectTrack(index: Int) {
        if (index !in tracks.indices) return
        selectedIndex = index
        val track = tracks[index]
        val samples = track.optJSONArray("samples") ?: JSONArray()
        val sample = if (samples.length() > 0) samples.getJSONObject(0) else JSONObject()
        val width = sample.optInt("frameWidth", 1).coerceAtLeast(1)
        val height = sample.optInt("frameHeight", 1).coerceAtLeast(1)
        sourceFrameWidth = width
        sourceFrameHeight = height
        val saved = decisions[index]
        heading.text = "Vùng ${index + 1}/${tracks.size}: ${track.optString("text")} • ${track.optInt("observedFrameCount")} lần nhận diện • ${width}×${height}"
        include.isChecked = saved?.optBoolean("approved", false) ?: false
        val first = saved?.optLong("startMs", track.optLong("firstSeenMs")) ?: track.optLong("firstSeenMs")
        val last = saved?.optLong("endMs", track.optLong("lastSeenMs")) ?: track.optLong("lastSeenMs")
        startTime.setText((first / 1000.0).toString())
        endTime.setText((last / 1000.0).toString())
        val frameW = sample.optInt("frameWidth", 1).coerceAtLeast(1)
        val frameH = sample.optInt("frameHeight", 1).coerceAtLeast(1)
        val baseL = sample.optDouble("left", 0.0) / frameW
        val baseT = sample.optDouble("top", 0.0) / frameH
        val baseR = sample.optDouble("right", 0.0) / frameW
        val baseB = sample.optDouble("bottom", 0.0) / frameH
        val l = saved?.optDouble("left", baseL) ?: baseL
        val t = saved?.optDouble("top", baseT) ?: baseT
        val r = saved?.optDouble("right", baseR) ?: baseR
        val b = saved?.optDouble("bottom", baseB) ?: baseB
        left.setText(l.toString()); top.setText(t.toString()); right.setText(r.toString()); bottom.setText(b.toString())
        loadFrame(first)
        renderTrackList()
    }

    private fun loadFrame(timeMs: Long) {
        Thread {
            val retriever = MediaMetadataRetriever()
            var bitmap: Bitmap? = null
            try {
                retriever.setDataSource(this, sourceUri)
                bitmap = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
            } catch (_: Exception) {
            } finally { retriever.release() }
            runOnUiThread {
                previewBitmap?.recycle()
                previewBitmap = bitmap
                preview.setImageBitmap(bitmap)
                overlay.invalidate()
            }
        }.start()
    }

    private fun saveCurrentDecision(showToast: Boolean = true) {
        if (selectedIndex !in tracks.indices) return
        val from = startTime.text.toString().toDoubleOrNull()
        val to = endTime.text.toString().toDoubleOrNull()
        val l = left.text.toString().toDoubleOrNull()
        val t = top.text.toString().toDoubleOrNull()
        val r = right.text.toString().toDoubleOrNull()
        val b = bottom.text.toString().toDoubleOrNull()
        if (from == null || to == null || l == null || t == null || r == null || b == null ||
            from < 0 || to <= from || l < 0 || t < 0 || r > 1 || b > 1 || l >= r || t >= b) {
            Toast.makeText(this, "Thời gian hoặc tọa độ không hợp lệ. Tọa độ phải nằm trong khoảng 0 đến 1.", Toast.LENGTH_LONG).show()
            return
        }
        decisions[selectedIndex] = JSONObject()
            .put("trackId", tracks[selectedIndex].optInt("id"))
            .put("text", tracks[selectedIndex].optString("text"))
            .put("approved", include.isChecked)
            .put("startMs", (from * 1000).toLong())
            .put("endMs", (to * 1000).toLong())
            .put("left", l).put("top", t).put("right", r).put("bottom", b)
            .put("coordinateSpace", "normalized_0_1")
        if (showToast) Toast.makeText(this, "Đã lưu duyệt vùng ${selectedIndex + 1}.", Toast.LENGTH_SHORT).show()
        renderTrackList()
    }

    private fun saveReview() {
        tracks.forEachIndexed { index, track ->
            if (!decisions.containsKey(index)) {
                val samples = track.optJSONArray("samples") ?: JSONArray()
                val sample = if (samples.length() > 0) samples.getJSONObject(0) else JSONObject()
                val fw = sample.optInt("frameWidth", 1).coerceAtLeast(1)
                val fh = sample.optInt("frameHeight", 1).coerceAtLeast(1)
                decisions[index] = JSONObject()
                    .put("trackId", track.optInt("id"))
                    .put("text", track.optString("text"))
                    .put("approved", false)
                    .put("startMs", track.optLong("firstSeenMs"))
                    .put("endMs", track.optLong("lastSeenMs"))
                    .put("left", sample.optDouble("left", 0.0) / fw)
                    .put("top", sample.optDouble("top", 0.0) / fh)
                    .put("right", sample.optDouble("right", 0.0) / fw)
                    .put("bottom", sample.optDouble("bottom", 0.0) / fh)
                    .put("coordinateSpace", "normalized_0_1")
            }
        }
        val approved = decisions.values.count { it.optBoolean("approved") }
        val array = JSONArray()
        decisions.toSortedMap().values.forEach { array.put(it) }
        val output = JSONObject()
            .put("schemaVersion", 1)
            .put("sourceUri", sourceUri.toString())
            .put("sourceReport", intent.getStringExtra(EXTRA_REPORT))
            .put("mode", "review")
            .put("quality", "high")
            .put("runtime", "hybrid")
            .put("approvedCount", approved)
            .put("trackCount", tracks.size)
            .put("tracks", array)
        val dir = File(filesDir, "text_removal_reviews").apply { mkdirs() }
        val file = File(dir, "review_${System.currentTimeMillis()}.json")
        file.writeText(output.toString(2), Charsets.UTF_8)
        getSharedPreferences("dichvideo", MODE_PRIVATE).edit().putString("latest_text_review", file.absolutePath).apply()
        Toast.makeText(this, "Đã lưu duyệt: $approved/${tracks.size} vùng được chấp nhận. Chưa xóa video; dữ liệu duyệt đã lưu.", Toast.LENGTH_LONG).show()
        setResult(RESULT_OK)
        finish()
    }

    private fun refreshOverlayFromFields() {
        if (!::overlay.isInitialized) return
        val l = left.text.toString().toDoubleOrNull() ?: return
        val t = top.text.toString().toDoubleOrNull() ?: return
        val r = right.text.toString().toDoubleOrNull() ?: return
        val b = bottom.text.toString().toDoubleOrNull() ?: return
        overlay.setBox(l, t, r, b, sourceFrameWidth, sourceFrameHeight)
    }

    private inner class BoxOverlayView : View(this@TextRemovalReviewActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFF5252.toInt()
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private var l = 0.0
        private var t = 0.0
        private var r = 0.0
        private var b = 0.0
        private var frameW = 1
        private var frameH = 1

        fun setBox(left: Double, top: Double, right: Double, bottom: Double, width: Int, height: Int) {
            l = left; t = top; r = right; b = bottom
            frameW = width.coerceAtLeast(1); frameH = height.coerceAtLeast(1)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val scale = minOf(width.toFloat() / frameW, height.toFloat() / frameH)
            val drawnW = frameW * scale
            val drawnH = frameH * scale
            val offsetX = (width - drawnW) / 2f
            val offsetY = (height - drawnH) / 2f
            canvas.drawRect(
                offsetX + (l * frameW * scale).toFloat(),
                offsetY + (t * frameH * scale).toFloat(),
                offsetX + (r * frameW * scale).toFloat(),
                offsetY + (b * frameH * scale).toFloat(),
                paint
            )
        }
    }

    private fun label(text: String) = TextView(this).apply { this.text = text; textSize = 12f; setTextColor(0xFFB6C7D8.toInt()); setPadding(0, dp(8), 0, dp(3)) }
    private fun field(hintText: String) = EditText(this).apply {
        hint = hintText; singleLine = true; textSize = 14f; setTextColor(Color.WHITE); setHintTextColor(0xFF8295A8.toInt())
        inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setBackgroundColor(0xFF243447.toInt())
    }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun weightParams() = LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
    private fun fullParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(7) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun format(ms: Long): String = "%02d:%02d".format(ms / 60000, (ms / 1000) % 60)

    override fun onDestroy() {
        previewBitmap?.recycle()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URI = "review_source_uri"
        const val EXTRA_REPORT = "review_report_path"
    }
}
