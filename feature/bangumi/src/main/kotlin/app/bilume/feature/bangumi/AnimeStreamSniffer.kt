package app.bilume.feature.bangumi

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.ValueCallback
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 外源番剧播放地址的纯 Kotlin 判定与挑选逻辑（不依赖 Android）。
 */
internal object AnimeStreamUrlDetector {
    const val MOBILE_UA: String =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

    private val AD_HOST_KEYWORDS = listOf(
        "doubleclick",
        "googlesyndication",
        "analytics",
        "adservice",
    )
    private val AD_PATH_KEYWORDS = listOf(
        "doubleclick",
        "googlesyndication",
        "analytics",
        "adservice",
        "/ad/",
        "/ads/",
    )
    private val IGNORED_EXTENSIONS = listOf(
        ".ts",
        ".jpg",
        ".jpeg",
        ".png",
        ".webp",
        ".gif",
        ".css",
        ".js",
        ".woff",
        ".woff2",
    )
    private val IFRAME_PLAYER_KEYWORDS = listOf(
        "player" to 40,
        "play" to 30,
        "video" to 30,
        "vod" to 30,
        "embed" to 25,
        "stream" to 20,
        "iframe" to 15,
        "movie" to 15,
        "live" to 10,
    )
    private val IFRAME_AD_HOST_KEYWORDS = AD_HOST_KEYWORDS + listOf(
        "adsense",
        "advertising",
        "adnxs",
        "exoclick",
        "popads",
        "trafficjunky",
    )
    private val IFRAME_AD_PATH_KEYWORDS = AD_PATH_KEYWORDS + listOf(
        "adsense",
        "advertising",
    )
    private val IFRAME_ASSET_EXTENSIONS = listOf(
        ".js",
        ".mjs",
        ".css",
        ".jpg",
        ".jpeg",
        ".png",
        ".webp",
        ".gif",
        ".svg",
        ".ico",
        ".woff",
        ".woff2",
        ".ttf",
        ".otf",
    )

    /**
     * 从候选字符串中提取可播放媒体 URL。
     *
     * 仅接受 http/https；忽略图片、脚本、样式、字体与分片后缀；拒绝广告/统计 host 与路径；
     * 路径或 query 含 m3u8 关键字或 `.mp4` 时返回去空白后的原 URL。
     */
    fun extractMediaUrl(rawUrl: String): String? {
        val url = rawUrl.trim()
        if (url.isEmpty()) return null
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null

        val authorityStart = url.indexOf("://") + 3
        val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
            .let { if (it < 0) url.length else it }
        if (authorityEnd <= authorityStart) return null

        val authority = url.substring(authorityStart, authorityEnd)
        val host = authority.substringAfterLast('@').substringBefore(':').lowercase()
        if (host.isEmpty()) return null
        if (AD_HOST_KEYWORDS.any { host.contains(it) }) return null

        val pathAndQuery = pathAndQuery(url, authorityEnd)
        if (pathAndQuery.isEmpty()) return null
        val pathLower = pathAndQuery.substringBefore('?').lowercase()
        if (IGNORED_EXTENSIONS.any { pathLower.endsWith(it) }) return null

        val pathAndQueryLower = pathAndQuery.lowercase()
        if (AD_PATH_KEYWORDS.any { pathAndQueryLower.contains(it) }) return null

        val isHls = pathAndQueryLower.contains("m3u8")
        val isMp4 = pathAndQueryLower.contains(".mp4")
        return if (isHls || isMp4) url else null
    }

