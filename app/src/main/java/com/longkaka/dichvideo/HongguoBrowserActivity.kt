package com.longkaka.dichvideo

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** In-app Hongguo browser. Android DownloadManager owns direct file transfers. */
class HongguoBrowserActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var address: EditText
    private lateinit var pageStatus: TextView
    private lateinit var loading: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildBrowserUi()
        loadAddress(intent.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() } ?: DEFAULT_URL)
    }

    private fun buildBrowserUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101820.toInt())
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val back = Button(this).apply {
            text = "‹"
            contentDescription = "Quay lại trang trước"
            setOnClickListener { if (webView.canGoBack()) webView.goBack() else finish() }
        }
        address = EditText(this).apply {
            hint = "Địa chỉ Hongguo hoặc link phim"
            isSingleLine = true
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9FB0C0.toInt())
            textSize = 13f
        }
        val go = Button(this).apply {
            text = "Mở"
            setOnClickListener { loadAddress(address.text.toString()) }
        }
        top.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
        top.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(go, LinearLayout.LayoutParams(dp(64), dp(48)))
        root.addView(top)

        pageStatus = TextView(this).apply {
            text = "Đang mở Hongguo…"
            textSize = 12f
            setTextColor(0xFFB8C7D9.toInt())
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        root.addView(pageStatus, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        loading = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        root.addView(loading, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(3)
        ))

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.mediaPlaybackRequiresUserGesture = true
            settings.setSupportMultipleWindows(false)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loading.progress = newProgress
                    loading.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                }
                override fun onReceivedTitle(view: WebView?, title: String?) {
                    pageStatus.text = title?.takeIf { it.isNotBlank() } ?: view?.url ?: "Hongguo"
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val target = request?.url ?: return false
                    return if (target.scheme == "http" || target.scheme == "https") false else {
                        pageStatus.text = "Liên kết ngoài không được mở trong trình duyệt này."
                        true
                    }
                }
            }
            setDownloadListener(DownloadListener { url, userAgent, disposition, mimeType, _ ->
                enqueueDownload(url, userAgent, disposition, mimeType)
            })
        }
        root.addView(webView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        val hint = TextView(this).apply {
            text = "Tìm phim → mở trang tập → bấm nút tải nếu website có. Tải trực tiếp sẽ tiếp tục bằng Android Download Manager."
            textSize = 12f
            setTextColor(0xFF9FB0C0.toInt())
            setPadding(dp(4), dp(8), dp(4), dp(4))
        }
        root.addView(hint)
        setContentView(root)
    }

    private fun loadAddress(raw: String) {
        val input = raw.trim()
        if (input.isEmpty()) {
            pageStatus.text = "Nhập địa chỉ trang phim."
            return
        }
        val normalized = if (input.startsWith("http://") || input.startsWith("https://")) input else "https://$input"
        val uri = runCatching { Uri.parse(normalized) }.getOrNull()
        if (uri == null || uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
            pageStatus.text = "Địa chỉ không hợp lệ. Chỉ hỗ trợ HTTP/HTTPS."
            return
        }
        address.setText(normalized)
        pageStatus.text = "Đang mở trang…"
        webView.loadUrl(normalized)
    }

    private fun enqueueDownload(url: String, userAgent: String?, disposition: String?, mimeType: String?) {
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        if (uri == null || uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
            Toast.makeText(this, "Nguồn tải không hợp lệ.", Toast.LENGTH_LONG).show()
            return
        }
        val fileName = android.webkit.URLUtil.guessFileName(url, disposition, mimeType)
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .take(120)
        val request = DownloadManager.Request(uri).apply {
            setTitle(fileName)
            setDescription("DICHVIDEO AI · tải từ Hongguo")
            setMimeType(mimeType ?: "application/octet-stream")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setAllowedOverMetered(true)
            setAllowedOverRoaming(false)
            addRequestHeader("User-Agent", userAgent ?: webView.settings.userAgentString)
            val cookies = CookieManager.getInstance().getCookie(url)
            if (!cookies.isNullOrBlank()) addRequestHeader("Cookie", cookies)
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
        }
        try {
            val id = (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            pageStatus.text = "Android đã nhận tác vụ tải trực tiếp (mã $id)."
            Toast.makeText(this, "Đã bắt đầu tải: $fileName", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            pageStatus.text = "Không thể bắt đầu tải: ${e.message ?: "lỗi hệ thống"}"
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_URL = "hongguo_initial_url"
        const val DEFAULT_URL = "https://hongguoduanju.com/"
    }
}
