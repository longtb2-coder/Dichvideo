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
import java.util.Collections
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import org.json.JSONArray
import org.json.JSONObject

/** Hongguo browser with selectable episode discovery and batch direct downloads. */
class HongguoBrowserActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var address: EditText
    private lateinit var pageStatus: TextView
    private lateinit var translationPanel: TextView
    private var pageTranslator: Translator? = null
    private var translationGeneration = 0
    private lateinit var loading: ProgressBar
    private lateinit var episodePanel: LinearLayout
    private lateinit var episodeList: LinearLayout
    private val episodes = mutableListOf<Episode>()
    private val selected = linkedSetOf<Int>()
    private val queue = mutableListOf<Episode>()
    private var queueIndex = 0
    private var batchActive = false
    private var seriesPage: String? = null
    private var pageLoadGeneration = 0
    private var desktopMode = true
    private var mobileUserAgent: String? = null
    // URLs observed while Hongguo player loads; WebView callbacks run off the UI thread.
    private val observedMediaUrls = Collections.synchronizedSet(mutableSetOf<String>())

    private data class Episode(val title: String, val url: String, val seriesId: String? = null, val videoId: String? = null, val available: Boolean? = null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        desktopMode = getSharedPreferences("hongguo_browser", MODE_PRIVATE).getBoolean("desktop_mode", true)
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
        top.addView(Button(this).apply {
            text = "‹"
            setOnClickListener { if (webView.canGoBack()) webView.goBack() else finish() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        address = EditText(this).apply {
            hint = "Địa chỉ Hongguo hoặc link phim"
            isSingleLine = true
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9FB0C0.toInt())
            textSize = 13f
        }
        top.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(Button(this).apply {
            text = "Mở"
            setOnClickListener { loadAddress(address.text.toString()) }
        }, LinearLayout.LayoutParams(dp(56), dp(48)))
        top.addView(Button(this).apply {
            text = "DỊCH"
            contentDescription = "Dịch thông tin phim sang tiếng Việt"
            setOnClickListener { translateCurrentPage() }
        }, LinearLayout.LayoutParams(dp(58), dp(48)))
        top.addView(Button(this).apply {
            text = if (desktopMode) "PC" else "ĐT"
            contentDescription = "Chuyển giao diện máy tính hoặc điện thoại"
            setOnClickListener { setDesktopMode(!desktopMode, reload = true); text = if (desktopMode) "PC" else "ĐT" }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(top)

        pageStatus = TextView(this).apply {
            text = "Đang mở Hongguo…"
            textSize = 12f
            setTextColor(0xFFB8C7D9.toInt())
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        root.addView(pageStatus)
        translationPanel = TextView(this).apply {
            text = "Bản dịch tiếng Việt sẽ hiển thị tại đây."
            textSize = 13f
            setTextColor(0xFFEAF2F8.toInt())
            setBackgroundColor(0xFF1B2A36.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
            visibility = View.GONE
        }
        root.addView(translationPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        loading = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        root.addView(loading, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3)))

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.mediaPlaybackRequiresUserGesture = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.setSupportMultipleWindows(false)
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, value: Int) {
                    loading.progress = value
                    loading.visibility = if (value in 1..99) View.VISIBLE else View.GONE
                }
                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!batchActive) pageStatus.text = title?.takeIf { it.isNotBlank() } ?: "Hongguo"
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): android.webkit.WebResourceResponse? {
                    val uri = request?.url
                    val value = uri?.toString().orEmpty()
                    val path = uri?.path.orEmpty().lowercase()
                    if (uri != null && uri.scheme in listOf("http", "https") &&
                        (path.endsWith(".mp4") || path.endsWith(".m4v") || path.endsWith(".mov") ||
                         path.endsWith(".webm") || path.endsWith(".m3u8") || path.endsWith(".mpd") ||
                         path.endsWith(".ts") || path.contains("/video/"))) {
                        observedMediaUrls.add(value)
                    }
                    return super.shouldInterceptRequest(view, request)
                }
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val target = request?.url ?: return false
                    return if (target.scheme == "http" || target.scheme == "https") false else true
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (!batchActive) {
                        pageStatus.text = "Đã mở trang. Bấm DỊCH để xem tên và nội dung phim bằng tiếng Việt."
                    }
                    if (batchActive) {
                        val generation = ++pageLoadGeneration
                        webView.postDelayed({
                            if (batchActive && generation == pageLoadGeneration) inspectEpisodeMedia(generation)
                        }, 1200)
                    } else if (url != null) address.setText(url)
                }
            }
            setDownloadListener(DownloadListener { url, userAgent, disposition, mimeType, _ ->
                enqueueDownload(url, userAgent, disposition, mimeType, null)
            })
        }
        root.addView(webView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(Button(this).apply {
            text = "LẤY DANH SÁCH TẬP"
            setOnClickListener { discoverEpisodes() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        buttons.addView(Button(this).apply {
            text = "CHỌN TẤT CẢ"
            setOnClickListener { selected.clear(); selected.addAll(episodes.indices); renderEpisodes() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        buttons.addView(Button(this).apply {
            text = "BỎ CHỌN"
            setOnClickListener { selected.clear(); renderEpisodes() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(buttons)
        episodePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val scroll = ScrollView(this)
        episodeList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(episodeList)
        episodePanel.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(125)))
        episodePanel.addView(Button(this).apply {
            text = "TẢI CÁC TẬP ĐÃ CHỌN"
            setOnClickListener { startBatch() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        controls.addView(episodePanel)
        root.addView(controls)
        root.addView(TextView(this).apply {
            text = "Mở phim → lấy danh sách tập → tích chọn → tải hàng loạt. Chỉ tải được tệp video trực tiếp mà trang cho phép."
            textSize = 11f
            setTextColor(0xFF9FB0C0.toInt())
            setPadding(dp(4), dp(5), dp(4), dp(2))
        })
        setContentView(root)
        setDesktopMode(desktopMode, reload = false)
    }

    /** Translate the current Hongguo title and description locally with ML Kit (no API key). */
    private fun translateCurrentPage() {
        if (batchActive) { pageStatus.text = "Đang tải hàng loạt, vui lòng đợi hoàn tất."; return }
        pageStatus.text = "Đang đọc thông tin phim…"
        val js = """(function(){
          function meta(name){var e=document.querySelector('meta[property="'+name+'"],meta[name="'+name+'"]');return e?(e.content||''):'';}
          function clean(v){return String(v||'').replace(/\s+/g,' ').trim().slice(0,1200);}
          function routerData(){try{if(window._ROUTER_DATA)return window._ROUTER_DATA;var e=document.querySelector('script#__ROUTER_DATA__');if(e)return JSON.parse(e.textContent||'{}');}catch(x){}return null;}
          function findSeries(node,depth){if(!node||depth>7)return null;if(Array.isArray(node)){for(var i=0;i<node.length;i++){var a=findSeries(node[i],depth+1);if(a)return a;}return null;}if(typeof node!=='object')return null;
            if(node.seriesDetail&&typeof node.seriesDetail==='object')return node.seriesDetail;
            if(node.series_name||node.seriesName)return node;
            var keys=Object.keys(node);for(var j=0;j<keys.length;j++){var b=findSeries(node[keys[j]],depth+1);if(b)return b;}return null;}
          var router=routerData(),series=findSeries(router,0)||{};
          var title=clean(series.series_name||series.seriesName||meta('og:title')||document.querySelector('h1')?.innerText||document.title);
          var desc=clean(series.series_intro||series.introduction||series.description||series.desc||series.abstract||meta('og:description')||meta('description'));
          var headings=Array.from(document.querySelectorAll('h1,h2')).map(function(e){return clean(e.innerText)}).filter(Boolean).slice(0,5);
          var count=(document.body.innerText.match(/(?:全|共)\s*\d+\s*(?:集|话)/)||[])[0]||'';
          var total=series.accessible_episode_cnt||series.episode_count||series.total_episode||((series.vid_list&&series.vid_list.length)||0);
          if(!count&&total)count='共'+total+'集';
          var controls=Array.from(document.querySelectorAll('button,a,[role="button"]')).map(function(e){return clean(e.innerText||e.getAttribute('aria-label')||e.title)}).filter(function(v){return v&&/[\u3400-\u9fff]/.test(v)}).slice(0,24);
          return JSON.stringify({title:title,description:desc,headings:headings.join(' · '),episodeCount:count,controls:controls,url:location.href});
        })()"""
        webView.evaluateJavascript(js) { raw ->
            val data = runCatching { JSONObject(org.json.JSONTokener(raw ?: "null").nextValue() as String) }.getOrNull()
            if (data == null) { pageStatus.text = "Không đọc được thông tin trang này."; return@evaluateJavascript }
            val title = data.optString("title").takeIf { it.isNotBlank() } ?: "Hongguo"
            val description = data.optString("description")
            val headings = data.optString("headings")
            val episodeCount = data.optString("episodeCount")
            val controls = data.optJSONArray("controls") ?: JSONArray()
            translatePageText(title, description, headings, episodeCount, controls)
        }
    }

    private fun translatePageText(title: String, description: String, headings: String, episodeCount: String, controls: JSONArray) {
        val generation = ++translationGeneration
        pageStatus.text = "Đang chuẩn bị bộ dịch Trung → Việt miễn phí…"
        Thread {
            var translator: Translator? = null
            try {
                translator = Translation.getClient(TranslatorOptions.Builder()
                    .setSourceLanguage(TranslateLanguage.CHINESE)
                    .setTargetLanguage(TranslateLanguage.VIETNAMESE).build())
                Tasks.await(translator.downloadModelIfNeeded())
                fun tr(value: String): String = if (value.isBlank()) "" else Tasks.await(translator!!.translate(value)).trim()
                val translatedTitle = tr(title)
                val translatedDescription = tr(description)
                val translatedHeadings = tr(headings)
                val translatedCount = tr(episodeCount)
                val translatedControls = (0 until minOf(controls.length(), 24)).mapNotNull { index ->
                    val original = controls.optString(index).trim()
                    if (original.isBlank()) null else original to tr(original)
                }
                runOnUiThread {
                    if (isFinishing || generation != translationGeneration) return@runOnUiThread
                    val result = buildString {
                        append("TÊN PHIM: ").append(translatedTitle.ifBlank { title })
                        if (translatedDescription.isNotBlank()) append("\n\nNỘI DUNG: ").append(translatedDescription)
                        if (translatedHeadings.isNotBlank()) append("\n\nTHÔNG TIN KHÁC: ").append(translatedHeadings)
                        if (episodeCount.isNotBlank()) append("\n\nSỐ TẬP TRÊN TRANG: ").append(translatedCount.ifBlank { episodeCount })
                        if (translatedControls.isNotEmpty()) {
                            append("\n\nCÁC NÚT TRÊN TRANG:")
                            translatedControls.forEach { (original, translated) -> append("\n• ").append(translated.ifBlank { original }).append("  (").append(original).append(")") }
                        }
                        append("\n\nTên gốc: ").append(title)
                    }
                    translationPanel.text = result
                    translationPanel.visibility = View.VISIBLE
                    pageStatus.text = "Đã dịch thông tin trang bằng bộ dịch trên thiết bị."
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (generation == translationGeneration) pageStatus.text = "Không dịch được lúc này. Kiểm tra mạng để tải bộ ngôn ngữ Trung–Việt rồi thử lại."
                }
            } finally { translator?.close() }
        }.start()
    }

    private fun setDesktopMode(enabled: Boolean, reload: Boolean) {
        desktopMode = enabled
        getSharedPreferences("hongguo_browser", MODE_PRIVATE).edit().putBoolean("desktop_mode", enabled).apply()
        if (!::webView.isInitialized) return
        val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        if (mobileUserAgent == null) mobileUserAgent = webView.settings.userAgentString
        webView.settings.userAgentString = if (enabled) desktopUa else mobileUserAgent!!
        pageStatus.text = if (enabled) "Đang dùng giao diện máy tính Hongguo." else "Đang dùng giao diện điện thoại Hongguo."
        if (reload) webView.url?.let { webView.loadUrl(it) }
    }

    private fun loadAddress(raw: String) {
        val input = raw.trim()
        if (input.isEmpty()) { pageStatus.text = "Nhập địa chỉ trang phim."; return }
        val normalized = if (input.startsWith("http://") || input.startsWith("https://")) input else "https://" + input
        val uri = runCatching { Uri.parse(normalized) }.getOrNull()
        if (uri == null || uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
            pageStatus.text = "Địa chỉ không hợp lệ."; return
        }
        address.setText(normalized)
        pageStatus.text = "Đang mở trang…"
        webView.loadUrl(normalized)
    }

    /** Read episode-like links currently rendered in the series page DOM. */
    private fun discoverEpisodes() {
        if (batchActive) return
        pageStatus.text = "Đang tìm các tập trên trang phim…"
        val js = """(function(){
          function readRouter(){
            if(window._ROUTER_DATA) return window._ROUTER_DATA;
            var html=document.documentElement.innerHTML, m=html.match(/(?:window\.)?_ROUTER_DATA\s*=\s*(\{)/);
            if(!m) return null;
            var start=m.index+m[0].length-1, depth=0, quote=false, esc=false;
            for(var i=start;i<html.length;i++){
              var ch=html[i];
              if(quote){if(esc)esc=false;else if(ch==='\\')esc=true;else if(ch==='"')quote=false;}
              else if(ch==='"')quote=true;
              else if(ch==='{')depth++;
              else if(ch==='}' && --depth===0){try{return JSON.parse(html.slice(start,i+1));}catch(e){return null;}}
            }
            return null;
          }
          var router=readRouter(), data=null, loader=router&&router.loaderData||{};
          Object.keys(loader).some(function(k){
            var d=loader[k];
            if(d&&d.seriesDetail&&Array.isArray(d.seriesDetail.vid_list)){data=d;return true;}
            return false;
          });
          if(data){
            var detail=data.seriesDetail, sid=String(detail.series_id||data.series_id||'');
            var vids=detail.vid_list.map(String);
            if(/^\d{1,30}$/.test(sid)&&vids.length&&vids.every(function(v){return /^\d{1,30}$/.test(v); })){
              return JSON.stringify({kind:'series',title:String(detail.series_name||document.title||'Phim'),seriesId:sid,
                episodes:vids.map(function(v,i){return {title:'Tập '+(i+1),vid:v,url:'https://hongguoduanju.com/player/'+sid+'/'+v};})});
            }
          }
          var re=/(第\s*)?\d+\s*(集|话|期)|episode\s*\d+|tap\s*\d+/i, out=[], seen={};
          document.querySelectorAll('a[href]').forEach(function(a){
            var t=(a.innerText||a.textContent||a.getAttribute('aria-label')||'').trim().replace(/\s+/g,' ');
            var h=a.href;
            if(!t||!h||!re.test(t)||seen[h]||!/^https?:/i.test(h)) return;
            seen[h]=1; out.push({title:t.slice(0,80),url:h});
          });
          return JSON.stringify({kind:'links',episodes:out});
        })()"""
        webView.evaluateJavascript(js) { raw ->
            val result = runCatching {
                val value = org.json.JSONTokener(raw ?: "null").nextValue() as String
                JSONObject(value)
            }.getOrNull()
            val array = result?.optJSONArray("episodes")
            val sid = result?.optString("seriesId")?.takeIf { it.isNotBlank() && it != "null" }
            episodes.clear()
            selected.clear()
            if (array != null) for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val title = item.optString("title")
                val url = item.optString("url")
                val vid = item.optString("vid").takeIf { it.isNotBlank() && it != "null" }
                // Hongguo's accessible_episode_cnt is not a reliable per-device entitlement
                // signal: desktop and mobile layouts can expose different values.
                // Keep episodes selectable and verify access by opening the actual player.
                if (title.isNotBlank() && url.startsWith("http"))
                    episodes.add(Episode(title, url, sid, vid, null))
            }
            if (episodes.isEmpty()) {
                pageStatus.text = "Không tìm thấy dữ liệu tập phim trên trang. Hãy mở đúng trang chi tiết/phát phim rồi thử lại."
                episodePanel.visibility = View.GONE
            } else {
                selected.addAll(episodes.indices)
                renderEpisodes()
                episodePanel.visibility = View.VISIBLE
                pageStatus.text = "Đã lấy " + episodes.size + " tập. Quyền xem sẽ được kiểm tra khi mở từng tập."
            }
        }
    }

    private fun renderEpisodes() {
        episodeList.removeAllViews()
        episodes.forEachIndexed { index, episode ->
            episodeList.addView(CheckBox(this).apply {
                text = episode.title + if (episode.available == false) " · Bị trang từ chối" else " · Chưa xác minh"
                textSize = 13f
                setTextColor(if (episode.available == false) 0xFF81909E.toInt() else 0xFFEAF2F8.toInt())
                isEnabled = episode.available != false
                isChecked = selected.contains(index)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected.add(index) else selected.remove(index)
                }
            })
        }
        pageStatus.text = "Đã chọn " + selected.size + "/" + episodes.size + " tập."
    }

    private fun startBatch() {
        if (selected.isEmpty()) { pageStatus.text = "Bạn chưa chọn tập nào."; return }
        queue.clear()
        selected.sorted().forEach { index -> episodes.getOrNull(index)?.let { queue.add(it) } }
        seriesPage = webView.url
        queueIndex = 0
        observedMediaUrls.clear()
        batchActive = true
        pageStatus.text = "Đang kiểm tra nguồn video của " + queue.size + " tập…"
        webView.loadUrl(queue.first().url)
    }

    /** Visit each selected episode and enqueue only ordinary direct video files. */
    private fun inspectEpisodeMedia(generation: Int, attempt: Int = 0) {
        val currentEpisode = queue.getOrNull(queueIndex)
        val expectedVid = JSONObject.quote(currentEpisode?.videoId ?: "")
        val expectedSid = JSONObject.quote(currentEpisode?.seriesId ?: "")
        val js = """(function(){
          var expectedVid=__VID__, expectedSid=__SID__, result={url:'',stream:'',reason:'NO_PUBLIC_MEDIA'};
          function readRouter(){
            if(window._ROUTER_DATA)return window._ROUTER_DATA;
            var html=document.documentElement.innerHTML,m=html.match(/(?:window\.)?_ROUTER_DATA\s*=\s*(\{)/);
            if(!m)return null;var start=m.index+m[0].length-1,depth=0,q=false,e=false;
            for(var i=start;i<html.length;i++){var ch=html[i];if(q){if(e)e=false;else if(ch==='\\')e=true;else if(ch==='"')q=false;}
              else if(ch==='"')q=true;else if(ch==='{')depth++;else if(ch==='}'&&--depth===0){try{return JSON.parse(html.slice(start,i+1));}catch(x){return null;}}}
            return null;
          }
          var router=readRouter(),loader=router&&router.loaderData||{},data=null;
          Object.keys(loader).some(function(k){var d=loader[k];if(d&&String(d.vid||'')===expectedVid){data=d;return true;}return false;});
          if(data&&(data.protectedPlayback===true||data.publicVideoSeo&&data.publicVideoSeo.available===false)){
            result.reason='LOCKED_OR_PROTECTED';return JSON.stringify(result);
          }
          var expectedPath=location.pathname;
          document.querySelectorAll('script[type="application/ld+json"]').forEach(function(s){
            var parsed;try{parsed=JSON.parse(s.textContent||'{}');}catch(e){return;}
            (Array.isArray(parsed)?parsed:[parsed]).forEach(function(v){
              if(!v||v['@type']!=='VideoObject'||!v.contentUrl||!v.url)return;
              try{
                var page=new URL(v.url,location.href),media=new URL(v.contentUrl,location.href);
                if(page.origin!==location.origin)return;
                var exactPage=page.pathname===expectedPath;
                var canonicalPage=expectedSid&&page.pathname==='/player/'+expectedSid&&
                  media.pathname.indexOf('/video/public/'+expectedVid+'/')===0;
                if(!exactPage&&!canonicalPage)return;
                if(expectedVid&&media.pathname.indexOf('/video/public/'+expectedVid+'/')!==0)return;
                if(!/^https?:$/.test(media.protocol))return;
                result.url=media.href;result.reason=''; 
              }catch(e){}
            });
          });
          function accept(u){
            try{
              var media=new URL(u,location.href);
              if(!/^https?:$/.test(media.protocol))return;
              var p=media.pathname.toLowerCase();
              if(expectedVid && p.indexOf('/video/public/'+expectedVid+'/')<0 && p.indexOf(expectedVid)<0)return;
              if(/\\.(m3u8|mpd)(?:$)/i.test(p)){result.stream=media.href;return;}
              if(/\\.(mp4|m4v|mov|webm|3gp)(?:$)/i.test(p))result.url=media.href;
            }catch(e){}
          }
          if(!result.url){
            document.querySelectorAll('video,video source,source').forEach(function(v){accept(v.currentSrc||v.src||v.getAttribute('src')||'');});
          }
          try{performance.getEntriesByType('resource').forEach(function(e){accept(e.name||'');});}catch(e){}
          return JSON.stringify(result);
        })()""".replace("__VID__", expectedVid).replace("__SID__", expectedSid)
        webView.evaluateJavascript(js) { raw ->
            if (!batchActive || generation != pageLoadGeneration) return@evaluateJavascript
            val result = runCatching {
                val value = org.json.JSONTokener(raw ?: "null").nextValue() as String
                JSONObject(value)
            }.getOrNull()
            val direct = result?.optString("url").orEmpty()
            val stream = result?.optString("stream").orEmpty()
            val reason = result?.optString("reason").orEmpty()
            val ep = queue.getOrNull(queueIndex)
            val observed = synchronized(observedMediaUrls) { observedMediaUrls.toList() }
            val candidate = (listOf(direct) + observed).firstOrNull { it.isNotBlank() && isDirectVideo(it) && (it == direct || observed.size == 1 || ep?.videoId.isNullOrBlank() || it.contains(ep!!.videoId!!)) }.orEmpty()
            if (ep != null && candidate.isNotBlank()) {
                val mime = when (candidate.substringBefore('?').substringAfterLast('.', "").lowercase()) {
                    "webm" -> "video/webm"
                    "mov" -> "video/quicktime"
                    "3gp" -> "video/3gpp"
                    else -> "video/mp4"
                }
                enqueueDownload(candidate, webView.settings.userAgentString, null, mime, ep.title)
                pageStatus.text = "Đã tìm thấy nguồn video trực tiếp tập " + (queueIndex + 1) + "/" + queue.size + ". Đang đưa vào tải…"
            } else if (ep != null && stream.isNotBlank()) {
                pageStatus.text = "Đã nhận diện luồng HLS/DASH ở tập " + (queueIndex + 1) + "/" + queue.size + ". Phiên bản này chưa ghép luồng thành MP4; không tải playlist giả làm video."
            } else if (ep != null && attempt < 9 && reason != "LOCKED_OR_PROTECTED") {
                pageStatus.text = "Đang chờ trình phát cung cấp nguồn video… (" + (attempt + 1) + "/10)"
                webView.postDelayed({ if (batchActive && generation == pageLoadGeneration) inspectEpisodeMedia(generation, attempt + 1) }, 900)
                return@evaluateJavascript
            } else if (ep != null) {
                pageStatus.text = when (reason) {
                    "LOCKED_OR_PROTECTED" -> "Tập " + (queueIndex + 1) + "/" + queue.size + ": trang đánh dấu tập khóa hoặc phát có bảo vệ."
                    else -> "Không tìm thấy tệp video tải trực tiếp cho tập " + (queueIndex + 1) + "/" + queue.size + "."
                }
            }
            observedMediaUrls.clear()
            queueIndex++
            if (queueIndex < queue.size) {
                webView.postDelayed({ observedMediaUrls.clear(); webView.loadUrl(queue[queueIndex].url) }, 700)
            } else {
                batchActive = false
                val backToSeries = seriesPage
                if (!backToSeries.isNullOrBlank()) webView.loadUrl(backToSeries)
                pageStatus.text = "Đã kiểm tra " + queue.size + " tập. Các tệp trực tiếp hợp lệ đã được gửi cho Android Download Manager."
            }
        }
    }

    private fun isDirectVideo(raw: String): Boolean {
        if (raw.isBlank()) return false
        val value = raw.lowercase().substringBefore('?')
        if (value.endsWith(".m3u8") || value.endsWith(".mpd")) return false
        return listOf(".mp4", ".m4v", ".mov", ".webm", ".3gp", ".ts").any { value.endsWith(it) }
    }

    private fun enqueueDownload(url: String, userAgent: String?, disposition: String?, mimeType: String?, episodeName: String?) {
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        if (uri == null || uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank()) {
            if (episodeName == null) Toast.makeText(this, "Nguồn tải không hợp lệ.", Toast.LENGTH_LONG).show()
            return
        }
        val guessed = android.webkit.URLUtil.guessFileName(url, disposition, mimeType)
        val prefix = episodeName?.replace(Regex("""[\\/:*?"<>|]"""), "_")?.take(45)
        val name = ((prefix?.plus("_") ?: "") + guessed).replace(Regex("""[\\/:*?"<>|]"""), "_").take(150)
        val request = DownloadManager.Request(uri).apply {
            setTitle(name)
            setDescription("DICHVIDEO AI · tải từ Hongguo")
            setMimeType(mimeType ?: "application/octet-stream")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setAllowedOverMetered(true)
            setAllowedOverRoaming(false)
            addRequestHeader("User-Agent", userAgent ?: webView.settings.userAgentString)
            webView.url?.let { addRequestHeader("Referer", it) }
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let { addRequestHeader("Cookie", it) }
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
        }
        try {
            val id = (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            if (episodeName == null) {
                pageStatus.text = "Android đã nhận tác vụ tải trực tiếp (mã " + id + ")."
                Toast.makeText(this, "Đã bắt đầu tải: " + name, Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            pageStatus.text = "Không thể bắt đầu tải: " + (e.message ?: "lỗi hệ thống")
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        translationGeneration++
        pageTranslator?.close()
        if (::webView.isInitialized) { webView.stopLoading(); webView.destroy() }
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_URL = "hongguo_initial_url"
        const val DEFAULT_URL = "https://hongguoduanju.com/"
    }
}