    /**
     * 接受来自 video.currentSrc 的直接媒体地址。部分 CDN（如 bytepluscdn）的播放地址不带扩展名，
     * 仅能通过 video 元素确认它是媒体；仍排除静态资源与广告地址。
     */
    fun extractDirectMediaUrl(rawUrl: String): String? {
        val url = rawUrl.trim()
        if (url.isEmpty()) return null
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null

        val authorityStart = url.indexOf("://") + 3
        val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
            .let { if (it < 0) url.length else it }
        if (authorityEnd <= authorityStart) return null
        val authority = url.substring(authorityStart, authorityEnd)
        val host = authority.substringAfterLast('@').substringBefore(':').lowercase()
        if (host.isEmpty() || AD_HOST_KEYWORDS.any { host.contains(it) }) return null

        val pathAndQuery = pathAndQuery(url, authorityEnd)
        if (pathAndQuery.isEmpty()) return null
        val pathLower = pathAndQuery.substringBefore('?').lowercase()
        if (IGNORED_EXTENSIONS.any { pathLower.endsWith(it) }) return null
        if (AD_PATH_KEYWORDS.any { pathAndQuery.lowercase().contains(it) }) return null
        return url
    }

    /**
     * 从候选列表中挑选最佳地址：优先 m3u8，其次 mp4；同类型取最早出现；去重保序。
     */
    fun pickBest(candidates: List<String>): String? {
        val seen = LinkedHashSet<String>()
        val accepted = ArrayList<String>(candidates.size)
        for (candidate in candidates) {
            val url = extractMediaUrl(candidate) ?: continue
            if (seen.add(url)) accepted.add(url)
        }
        return accepted.firstOrNull { isHlsCandidate(it) } ?: accepted.firstOrNull()
    }

    /**
     * 从 iframe 候选列表中挑选最匹配的播放器地址。
     *
     * 仅接受 http/https 且非当前页自身；排除广告/统计 host 与路径、图片/脚本/样式等资源后缀；
     * 优先 query 含 `url=` 的候选，其次 host/path 含 player/play/video/vod/embed/stream 等关键字者。
     */
    fun pickPlayerIframe(candidates: List<String>, currentUrl: String? = null): String? {
        val current = currentUrl?.trim().orEmpty()
        var best: String? = null
        var bestScore = 0
        val seen = HashSet<String>()
        for (rawUrl in candidates) {
            val url = rawUrl.trim()
            if (url.isEmpty() || !seen.add(url)) continue
            val lower = url.lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) continue

            val authorityStart = url.indexOf("://") + 3
            val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
                .let { if (it < 0) url.length else it }
            if (authorityEnd <= authorityStart) continue
            val authority = url.substring(authorityStart, authorityEnd)
            val host = authority.substringAfterLast('@').substringBefore(':').lowercase()
            if (host.isEmpty()) continue
            if (current.isNotEmpty() && isSamePageUrl(url, current)) continue

            val pathAndQuery = pathAndQuery(url, authorityEnd)
            if (pathAndQuery.isEmpty()) continue
            val pathLower = pathAndQuery.substringBefore('?').lowercase()
            if (IFRAME_ASSET_EXTENSIONS.any { pathLower.endsWith(it) }) continue

            val pathAndQueryLower = pathAndQuery.lowercase()
            if (isAdIframeHost(host) || IFRAME_AD_PATH_KEYWORDS.any { pathAndQueryLower.contains(it) }) continue

            val queryLower = pathAndQuery.substringAfter('?', "").lowercase()
            val hasUrlParam = queryLower.contains("url=")
            val hostAndPath = host + pathLower
            var keywordScore = 0
            for ((keyword, score) in IFRAME_PLAYER_KEYWORDS) {
                if (hostAndPath.contains(keyword)) keywordScore = maxOf(keywordScore, score)
            }
            if (!hasUrlParam && keywordScore == 0) continue

            val score = (if (hasUrlParam) 100 else 0) + keywordScore
            if (score > bestScore) {
                bestScore = score
                best = url
            }
        }
        return best
    }

    private fun isAdIframeHost(host: String): Boolean {
        if (IFRAME_AD_HOST_KEYWORDS.any { host.contains(it) }) return true
        return host.split('.').any { it == "ad" || it == "ads" }
    }

    private fun isSamePageUrl(candidate: String, current: String): Boolean {
        fun normalize(url: String): String {
            val trimmed = url.trim().substringBefore('#')
            val schemeEnd = trimmed.indexOf("://")
            if (schemeEnd < 0) return trimmed.trimEnd('/')
            val authorityStart = schemeEnd + 3
            val authorityEnd = trimmed.indexOfAny(charArrayOf('/', '?'), authorityStart)
                .let { if (it < 0) trimmed.length else it }
            val schemeAndHost = trimmed.substring(0, authorityEnd).lowercase()
            val rest = trimmed.substring(authorityEnd).trimEnd('/')
            return schemeAndHost + rest
        }
        return normalize(candidate) == normalize(current)
    }

    /** 外源媒体请求头：Referer 指向规则页面，UA 使用移动端标识。 */
    fun streamHeaders(pageUrl: String): Map<String, String> = mapOf(
        "Referer" to pageUrl,
        "User-Agent" to MOBILE_UA,
    )

    private fun pathAndQuery(url: String, authorityEnd: Int): String {
        val hashIndex = url.indexOf('#', authorityEnd)
        val end = if (hashIndex >= 0) hashIndex else url.length
        if (end <= authorityEnd) return ""
        return url.substring(authorityEnd, end)
    }

    private fun isHlsCandidate(url: String): Boolean {
        val authorityStart = url.indexOf("://") + 3
        val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
            .let { if (it < 0) url.length else it }
        return pathAndQuery(url, authorityEnd).lowercase().contains("m3u8")
    }
}

