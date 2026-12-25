package app.bilume.core.network

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * 仅处理 `bilibili.com` 及其子域的 CookieJar（docs/technical-design.md §5.1）。
 *
 * - 只接受 `.bilibili.com` 域的 Set-Cookie；域名匹配区分 host-only 与域后缀。
 * - 内存快照立即生效；变更通过 [CookieStore.writeAllDeferred] 交给存储层合并写盘，不在请求线程同步加密。
 * - 过期 Cookie 在读取时清理并回写；请求结果按 URL 缓存，Cookie 变更或过期时失效。
 * - 退出、销毁前调用 [flush] 落盘待写入快照。
 * - 只用于 ApiClient；CdnClient 使用 `CookieJar.NO_COOKIES`，绝不携带 Cookie。
 */
class BiliCookieJar(
    private val store: CookieStore,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val allowedDomain: String = ProtocolConfig.COOKIE_DOMAIN,
) : CookieJar {
    private val lock = Any()
    private val normalizedAllowedDomain = normalizeDomain(allowedDomain)
    private val requestCache = object : LinkedHashMap<RequestKey, List<Cookie>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RequestKey, List<Cookie>>?): Boolean =
            size > MAX_CACHED_REQUESTS
    }
    private var cookies: List<StoredCookie>
    private var nextExpiryMs: Long = Long.MAX_VALUE

    init {
        val loaded = store.readAll()
        val sanitized = sanitize(loaded)
        cookies = sanitized
        nextExpiryMs = nextExpiry(sanitized)
        if (sanitized != loaded) store.writeAllDeferred(sanitized)
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        if (!isAllowedHost(url.host)) return
        synchronized(lock) {
            val now = nowMs()
            val merged = this.cookies.toMutableList()
            var changed = false
            for (cookie in cookies) {
                val domain = normalizeDomain(cookie.domain)
                if (!isAllowedHost(domain)) continue
                if (!domainMatches(url.host, domain, cookie.hostOnly)) continue
                val path = cookie.path.ifBlank { "/" }
                val stored = StoredCookie(
                    name = cookie.name,
                    value = cookie.value,
                    domain = domain,
                    path = path,
                    expiresAtEpochMs = if (cookie.persistent) cookie.expiresAt else null,
                    hostOnly = cookie.hostOnly,
                    secure = cookie.secure,
                    httpOnly = cookie.httpOnly,
                )
                val existing = merged.firstOrNull { sameIdentity(it, stored) }
                if (existing != null) merged.removeAll { sameIdentity(it, stored) }
                if (!stored.isExpired(now)) {
                    merged.add(stored)
                    if (existing != stored) changed = true
                } else if (existing != null) {
                    changed = true
                }
            }
            if (changed) commitLocked(merged, now)
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!isAllowedHost(url.host)) return emptyList()
        synchronized(lock) {
            val now = nowMs()
            if (now >= nextExpiryMs) purgeExpiredLocked(now)
            val key = RequestKey(
                host = normalizeHost(url.host),
                https = url.isHttps,
                path = url.encodedPath.ifEmpty { "/" },
            )
            requestCache[key]?.let { return it }
            val built = cookies
                .asSequence()
                .filter { matches(url, it) }
                .sortedByDescending { it.path.length }
                .mapNotNull { it.toOkHttpCookie() }
                .toList()
            requestCache[key] = built
            return built
        }
    }

    /**
     * 写入/替换单个 Cookie（用于 buvid3/4、bili_ticket 等由 JSON 响应而非 Set-Cookie 下发的值）。
     * 域名不在允许范围内或已过期时忽略。
     */
    fun putCookie(cookie: StoredCookie) {
        val normalized = cookie.copy(
            domain = normalizeDomain(cookie.domain),
            path = cookie.path.ifBlank { "/" },
        )
        if (!isAllowedHost(normalized.domain)) return
        synchronized(lock) {
            val now = nowMs()
            val merged = cookies.toMutableList()
            val existing = merged.firstOrNull { sameIdentity(it, normalized) }
            merged.removeAll { sameIdentity(it, normalized) }
            if (!normalized.isExpired(now)) {
                merged.add(normalized)
            }
            val changed = existing != normalized && (existing != null || !normalized.isExpired(now))
            if (changed) commitLocked(merged, now)
        }
    }

    /**
     * 读取指定名称的 Cookie 值（例如写操作所需的 `bili_jct`）。
     */
    fun cookieValue(name: String): String? {
        synchronized(lock) {
            val now = nowMs()
            if (now >= nextExpiryMs) purgeExpiredLocked(now)
            return cookies.lastOrNull { it.name == name }?.value
        }
    }

    fun all(): List<StoredCookie> = synchronized(lock) {
        val now = nowMs()
        if (now >= nextExpiryMs) purgeExpiredLocked(now)
        cookies.toList()
    }

    fun clear() {
        synchronized(lock) {
            cookies = emptyList()
            nextExpiryMs = Long.MAX_VALUE
            requestCache.clear()
            store.writeAllDeferred(emptyList())
        }
    }

    /** 立即落盘待写入的 Cookie 快照；在应用退出、进入后台或销毁前调用。 */
    fun flush() {
        store.flush()
    }

    private fun purgeExpiredLocked(now: Long) {
        val valid = cookies.filterNot { it.isExpired(now) }
        if (valid.size == cookies.size) {
            nextExpiryMs = nextExpiry(cookies)
            return
        }
        cookies = valid
        nextExpiryMs = nextExpiry(valid)
        requestCache.clear()
        store.writeAllDeferred(valid)
    }

    private fun commitLocked(merged: List<StoredCookie>, now: Long) {
        val valid = merged.filterNot { it.isExpired(now) }
        cookies = valid
        nextExpiryMs = nextExpiry(valid)
        requestCache.clear()
        store.writeAllDeferred(valid)
    }

    private fun sanitize(loaded: List<StoredCookie>): List<StoredCookie> {
        val now = nowMs()
        return loaded.mapNotNull { cookie ->
            val domain = normalizeDomain(cookie.domain)
            if (!isAllowedHost(domain) || cookie.isExpired(now)) {
                null
            } else {
                cookie.copy(domain = domain, path = cookie.path.ifBlank { "/" })
            }
        }
    }

    private fun nextExpiry(cookies: List<StoredCookie>): Long =
        cookies.minOfOrNull { it.expiresAtEpochMs ?: Long.MAX_VALUE } ?: Long.MAX_VALUE

    private fun sameIdentity(a: StoredCookie, b: StoredCookie): Boolean =
        a.name == b.name && a.domain == b.domain && a.path == b.path

    private fun isAllowedHost(host: String): Boolean {
        val normalizedHost = normalizeHost(host)
        return normalizedHost == normalizedAllowedDomain ||
            normalizedHost.endsWith(".$normalizedAllowedDomain")
    }

    private fun normalizeHost(host: String): String = host.lowercase().trimEnd('.')

    private fun normalizeDomain(domain: String): String = domain.lowercase().trim().trimStart('.').trimEnd('.')

    private fun domainMatches(host: String, domain: String, hostOnly: Boolean): Boolean {
        val normalizedHost = normalizeHost(host)
        return if (hostOnly) {
            normalizedHost == domain
        } else {
            normalizedHost == domain || normalizedHost.endsWith(".$domain")
        }
    }

    private fun matches(url: HttpUrl, cookie: StoredCookie): Boolean {
        if (!domainMatches(url.host, cookie.domain, cookie.hostOnly)) return false
        if (cookie.secure && !url.isHttps) return false
        val requestPath = url.encodedPath.ifEmpty { "/" }
        val cookiePath = cookie.path.ifEmpty { "/" }
        return pathMatches(requestPath, cookiePath)
    }

    private fun pathMatches(requestPath: String, cookiePath: String): Boolean {
        if (requestPath == cookiePath) return true
        if (!requestPath.startsWith(cookiePath)) return false
        return cookiePath.endsWith("/") || requestPath.getOrNull(cookiePath.length) == '/'
    }

    private fun StoredCookie.toOkHttpCookie(): Cookie? = try {
        val builder = Cookie.Builder()
            .name(name)
            .value(value)
            .path(path.ifBlank { "/" })
        if (hostOnly) builder.hostOnlyDomain(domain) else builder.domain(domain)
        expiresAtEpochMs?.let { builder.expiresAt(it) }
        if (secure) builder.secure()
        if (httpOnly) builder.httpOnly()
        builder.build()
    } catch (_: IllegalArgumentException) {
        null
    }

    private data class RequestKey(
        val host: String,
        val https: Boolean,
        val path: String,
    )

    private companion object {
        const val MAX_CACHED_REQUESTS = 32
    }
}
