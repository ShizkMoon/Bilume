package app.bilume.feature.login

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.bilume.core.designsystem.BilumeCircularProgressIndicator
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import java.util.concurrent.atomic.AtomicBoolean

/**
 * WebView 到 ViewModel 的窄 JS bridge。
 *
 * 必须是具体类（不能是匿名对象），release 混淆由 `app/proguard-rules.pro` 保活。
 * 只接受首次回调，并投递到主线程，避免在 WebView 线程直接改 Compose 状态。
 */
internal class GeetestJsBridge(
    private val onSuccess: (String, String, String) -> Unit,
    private val onError: () -> Unit,
    private val onClose: () -> Unit,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) {
    private val settled = AtomicBoolean(false)

    @JavascriptInterface
    fun onCaptchaSuccess(validate: String?, seccode: String?, challenge: String?) {
        if (!settled.compareAndSet(false, true)) return
        mainHandler.post { onSuccess(validate.orEmpty(), seccode.orEmpty(), challenge.orEmpty()) }
    }

    @JavascriptInterface
    fun onCaptchaError(message: String?) {
        if (!settled.compareAndSet(false, true)) return
        mainHandler.post { onError() }
    }

    @JavascriptInterface
    fun onCaptchaClose() {
        if (!settled.compareAndSet(false, true)) return
        mainHandler.post { onClose() }
    }
}

/**
 * 原生全屏安全验证弹窗：MD3 外壳承载系统 WebView 极验页面。
 *
 * 标题固定「安全验证」；加载态、错误态与内容区互斥。关闭、返回键与 JS onClose 都走 [onClose]。
 */
@Composable
internal fun CaptchaDialog(
    prompt: CaptchaPromptState,
    onSolved: (String, String, String) -> Unit,
    onFailed: (String?) -> Unit,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "安全验证",
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = prompt.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(48.dp),
                    ) {
                        BilumeIcon(
                            icon = BilumeIcons.Close,
                            contentDescription = "关闭安全验证",
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    val error = prompt.error
                    when {
                        prompt.isLoading -> LoadingContent()
                        error != null -> CaptchaErrorContent(message = error.displayText(), onClose = onClose)
                        prompt.configJson != null -> GeetestWebViewHost(
                            configJson = prompt.configJson,
                            onSolved = onSolved,
                            onFailed = { onFailed(null) },
                            onClose = onClose,
                            modifier = Modifier.fillMaxSize(),
                        )

                        else -> CaptchaErrorContent(message = "安全验证失败，请重试", onClose = onClose)
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingContent() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BilumeCircularProgressIndicator(contentDescription = "正在加载安全验证")
        Text(
            text = "正在加载安全验证",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CaptchaErrorContent(
    message: String,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        OutlinedButton(
            onClick = onClose,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("关闭")
        }
    }
}

@Composable
private fun GeetestWebViewHost(
    configJson: String,
    onSolved: (String, String, String) -> Unit,
    onFailed: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnSolved = rememberUpdatedState(onSolved)
    val currentOnFailed = rememberUpdatedState(onFailed)
    val currentOnClose = rememberUpdatedState(onClose)

    val webView = remember(configJson) {
        val bridge = GeetestJsBridge(
            onSuccess = { validate, seccode, challenge ->
                currentOnSolved.value(validate, seccode, challenge)
            },
            onError = { currentOnFailed.value() },
            onClose = { currentOnClose.value() },
        )
        createGeetestWebView(context, bridge) { currentOnFailed.value() }
    }

    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> webView.onPause()
                Lifecycle.Event.ON_RESUME -> webView.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            webView.onResume()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webView.stopLoading()
            webView.removeJavascriptInterface(GEETEST_BRIDGE_NAME)
            webView.destroy()
        }
    }

    LaunchedEffect(webView, configJson) {
        webView.loadDataWithBaseURL(
            GEETEST_PAGE_BASE_URL,
            buildGeetestHtml(configJson),
            "text/html",
            "UTF-8",
            null,
        )
    }

    AndroidView(
        factory = { webView },
        modifier = modifier,
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Suppress("DEPRECATION")
private fun createGeetestWebView(
    context: Context,
    bridge: GeetestJsBridge,
    onRenderGone: () -> Unit,
): WebView {
    val webView = WebView(context)
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        allowFileAccessFromFileURLs = false
        allowUniversalAccessFromFileURLs = false
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        safeBrowsingEnabled = true
        cacheMode = WebSettings.LOAD_NO_CACHE
        setSupportZoom(false)
        builtInZoomControls = false
        displayZoomControls = false
    }
    webView.webViewClient = GeetestWebViewClient(onRenderGone)
    webView.addJavascriptInterface(bridge, GEETEST_BRIDGE_NAME)
    return webView
}

private class GeetestWebViewClient(
    private val onRenderGone: () -> Unit,
) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return true
        return !isAllowedGeetestUrl(url)
    }

    @Deprecated("Deprecated in Java")
    override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
        if (url == null) return true
        return !isAllowedGeetestUrl(url)
    }

    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
        onRenderGone()
        return true
    }
}