private class AnimeSnifferState {
    private val lock = Any()
    private val candidates = LinkedHashSet<String>()
    private val directCandidates = LinkedHashSet<String>()
    val finished = AtomicBoolean(false)
    val drilled = AtomicBoolean(false)

    fun add(url: String?) {
        if (url.isNullOrBlank()) return
        synchronized(lock) { candidates.add(url) }
    }

    fun addDirect(url: String?) {
        if (url.isNullOrBlank()) return
        synchronized(lock) { directCandidates.add(url) }
    }

    fun snapshot(): List<String> = synchronized(lock) { candidates.toList() }

    fun firstDirect(): String? = synchronized(lock) { directCandidates.firstOrNull() }
}

private const val SNIFFER_POLL_INTERVAL_MS = 600L
private const val SNIFFER_TIMEOUT_MS = 30_000L
private const val SNIFFER_POLL_SCRIPT = """(function() {
  try {
    window.__bilumeMediaUrls = window.__bilumeMediaUrls || [];
    window.__bilumeDirectMediaUrls = window.__bilumeDirectMediaUrls || [];
    function accept(u) {
      try {
        if (!u || typeof u !== 'string') return;
        u = u.trim();
        try { u = new URL(u, location.href).href; } catch (e) { return; }
        if (!/^https?:\/\//i.test(u)) return;
        var lower = u.toLowerCase();
        if (lower.indexOf('m3u8') < 0 && lower.indexOf('.mp4') < 0) return;
        if (window.__bilumeMediaUrls.indexOf(u) < 0) window.__bilumeMediaUrls.push(u);
      } catch (e) {}
    }
    function acceptDirect(u) {
      try {
        if (!u || typeof u !== 'string') return;
        u = u.trim();
        if (!/^https?:\/\//i.test(u)) return;
        var lower = u.toLowerCase();
        if (/\.(ts|jpg|jpeg|png|webp|gif|css|js|woff2?)(\?|#|$)/i.test(lower)) return;
        if (window.__bilumeDirectMediaUrls.indexOf(u) < 0) window.__bilumeDirectMediaUrls.push(u);
      } catch (e) {}
    }
    try {
      var nodes = document.querySelectorAll('video, source');
      for (var i = 0; i < nodes.length; i++) {
        acceptDirect(nodes[i].currentSrc || nodes[i].src || '');
      }
    } catch (e) {}
    try {
      var resources = performance.getEntriesByType('resource') || [];
      for (var j = 0; j < resources.length; j++) {
        accept(resources[j].name || '');
      }
    } catch (e) {}
    try {
      var videos = document.querySelectorAll('video');
      for (var k = 0; k < videos.length; k++) {
        var v = videos[k];
        v.muted = true;
        var p = v.play();
        if (p && p.catch) p.catch(function() {});
      }
    } catch (e) {}
  } catch (e) {}
  var combined = [];
  var direct = window.__bilumeDirectMediaUrls || [];
  for (var d = 0; d < direct.length; d++) combined.push('direct|' + direct[d]);
  var media = window.__bilumeMediaUrls || [];
  for (var m = 0; m < media.length; m++) combined.push(media[m]);
  return combined.join('\n');
})()"""

