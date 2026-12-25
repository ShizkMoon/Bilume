package app.bilume.core.network

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BiliCookieJarTest {
    private var now = 1_700_000_000_000L
    private val apiUrl = "https://api.bilibili.com/x/web-interface/nav".toHttpUrl()
    private val wwwUrl = "https://www.bilibili.com/".toHttpUrl()
    private val passportUrl = "https://passport.bilibili.com/x/passport-login/web/qrcode/poll".toHttpUrl()

    private fun cookie(
        name: String,
        value: String,
        domain: String = "bilibili.com",
        path: String = "/",
        expiresAt: Long? = null,
        hostOnly: Boolean = false,
        secure: Boolean = false,
    ): Cookie {
        val builder = Cookie.Builder().name(name).value(value).path(path)
        if (hostOnly) builder.hostOnlyDomain(domain) else builder.domain(domain)
        if (expiresAt != null) builder.expiresAt(expiresAt)
        if (secure) builder.secure()
        return builder.build()
    }

    @Test
    fun `stored cookies are sent to matching domain and subdomains`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse(apiUrl, listOf(cookie("SESSDATA", "sess", expiresAt = now + 60_000)))

        assertEquals(listOf("SESSDATA"), jar.loadForRequest(apiUrl).map { it.name })
        assertEquals(listOf("SESSDATA"), jar.loadForRequest(passportUrl).map { it.name })
        assertEquals(listOf("SESSDATA"), jar.loadForRequest(wwwUrl).map { it.name })
        assertTrue(jar.loadForRequest("https://evilbilibili.com/".toHttpUrl()).isEmpty())
        assertTrue(jar.loadForRequest("https://bilibili.com.evil.test/".toHttpUrl()).isEmpty())
        assertTrue(jar.loadForRequest("https://example.com/".toHttpUrl()).isEmpty())
    }

    @Test
    fun `host-only cookie stays on its host`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse(wwwUrl, listOf(cookie("buvid3", "host-only", domain = "www.bilibili.com", hostOnly = true)))

        assertEquals(listOf("buvid3"), jar.loadForRequest(wwwUrl).map { it.name })
        assertTrue(jar.loadForRequest(apiUrl).isEmpty())
        assertEquals("www.bilibili.com", store.readAll().single().domain)
        assertTrue(store.readAll().single().hostOnly)
    }

    @Test
    fun `foreign hosts and foreign cookie domains are rejected`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse("https://example.com/".toHttpUrl(), listOf(cookie("SESSDATA", "x")))
        jar.saveFromResponse(wwwUrl, listOf(cookie("evil", "x", domain = "example.com")))
        assertTrue(store.readAll().isEmpty())

        // 已有 store 中残留的域外 Cookie 会被丢弃并回写。
        store.writeAll(
            listOf(
                StoredCookie(name = "evil", value = "x", domain = "example.com"),
                StoredCookie(name = "ok", value = "y", domain = "bilibili.com"),
            ),
        )
        val reloaded = BiliCookieJar(store, nowMs = { now })
        assertEquals(listOf("ok"), reloaded.all().map { it.name })
        assertEquals(listOf("ok"), store.readAll().map { it.name })
    }

    @Test
    fun `path matching uses directory boundary and longest path first`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse(
            apiUrl,
            listOf(
                cookie("root", "1", path = "/"),
                cookie("x", "2", path = "/x"),
                cookie("wbi", "3", path = "/x/web-interface"),
            ),
        )
        val target = "https://api.bilibili.com/x/web-interface/nav".toHttpUrl()
        assertEquals(listOf("wbi", "x", "root"), jar.loadForRequest(target).map { it.name })

        val sibling = "https://api.bilibili.com/xy/other".toHttpUrl()
        assertEquals(listOf("root"), jar.loadForRequest(sibling).map { it.name })

        val xOnly = "https://api.bilibili.com/x".toHttpUrl()
        assertEquals(listOf("x", "root"), jar.loadForRequest(xOnly).map { it.name })
    }

    @Test
    fun `secure cookie only sent over https`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse(apiUrl, listOf(cookie("secureName", "v", secure = true)))

        assertEquals(1, jar.loadForRequest(apiUrl).size)
        assertTrue(jar.loadForRequest("http://api.bilibili.com/x".toHttpUrl()).isEmpty())
    }

    @Test
    fun `expired cookies are dropped and purged from store`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse(apiUrl, listOf(cookie("short", "v", expiresAt = now + 1_000)))
        jar.saveFromResponse(apiUrl, listOf(cookie("session", "v")))
        assertEquals(setOf("short", "session"), jar.all().map { it.name }.toSet())

        now += 2_000
        assertEquals(listOf("session"), jar.loadForRequest(apiUrl).map { it.name })
        assertEquals(listOf("session"), store.readAll().map { it.name })
        assertNull(jar.cookieValue("short"))
        assertEquals("v", jar.cookieValue("session"))

        // 已过期的 Set-Cookie 不写入。
        jar.saveFromResponse(apiUrl, listOf(cookie("dead", "v", expiresAt = now - 1)))
        assertEquals(listOf("session"), jar.all().map { it.name })
    }

    @Test
    fun `persistent attribute survives round trip and session cookie has no expiry`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        val expires = now + 86_400_000L
        jar.saveFromResponse(apiUrl, listOf(cookie("persistent", "v", expiresAt = expires)))
        jar.saveFromResponse(apiUrl, listOf(cookie("session", "v")))
        val stored = store.readAll().associateBy { it.name }
        assertEquals(expires, stored.getValue("persistent").expiresAtEpochMs)
        assertNull(stored.getValue("session").expiresAtEpochMs)

        val reloadedJar = BiliCookieJar(store, nowMs = { now + 5_000 })
        val loaded = reloadedJar.loadForRequest(apiUrl).associateBy { it.name }
        assertEquals(setOf("persistent", "session"), loaded.keys)
        assertTrue(loaded.getValue("persistent").persistent)
        assertFalse(loaded.getValue("session").persistent)
        assertEquals(expires, loaded.getValue("persistent").expiresAt)
    }

    @Test
    fun `putCookie upserts by name domain path and clear wipes store`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.putCookie(StoredCookie(name = "buvid3", value = "v1", domain = "bilibili.com"))
        jar.putCookie(StoredCookie(name = "buvid3", value = "v2", domain = ".bilibili.com"))
        assertEquals("v2", jar.cookieValue("buvid3"))
        assertEquals(1, jar.all().size)
        assertEquals("bilibili.com", store.readAll().single().domain)

        jar.putCookie(StoredCookie(name = "bili_ticket", value = "t", domain = "bilibili.com", expiresAtEpochMs = now + 1000))
        assertTrue(jar.loadForRequest(apiUrl).any { it.name == "bili_ticket" })

        // 非本站域直接忽略。
        jar.putCookie(StoredCookie(name = "x", value = "1", domain = "example.com"))
        assertNull(jar.cookieValue("x"))

        jar.clear()
        assertTrue(jar.all().isEmpty())
        assertTrue(store.readAll().isEmpty())
    }

    @Test
    fun `set-cookie parsing through jar handles expiry and unknown host`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        val parsed = Cookie.parse(apiUrl, "SESSDATA=abc; Domain=.bilibili.com; Path=/; Expires=Wed, 21 Oct 2099 07:28:00 GMT; HttpOnly; Secure")
        assertTrue(parsed != null)
        jar.saveFromResponse(apiUrl, listOf(parsed))
        assertEquals("abc", jar.cookieValue("SESSDATA"))

        val foreign = Cookie.parse(apiUrl, "foo=bar; Domain=example.com; Path=/")
        if (foreign != null) {
            jar.saveFromResponse(apiUrl, listOf(foreign))
            assertNull(jar.cookieValue("foo"))
        }
        assertTrue(jar.all().all { it.name == "SESSDATA" })
    }

    @Test
    fun `loadForRequest caches stable result until cookies change`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse(apiUrl, listOf(cookie("SESSDATA", "sess", expiresAt = now + 60_000)))

        val first = jar.loadForRequest(apiUrl)
        val second = jar.loadForRequest(apiUrl)

        assertSame(first, second)

        jar.putCookie(StoredCookie(name = "buvid3", value = "v", domain = "bilibili.com"))
        val afterMutation = jar.loadForRequest(apiUrl)
        assertNotSame(first, afterMutation)
        assertEquals(setOf("SESSDATA", "buvid3"), afterMutation.map { it.name }.toSet())
    }

    @Test
    fun `cached result is invalidated when cookie expires`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse(apiUrl, listOf(cookie("short", "v", expiresAt = now + 1_000)))
        jar.saveFromResponse(apiUrl, listOf(cookie("session", "v")))
        assertEquals(setOf("short", "session"), jar.loadForRequest(apiUrl).map { it.name }.toSet())

        now += 2_000

        assertEquals(listOf("session"), jar.loadForRequest(apiUrl).map { it.name })
        assertEquals(listOf("session"), store.readAll().map { it.name })
    }

    @Test
    fun `external store clear invalidates jar cache and stops sending old cookies`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse(apiUrl, listOf(cookie("SESSDATA", "sess")))
        assertEquals(listOf("SESSDATA"), jar.loadForRequest(apiUrl).map { it.name })

        // 模拟登出写入空 Cookie。
        store.writeAll(emptyList())

        assertTrue(jar.loadForRequest(apiUrl).isEmpty())
        assertTrue(jar.all().isEmpty())
        assertNull(jar.cookieValue("SESSDATA"))
    }

    @Test
    fun `external store write from startup migration is visible before next request`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        assertTrue(jar.loadForRequest(apiUrl).isEmpty())

        store.writeAll(listOf(StoredCookie(name = "SESSDATA", value = "migrated", domain = "bilibili.com")))

        assertEquals(listOf("SESSDATA"), jar.loadForRequest(apiUrl).map { it.name })
        assertEquals("migrated", jar.cookieValue("SESSDATA"))
    }

    @Test
    fun `legacy store external clear is observed without version tracking`() {
        val store = LegacyCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        jar.saveFromResponse(apiUrl, listOf(cookie("SESSDATA", "sess")))
        assertEquals(listOf("SESSDATA"), jar.loadForRequest(apiUrl).map { it.name })

        store.writeAll(emptyList())

        assertTrue(jar.loadForRequest(apiUrl).isEmpty())
        assertTrue(jar.all().isEmpty())
        assertNull(jar.cookieValue("SESSDATA"))
    }

    @Test
    fun `legacy store migration write is visible without version tracking`() {
        val store = LegacyCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        assertTrue(jar.loadForRequest(apiUrl).isEmpty())

        store.writeAll(listOf(StoredCookie(name = "SESSDATA", value = "migrated", domain = "bilibili.com")))

        assertEquals(listOf("SESSDATA"), jar.loadForRequest(apiUrl).map { it.name })
        assertEquals("migrated", jar.cookieValue("SESSDATA"))
    }

    @Test
    fun `cookie mutations use deferred writes and flush delegates to store`() {
        val store = RecordingCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })

        jar.saveFromResponse(apiUrl, listOf(cookie("SESSDATA", "v1")))
        jar.saveFromResponse(apiUrl, listOf(cookie("SESSDATA", "v2")))
        jar.putCookie(StoredCookie(name = "bili_jct", value = "csrf", domain = "bilibili.com"))
        jar.flush()

        assertEquals(0, store.syncWriteCalls)
        assertEquals(3, store.deferredWriteCalls)
        assertEquals(1, store.flushCalls)
        assertEquals("v2", store.readAll().first { it.name == "SESSDATA" }.value)
    }

    @Test
    fun `concurrent saves and reads keep jar and store consistent`() {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { now })
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (0 until 80).map { index ->
                Callable {
                    if (index % 2 == 0) {
                        jar.saveFromResponse(
                            apiUrl,
                            listOf(cookie("c$index", "v$index", expiresAt = now + 60_000)),
                        )
                    } else {
                        jar.putCookie(
                            StoredCookie(
                                name = "c$index",
                                value = "v$index",
                                domain = "bilibili.com",
                                expiresAtEpochMs = now + 60_000,
                            ),
                        )
                    }
                    jar.loadForRequest(apiUrl).size
                }
            }
            pool.invokeAll(tasks).forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }

        assertEquals(80, jar.all().size)
        assertEquals(jar.all().map { it.name }.toSet(), store.readAll().map { it.name }.toSet())
        assertEquals(80, jar.loadForRequest(apiUrl).size)
    }

    /** 旧实现只支持 readAll/writeAll，不覆盖任何 version 能力。 */
    private class LegacyCookieStore : CookieStore {
        private var cookies: List<StoredCookie> = emptyList()

        override fun readAll(): List<StoredCookie> = cookies

        override fun writeAll(cookies: List<StoredCookie>) {
            this.cookies = cookies.toList()
        }
    }

    private class RecordingCookieStore : CookieStore {
        private val delegate = InMemoryCookieStore()
        var syncWriteCalls = 0
        var deferredWriteCalls = 0
        var flushCalls = 0

        override fun readAll(): List<StoredCookie> = delegate.readAll()

        override fun writeAll(cookies: List<StoredCookie>) {
            syncWriteCalls++
            delegate.writeAll(cookies)
        }

        override fun writeAllDeferred(cookies: List<StoredCookie>) {
            deferredWriteCalls++
            delegate.writeAll(cookies)
        }

        override fun flush() {
            flushCalls++
        }
    }
}
