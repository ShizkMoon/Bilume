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

/** 权威 Cookie 快照与单调版本；写入方递增版本，观察方据此失效内存镜像。 */
data class CookieStoreSnapshot(
    val cookies: List<StoredCookie>,
    val version: Long,
)

/**
 * Cookie 存储契约。core:datastore 用加密 SessionStore 实现，BiliCookieJar 变更时先更新内存，
 * 再通过 [writeAllDeferred] 合并落盘；退出或销毁前调用 [flush] 确保待写入快照落盘。
 *
 * [version] 在每次权威状态变化时递增，供 BiliCookieJar 检测外部写入（登出清空、启动迁移）。
 */
interface CookieStore {
    val version: Long get() = 0L

    fun readAll(): List<StoredCookie>

    fun writeAll(cookies: List<StoredCookie>)

    /**
     * 立即更新内存快照，持久化允许在短窗口内合并。默认实现退化为同步 [writeAll]。
     */
    fun writeAllDeferred(cookies: List<StoredCookie>) {
        writeAll(cookies)
    }

    /** 原子读取当前权威快照与版本；默认实现分两步读取，仅适用于单线程 fake。 */
    fun snapshot(): CookieStoreSnapshot = CookieStoreSnapshot(readAll(), version)

    /**
     * 在当前权威快照上原子应用 [transform] 并延迟写盘，返回应用后的快照。
     * 默认实现非原子，仅供未覆盖的测试替身使用。
     */
    fun updateDeferred(transform: (List<StoredCookie>) -> List<StoredCookie>): CookieStoreSnapshot {
        val current = readAll()
        val next = transform(current).toList()
        if (next != current) writeAllDeferred(next)
        return CookieStoreSnapshot(next, version)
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
    private var versionCounter: Long = 0L

    override val version: Long get() = synchronized(lock) { versionCounter }

    override fun readAll(): List<StoredCookie> = synchronized(lock) { cookies.toList() }

    override fun snapshot(): CookieStoreSnapshot = synchronized(lock) {
        CookieStoreSnapshot(cookies.toList(), versionCounter)
    }

    override fun writeAll(cookies: List<StoredCookie>) {
        synchronized(lock) {
            this.cookies = cookies.toList()
            versionCounter++
        }
    }

    override fun updateDeferred(transform: (List<StoredCookie>) -> List<StoredCookie>): CookieStoreSnapshot =
        synchronized(lock) {
            val current = cookies.toList()
            val next = transform(current).toList()
            if (next != current) {
                cookies = next
                versionCounter++
            }
            CookieStoreSnapshot(next, versionCounter)
        }

    fun clear() {
        writeAll(emptyList())
    }
}
