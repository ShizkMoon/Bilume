package app.bilume.core.network

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CdnClientTest {
    @Test
    fun `cdn client never installs a cookie jar and sends UA and referer`() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "video/mp4")
                    .setBody("binary-fixture"),
            )
            val cdn = CdnClient()
            try {
                assertSameNoCookies(cdn.okHttpClient.cookieJar)
                val response = cdn.get(server.url("/bfs/archive/video.m4s").toString())
                response.use {
                    assertEquals(200, it.code)
                    assertEquals("binary-fixture", it.body.string())
                }
                val recorded = checkNotNull(server.takeRequest())
                assertEquals(ProtocolConfig.DEFAULT_USER_AGENT, recorded.getHeader("User-Agent"))
                assertEquals(ProtocolConfig.DEFAULT_REFERER, recorded.getHeader("Referer"))
                assertNull(recorded.getHeader("Cookie"))
                assertNull(recorded.getHeader("Origin"))
            } finally {
                cdn.close()
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `cdn client ignores cookies present in a separate api cookie jar`() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            // 即使 API 侧已有 Cookie，CDN 客户端也不共享 CookieJar。
            val apiStore = InMemoryCookieStore(
                listOf(StoredCookie(name = "SESSDATA", value = "sess", domain = "bilibili.com")),
            )
            val apiJar = BiliCookieJar(apiStore)
            assertTrue(apiJar.loadForRequest("https://api.bilibili.com/x".toHttpUrl()).isNotEmpty())

            val cdn = CdnClient()
            try {
                cdn.get(server.url("/bfs/archive/cover.jpg").toString()).use { assertEquals("ok", it.body.string()) }
                val recorded = checkNotNull(server.takeRequest())
                assertNull(recorded.getHeader("Cookie"))
            } finally {
                cdn.close()
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `cdn factory applies configured timeouts and preserves caller supplied headers`() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            val client = CdnClient.createOkHttpClient(
                connectTimeoutMs = 1_234L,
                readTimeoutMs = 5_678L,
                writeTimeoutMs = 4_321L,
                callTimeoutMs = 9_876L,
            )
            assertEquals(1_234, client.connectTimeoutMillis)
            assertEquals(5_678, client.readTimeoutMillis)
            assertEquals(4_321, client.writeTimeoutMillis)
            assertEquals(9_876, client.callTimeoutMillis)
            assertNull(client.cache)
            assertTrue(client.cookieJar === CookieJar.NO_COOKIES)

            val cdn = CdnClient(client)
            try {
                val request = okhttp3.Request.Builder()
                    .url(server.url("/custom.m4s").toString())
                    .header("User-Agent", "custom-agent")
                    .header("Referer", "https://custom.invalid/")
                    .build()
                cdn.newCall(request).execute().use { assertEquals(200, it.code) }
                val recorded = checkNotNull(server.takeRequest())
                assertEquals("custom-agent", recorded.getHeader("User-Agent"))
                assertEquals("https://custom.invalid/", recorded.getHeader("Referer"))
            } finally {
                cdn.close()
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `api client and cdn client use separate stacks`() = runTest {
        // ApiClient 的 Ktor 引擎携带 CookieJar 且请求带 Origin 以外的统一头；CDN 仅用无 Cookie 的 OkHttp。
        val apiRequests = mutableListOf<HttpRequestData>()
        val engine = MockEngine { request ->
            apiRequests.add(request)
            respond(
                content = """{"code":0,"data":{}}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val apiJar = BiliCookieJar(InMemoryCookieStore())
        val api = ApiClient(ApiClientFactory.createHttpClient(apiJar, engine))
        try {
            api.get("${ProtocolConfig.API_BASE}/x/test")
            val request = apiRequests.single()
            assertEquals(ProtocolConfig.DEFAULT_USER_AGENT, request.headers[HttpHeaders.UserAgent])
            assertEquals(ProtocolConfig.DEFAULT_REFERER, request.headers["Referer"])
        } finally {
            api.close()
        }
        val cdnClient = CdnClient.createOkHttpClient()
        assertTrue(cdnClient.cookieJar === CookieJar.NO_COOKIES)
    }

    @Test
    fun `cdn factory accepts shared resources without changing timeouts or cookie policy`() {
        val resources = NetworkResources()
        try {
            val client = CdnClient.createOkHttpClient(
                connectTimeoutMs = 1_111L,
                readTimeoutMs = 2_222L,
                writeTimeoutMs = 3_333L,
                callTimeoutMs = 4_444L,
                resources = resources,
            )
            assertSame(resources.dispatcher, client.dispatcher)
            assertSame(resources.connectionPool, client.connectionPool)
            assertSame(resources.dns, client.dns)
            assertTrue(client.cookieJar === CookieJar.NO_COOKIES)
            assertEquals(1_111, client.connectTimeoutMillis)
            assertEquals(2_222, client.readTimeoutMillis)
            assertEquals(3_333, client.writeTimeoutMillis)
            assertEquals(4_444, client.callTimeoutMillis)
            assertNull(client.cache)
        } finally {
            resources.close()
        }
    }

    @Test
    fun `shared cdn client close leaves shared dispatcher and pool running`() {
        val server = MockWebServer()
        server.start()
        val resources = NetworkResources()
        try {
            val cdn = CdnClient.shared(resources)
            assertSame(resources.dispatcher, cdn.okHttpClient.dispatcher)
            assertSame(resources.connectionPool, cdn.okHttpClient.connectionPool)
            assertSame(resources.dns, cdn.okHttpClient.dns)
            assertTrue(cdn.okHttpClient.cookieJar === CookieJar.NO_COOKIES)

            cdn.close()
            assertFalse(resources.dispatcher.executorService.isShutdown)

            server.enqueue(MockResponse().setResponseCode(200).setBody("still-ok"))
            cdn.get(server.url("/after-close").toString()).use {
                assertEquals("still-ok", it.body.string())
            }
        } finally {
            resources.close()
            server.shutdown()
        }
    }

    @Test
    fun `standalone cdn client closes its own dispatcher`() {
        val cdn = CdnClient()
        val executor = cdn.okHttpClient.dispatcher.executorService
        cdn.close()
        assertTrue(executor.isShutdown)
    }

    private fun assertSameNoCookies(jar: CookieJar) {
        assertTrue(jar === CookieJar.NO_COOKIES, "CdnClient 必须使用 CookieJar.NO_COOKIES")
    }
}
