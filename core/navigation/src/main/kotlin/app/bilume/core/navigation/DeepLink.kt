package app.bilume.core.navigation

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** Result of parsing an external navigation link. No network access is performed. */
sealed interface DeepLinkResult {
    /** A destination that can be opened directly. */
    data class Route(val route: BilumeRoute) : DeepLinkResult

    /** A validated `b23.tv` short code that the caller may resolve separately. */
    data class ShortLink(val code: String) : DeepLinkResult
}

/**
 * Safe, offline parser for supported Bilume links.
 *
 * Supported forms:
 * - `bilibili://video/BV...`
 * - `https://www.bilibili.com/video/BV...`
 * - `https://b23.tv/<code>` (validated only; resolution requires a network call by the caller)
 *
 * Only exact whitelisted hosts and paths are accepted. Query parameters other than `p` and `cid`
 * are ignored.
 */
object DeepLinkParser {
    private const val MAX_URI_LENGTH = 2_048
    private const val BILIBILI_SCHEME = "bilibili"
    private const val HTTPS_SCHEME = "https"
    private const val VIDEO_HOST = "video"
    private const val BILIBILI_WEB_HOST = "www.bilibili.com"
    private const val SHORT_LINK_HOST = "b23.tv"
    private const val DEFAULT_PAGE = 1
    private const val MAX_PAGE_DIGITS = 9
    private const val MAX_CID_DIGITS = 18

    private val SHORT_CODE_REGEX = Regex("^[0-9A-Za-z_-]{1,32}$")
    private val VIDEO_PATH_REGEX = Regex("^/video/([^/]+)/?$")
    private val SHORT_PATH_REGEX = Regex("^/([^/]+)/?$")

    fun parse(raw: String): DeepLinkResult? {
        if (raw.isEmpty() || raw.length > MAX_URI_LENGTH) return null
        if (raw.any { it.isISOControl() || it.isWhitespace() || it == '\\' }) return null
        val uri = try {
            URI(raw)
        } catch (_: URISyntaxException) {
            return null
        }
        if (uri.rawUserInfo != null) return null
        return when (uri.scheme?.lowercase(Locale.ROOT)) {
            BILIBILI_SCHEME -> parseBilibiliScheme(uri)
            HTTPS_SCHEME -> parseHttps(uri)
            else -> null
        }
    }

    fun parseRoute(raw: String): BilumeRoute? = (parse(raw) as? DeepLinkResult.Route)?.route

    private fun parseBilibiliScheme(uri: URI): DeepLinkResult? {
        if (!VIDEO_HOST.equals(uri.host, ignoreCase = true)) return null
        if (uri.port != -1) return null
        val path = uri.rawPath ?: return null
        val normalizedPath = if (path.length > 1 && path.endsWith("/")) path.dropLast(1) else path
        if (!normalizedPath.startsWith("/") || normalizedPath.count { it == '/' } != 1) return null
        val bvid = normalizedPath.substring(1)
        if (!RouteValidation.BVID_REGEX.matches(bvid)) return null
        val query = parseVideoQuery(uri.rawQuery) ?: return null
        return DeepLinkResult.Route(VideoRoute(bvid = bvid, cid = query.cid, page = query.page))
    }

    private fun parseHttps(uri: URI): DeepLinkResult? {
        if (uri.port != -1 && uri.port != 443) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        return when (host) {
            BILIBILI_WEB_HOST -> parseVideoWebUrl(uri)
            SHORT_LINK_HOST -> parseShortLink(uri)
            else -> null
        }
    }

    private fun parseVideoWebUrl(uri: URI): DeepLinkResult? {
        val path = uri.rawPath ?: return null
        val match = VIDEO_PATH_REGEX.matchEntire(path) ?: return null
        val bvid = match.groupValues[1]
        if (!RouteValidation.BVID_REGEX.matches(bvid)) return null
        val query = parseVideoQuery(uri.rawQuery) ?: return null
        return DeepLinkResult.Route(VideoRoute(bvid = bvid, cid = query.cid, page = query.page))
    }

    private fun parseShortLink(uri: URI): DeepLinkResult? {
        val path = uri.rawPath ?: return null
        val match = SHORT_PATH_REGEX.matchEntire(path) ?: return null
        val code = match.groupValues[1]
        if (!SHORT_CODE_REGEX.matches(code)) return null
        return DeepLinkResult.ShortLink(code)
    }

    private fun parseVideoQuery(rawQuery: String?): VideoQuery? {
        if (rawQuery.isNullOrEmpty()) return VideoQuery()
        var page = DEFAULT_PAGE
        var hasPage = false
        var cid: Long? = null
        var hasCid = false
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) return null
            val separator = pair.indexOf('=')
            val rawKey = if (separator >= 0) pair.substring(0, separator) else pair
            val rawValue = if (separator >= 0) pair.substring(separator + 1) else ""
            val key = decodeComponent(rawKey) ?: return null
            val value = decodeComponent(rawValue) ?: return null
            when (key) {
                "p" -> {
                    if (hasPage || !isPositiveDigits(value, MAX_PAGE_DIGITS)) return null
                    page = value.toIntOrNull()?.takeIf { it >= 1 } ?: return null
                    hasPage = true
                }
                "cid" -> {
                    if (hasCid || !isPositiveDigits(value, MAX_CID_DIGITS)) return null
                    cid = value.toLongOrNull()?.takeIf { it > 0L } ?: return null
                    hasCid = true
                }
            }
        }
        return VideoQuery(page = page, cid = cid)
    }

    private fun decodeComponent(value: String): String? = try {
        URLDecoder.decode(value, StandardCharsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun isPositiveDigits(value: String, maxDigits: Int): Boolean =
        value.isNotEmpty() && value.length <= maxDigits && value.all { it in '0'..'9' }

    private data class VideoQuery(
        val page: Int = DEFAULT_PAGE,
        val cid: Long? = null,
    )
}

/**
 * Builds the initial back stack for a parsed deep link.
 *
 * Non-root destinations keep the default root underneath so Back returns to the main screen. It
 * returns `null` for links that need resolution first, such as [DeepLinkResult.ShortLink].
 */
fun DeepLinkResult.toInitialBackStack(
    defaultRoot: NavigationDestination = NavigationDestination.DEFAULT,
): List<BilumeRoute>? = when (this) {
    is DeepLinkResult.Route -> {
        val root = NavigationDestination.fromRoute(route)
        if (root != null) listOf(root.route) else listOf(defaultRoot.route, route)
    }
    is DeepLinkResult.ShortLink -> null
}
