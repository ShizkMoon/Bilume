package app.bilume.feature.login

import java.net.URI
import java.net.URISyntaxException

/**
 * 登录二维码地址的外链策略（SEC-04）。
 *
 * 只有 HTTPS 且主机属于 B 站登录域时才允许交给系统浏览器打开；其余地址仅作为文本展示和复制。
 */
object LoginUrlPolicy {
    private val ALLOWED_HOSTS: Set<String> = setOf(
        "passport.bilibili.com",
        "account.bilibili.com",
    )

    fun canOpenInBrowser(url: String): Boolean {
        if (url.isBlank()) return false
        if (url.any { it.isWhitespace() || it.isISOControl() }) return false
        val uri = try {
            URI(url)
        } catch (_: URISyntaxException) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        val host = uri.host?.lowercase() ?: return false
        if (host !in ALLOWED_HOSTS) return false
        return uri.port == -1 || uri.port == 443
    }
}
