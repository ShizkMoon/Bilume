package app.bilume.core.datastore

import app.bilume.core.network.CookieStore
import app.bilume.core.network.StoredCookie

/**
 * 登录会话（AUTH-02、SEC-01）。Cookie 快照与账号摘要一并加密落盘，不进入备份。
 */
data class SessionData(
    val mid: Long = 0L,
    val uname: String = "",
    val avatarUrl: String = "",
    val accessKey: String? = null,
    val refreshToken: String? = null,
    val cookies: List<StoredCookie> = emptyList(),
)

/**
 * 加密会话存储契约；实现见 [EncryptedSessionStore]。测试可提供纯内存 fake。
 */
interface SessionStore {
    fun load(): SessionData?

    fun save(session: SessionData)

    fun clear()
}

/**
 * 登录态协调器：会话快照与 Cookie 存储分开持久化，登出时两者一起清空。
 *
 * Cookie 的日常增删由 `BiliCookieJar` 通过 [cookieStore] 写回；[save] 只负责会话快照。
 */
class SessionManager(
    private val sessionStore: SessionStore,
    private val cookieStore: CookieStore,
) {
    fun load(): SessionData? = sessionStore.load()

    fun save(session: SessionData) {
        sessionStore.save(session)
    }

    /**
     * 清除加密会话与所有 Cookie（AUTH-02、SET-06）。两步都做失败降级，不抛异常。
     */
    fun logout() {
        cookieStore.writeAll(emptyList())
        sessionStore.clear()
    }
}
