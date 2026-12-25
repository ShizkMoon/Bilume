package app.bilume.feature.login

import java.net.URI

internal const val GEETEST_PAGE_BASE_URL = "https://www.bilibili.com"
internal const val GEETEST_FULLPAGE_JS_URL = "https://static.geetest.com/static/js/fullpage.0.0.0.js"
internal const val GEETEST_BRIDGE_NAME = "BiliCaptchaBridge"

/**
 * 把任意字符串编码为可安全嵌入 `<script>` 的 JS 字符串字面量。
 *
 * `<`、`>`、`&` 与行分隔符使用 Unicode 转义，避免提前闭合脚本标签。
 */
internal fun escapeJsStringLiteral(value: String): String = buildString(value.length + 16) {
    append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '<' -> append("\\u003c")
            '>' -> append("\\u003e")
            '&' -> append("\\u0026")
            '\u2028' -> append("\\u2028")
            '\u2029' -> append("\\u2029")
            else -> if (ch.code < 0x20 || ch.code == 0x7f) {
                append("\\u").append(ch.code.toString(16).padStart(4, '0'))
            } else {
                append(ch)
            }
        }
    }
    append('"')
}

/**
 * 构造极验 fullpage 验证页。
 *
 * 页面固定加载 `fullpage.0.0.0.js`，[configJson] 作为 JSON 文本传入并用 `JSON.parse` 解析，
 * 通过 [GEETEST_BRIDGE_NAME] 将 validate/seccode/challenge、错误与关闭事件交回原生层。
 */
internal fun buildGeetestHtml(configJson: String): String {
    val configLiteral = escapeJsStringLiteral(configJson)
    return """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
  <title>安全验证</title>
  <style>
    html, body { width: 100%; height: 100%; margin: 0; padding: 0; background: #ffffff; }
    body { overflow-x: hidden; overflow-y: auto; font-family: sans-serif; }
    #captcha-loading { padding: 48px 16px; text-align: center; color: #666666; font-size: 14px; }
  </style>
</head>
<body>
  <div id="captcha-loading">正在加载安全验证…</div>
  <div id="captcha-container"></div>
  <script src="$GEETEST_FULLPAGE_JS_URL"></script>
  <script>
    (function () {
      var bridge = window.$GEETEST_BRIDGE_NAME;
      function fail() {
        try {
          if (bridge && bridge.onCaptchaError) { bridge.onCaptchaError("geetest"); }
        } catch (e) {}
      }
      function close() {
        try {
          if (bridge && bridge.onCaptchaClose) { bridge.onCaptchaClose(); }
        } catch (e) {}
      }
      try {
        if (typeof window.Geetest !== "function") { fail(); return; }
        var config = JSON.parse($configLiteral);
        if (!config || typeof config !== "object") { fail(); return; }
        var captchaObj = window.Geetest(config)
          .onReady(function () {
            var loading = document.getElementById("captcha-loading");
            if (loading) { loading.style.display = "none"; }
            captchaObj.verify();
          })
          .onSuccess(function () {
            var result = captchaObj.getValidate();
            if (!bridge || !result) { fail(); return; }
            bridge.onCaptchaSuccess(
              result.geetest_validate || "",
              result.geetest_seccode || "",
              result.geetest_challenge || config.challenge || ""
            );
          })
          .onError(function () { fail(); })
          .onClose(function () { close(); });
      } catch (e) {
        fail();
      }
    })();
  </script>
</body>
</html>
    """.trimIndent()
}

/**
 * 仅允许 https 且主机属于极验官方域或 `www.bilibili.com` 的导航。
 */
internal fun isAllowedGeetestUrl(url: String): Boolean {
    val uri = try {
        URI(url)
    } catch (_: Exception) {
        return false
    }
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host?.lowercase() ?: return false
    return host == "www.bilibili.com" ||
        host == "geetest.com" ||
        host.endsWith(".geetest.com") ||
        host == "geevisit.com" ||
        host.endsWith(".geevisit.com")
}
