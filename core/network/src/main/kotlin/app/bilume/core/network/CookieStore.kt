package app.bilume.core.network

/**
 * 持久化友好的 Cookie 记录。
 *
 * [expiresAtEpochMs] 为 null 表示会话 Cookie；[hostOnly] 为 true 时仅发送到与 [domain] 完全一致的主机，
 * 否则发送到 [domain] 及其子域。
 */
data class StoredCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val expiresAtEpochMs: Long? = null,
    val hostOnly: Boolean = false,
    val secure: Boolean = false,
    val httpOnly: Boolean = false,
) {
    fun isExpired(nowMs: Long): Boolean = expiresAtEpochMs != null && expiresAtEpochMs <= nowMs
}

/**
 * Cookie 存储契约。core:datastore 用加密 SessionStore 实现，BiliCookieJar 变更时先更新内存，
 * 再通过 [writeAllDeferred] 合并落盘；退出或销毁前调用 [flush] 确保待写入快照落盘。
 */
interface CookieStore {
    fun readAll(): List<StoredCookie>

    fun writeAll(cookies: List<StoredCookie>)

    /**
     * 立即更新内存快照，持久化允许在短窗口内合并。默认实现退化为同步 [writeAll]。
     */
    fun writeAllDeferred(cookies: List<StoredCookie>) {
        writeAll(cookies)
    }

    /** 立即持久化所有待写入快照；默认无操作。 */
    fun flush() {}
}

/**
 * 进程内存储，供测试与未接入持久化时的默认实现。
 */
class InMemoryCookieStore(initial: List<StoredCookie> = emptyList()) : CookieStore {
    private val lock = Any()
    private var cookies: List<StoredCookie> = initial.toList()

    override fun readAll(): List<StoredCookie> = synchronized(lock) { cookies.toList() }

    override fun writeAll(cookies: List<StoredCookie>) {
        synchronized(lock) { this.cookies = cookies.toList() }
    }

    fun clear() {
        writeAll(emptyList())
    }
}