private val SNIFFER_PROBE_SCRIPT: String = """
(function() {
  try {
    var media = [];
    function accept(u) {
      try {
        if (!u || typeof u !== 'string') return;
        u = u.trim();
        try { u = new URL(u, location.href).href; } catch (e) { return; }
        if (!/^https?:\/\//i.test(u)) return;
        var lower = u.toLowerCase();
        if (lower.indexOf('m3u8') < 0 && lower.indexOf('.mp4') < 0) return;
        if (media.indexOf(u) < 0) media.push(u);
      } catch (e) {}
    }
    try {
      var nodes = document.querySelectorAll('video, source');
      for (var i = 0; i < nodes.length; i++) {
        accept(nodes[i].currentSrc || nodes[i].src || '');
      }
    } catch (e) {}
    try {
      var resources = performance.getEntriesByType('resource') || [];
      for (var j = 0; j < resources.length; j++) {
        accept(resources[j].name || '');
      }
    } catch (e) {}
    var iframes = [];
    try {
      var frames = document.querySelectorAll('iframe');
      for (var k = 0; k < frames.length; k++) {
        var frame = frames[k];
        var src = frame.getAttribute('src') || frame.getAttribute('data-src') || '';
        src = (src || '').trim();
        if (!src) continue;
        try { src = new URL(src, location.href).href; } catch (e) {}
        if (iframes.indexOf(src) < 0) iframes.push(src);
      }
    } catch (e) {}
    return JSON.stringify({ media: media, iframes: iframes });
  } catch (e) {
    return '';
  }
})()
""".trimIndent()

private val SNIFFER_INJECT_SCRIPT: String = """
(function() {
  try {
    window.__bilumeMediaUrls = window.__bilumeMediaUrls || [];
    function accept(u) {
      try {
        if (!u || typeof u !== 'string') return;
        u = u.trim();
        try { u = new URL(u, location.href).href; } catch (e) { return; }
        if (!/^https?:\/\//i.test(u)) return;
        var lower = u.toLowerCase();
        if (lower.indexOf('m3u8') < 0 && lower.indexOf('.mp4') < 0) return;
        if (window.__bilumeMediaUrls.indexOf(u) < 0) window.__bilumeMediaUrls.push(u);
      } catch (e) {}
    }
    try {
      var nodes = document.querySelectorAll('video, source');
      for (var i = 0; i < nodes.length; i++) {
        accept(nodes[i].currentSrc || nodes[i].src || '');
      }
    } catch (e) {}
    try {
      var resources = performance.getEntriesByType('resource') || [];
      for (var j = 0; j < resources.length; j++) {
        accept(resources[j].name || '');
      }
    } catch (e) {}
    if (!window.__bilumeHooksInstalled) {
      window.__bilumeHooksInstalled = true;
      try {
        var origOpen = XMLHttpRequest.prototype.open;
        XMLHttpRequest.prototype.open = function(method, url) {
          accept(url);
          return origOpen.apply(this, arguments);
        };
      } catch (e) {}
      try {
        if (window.fetch) {
          var origFetch = window.fetch;
          window.fetch = function(input) {
            try {
              accept(typeof input === 'string' ? input : (input && input.url) || '');
            } catch (e) {}
            return origFetch.apply(this, arguments);
          };
        }
      } catch (e) {}
    }
    try {
      var videos = document.querySelectorAll('video');
      for (var k = 0; k < videos.length; k++) {
        var v = videos[k];
        v.muted = true;
        var p = v.play();
        if (p && p.catch) p.catch(function() {});
      }
    } catch (e) {}
  } catch (e) {}
})();
""".trimIndent()

/**
 * 隐藏 WebView 流嗅探器：加载规则页面，捕获 m3u8/mp4 媒体请求后回调一次 [onResolved]。
 *
 * - 通过 [WebViewClient.shouldInterceptRequest]、页面脚本与 performance 资源记录取并集；
 * - 页面加载后每 600ms 读取 `window.__bilumeMediaUrls`，30 秒未捕获到地址时回调一次 [onTimeout]；
 * - [retryKey] 变化时重建 WebView；离屏 dispose 时停止加载并销毁 WebView。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AnimeStreamSniffer(
    pageUrl: String,
    retryKey: Int,
    onResolved: (String) -> Unit,
    onTimeout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    key(pageUrl, retryKey) {
        AnimeStreamSnifferHost(
            pageUrl = pageUrl,
            onResolved = onResolved,
            onTimeout = onTimeout,
            modifier = modifier,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AnimeStreamSnifferHost(
    pageUrl: String,
    onResolved: (String) -> Unit,
    onTimeout: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val state = remember { AnimeSnifferState() }
    val currentOnResolved = rememberUpdatedState(onResolved)
    val currentOnTimeout = rememberUpdatedState(onTimeout)

    val resolveIfReady: (WebView) -> Unit = remember(state) {
        { webView ->
            if (!state.finished.get()) {
                val best = AnimeStreamUrlDetector.pickBest(state.snapshot()) ?: state.firstDirect()
                if (best != null && state.finished.compareAndSet(false, true)) {
                    webView.stopLoading()
                    webView.loadUrl("about:blank")
                    currentOnResolved.value(best)
                }
            }
        }
    }
    val failOnce: () -> Unit = remember(state) {
        {
            if (state.finished.compareAndSet(false, true)) {
                currentOnTimeout.value()
            }
        }
    }

    val webView = remember {
        val web = WebView(context)
        web.setBackgroundColor(AndroidColor.TRANSPARENT)
        web.isFocusable = false
        web.isFocusableInTouchMode = false
        web.setOnTouchListener { _, _ -> true }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            userAgentString = AnimeStreamUrlDetector.MOBILE_UA
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                if (state.finished.get()) return null
                val url = request.url?.toString() ?: return null
                val mediaUrl = AnimeStreamUrlDetector.extractMediaUrl(url)
                if (mediaUrl != null) {
                    state.add(mediaUrl)
                    view.post { resolveIfReady(view) }
                    return null
                }
                if (!state.drilled.get() && !request.isForMainFrame) {
                    val frameUrl = AnimeStreamUrlDetector.pickPlayerIframe(listOf(url), null)
                    if (frameUrl != null && state.drilled.compareAndSet(false, true)) {
                        view.post {
                            if (!state.finished.get()) {
                                view.stopLoading()
                                view.loadUrl(
                                    frameUrl,
                                    mapOf(
                                        "Referer" to pageUrl,
                                        "User-Agent" to AnimeStreamUrlDetector.MOBILE_UA,
                                    ),
                                )
                            }
                        }
                    }
                }
                return null
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (state.finished.get()) return
                if (url.isNullOrBlank() || url == "about:blank") return
                if (state.drilled.get()) {
                    view.evaluateJavascript(SNIFFER_INJECT_SCRIPT, null)
                    return
                }
                view.evaluateJavascript(SNIFFER_PROBE_SCRIPT, ValueCallback { raw ->
                    if (state.finished.get()) return@ValueCallback
                    val probe = parseProbeResult(raw)
                    val media = probe.media.mapNotNull { AnimeStreamUrlDetector.extractMediaUrl(it) }
                    if (media.isNotEmpty()) {
                        for (mediaUrl in media) state.add(mediaUrl)
                        view.evaluateJavascript(SNIFFER_INJECT_SCRIPT, null)
                        resolveIfReady(view)
                        return@ValueCallback
                    }
                    val playerIframe = AnimeStreamUrlDetector.pickPlayerIframe(probe.iframes, url)
                    if (playerIframe != null && state.drilled.compareAndSet(false, true)) {
                        view.loadUrl(
                            playerIframe,
                            mapOf(
                                "Referer" to pageUrl,
                                "User-Agent" to AnimeStreamUrlDetector.MOBILE_UA,
                            ),
                        )
                        return@ValueCallback
                    }
                    view.evaluateJavascript(SNIFFER_INJECT_SCRIPT, null)
                })
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError?,
            ) {
                if (state.finished.get()) return
                if (request.isForMainFrame) {
                    view.stopLoading()
                    failOnce()
                }
            }
        }
        web.loadUrl(pageUrl, AnimeStreamUrlDetector.streamHeaders(pageUrl))
        web
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.webViewClient = WebViewClient()
            webView.destroy()
        }
    }

    LaunchedEffect(webView) {
        val maxPolls = (SNIFFER_TIMEOUT_MS / SNIFFER_POLL_INTERVAL_MS).toInt().coerceAtLeast(1)
        repeat(maxPolls) {
            delay(SNIFFER_POLL_INTERVAL_MS)
            if (state.finished.get()) return@LaunchedEffect
            webView.evaluateJavascript(
                SNIFFER_POLL_SCRIPT,
                ValueCallback { raw ->
                    if (state.finished.get()) return@ValueCallback
                    for (line in parseJavascriptStringList(raw)) {
                        if (line.startsWith("direct|")) {
                            val directUrl = AnimeStreamUrlDetector.extractDirectMediaUrl(line.removePrefix("direct|")) ?: continue
                            state.addDirect(directUrl)
                        } else {
                            val mediaUrl = AnimeStreamUrlDetector.extractMediaUrl(line) ?: continue
                            state.add(mediaUrl)
                        }
                    }
                    resolveIfReady(webView)
                },
            )
        }
        if (!state.finished.get()) {
            webView.stopLoading()
            failOnce()
        }
    }

    AndroidView(
        factory = { webView },
        modifier = modifier
            .size(1.dp)
            .alpha(0.01f)
            .semantics { invisibleToUser() },
    )
}

private data class SnifferProbeResult(
    val media: List<String>,
    val iframes: List<String>,
)

private fun parseProbeResult(raw: String?): SnifferProbeResult {
    val empty = SnifferProbeResult(emptyList(), emptyList())
    if (raw.isNullOrBlank() || raw == "null") return empty
    val decoded = try {
        JSONTokener(raw).nextValue()
    } catch (_: Throwable) {
        return empty
    }
    val obj: JSONObject = when (decoded) {
        is JSONObject -> decoded
        is String -> if (decoded.isBlank()) {
            return empty
        } else {
            try {
                JSONObject(decoded)
            } catch (_: Throwable) {
                return empty
            }
        }
        else -> return empty
    }
    return SnifferProbeResult(
        media = readJsonStringList(obj, "media"),
        iframes = readJsonStringList(obj, "iframes"),
    )
}

private fun readJsonStringList(obj: JSONObject, key: String): List<String> {
    val array = obj.optJSONArray(key) ?: return emptyList()
    val out = ArrayList<String>(array.length())
    for (i in 0 until array.length()) {
        val value = array.optString(i, "").trim()
        if (value.isNotEmpty()) out.add(value)
    }
    return out
}

private fun parseJavascriptStringList(raw: String?): List<String> {
    if (raw.isNullOrBlank() || raw == "null") return emptyList()
    val decoded = try {
        JSONTokener(raw).nextValue()
    } catch (_: Throwable) {
        return emptyList()
    }
    val text = decoded as? String ?: return emptyList()
    return text.split('\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
}
