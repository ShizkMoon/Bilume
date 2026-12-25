package app.bilume.core.network

import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.net.InetAddress
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AuthCookieEpochGuardTest {
    private val nowMs = 1_700_000_000_000L
    private val nowSec = nowMs / 1000L

    @Test
    fun `stale okhttp response set-cookie is rejected at cookie write boundary`() {
        val server = MockWebServer()
        val requestStarted = CountDownLatch(1)
        val releaseResponse = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requestStarted.countDown()
                assertTrue(releaseResponse.await(5, TimeUnit.SECONDS))
                return MockResponse()
                    .setResponseCode(200)
                    .addHeader(HttpHeaders.SetCookie, "SESSDATA=stale-a; Path=/; Domain=bilibili.com")
                    .addHeader(HttpHeaders.SetCookie, "bili_jct=stale-jct; Path=/; Domain=bilibili.com")
                    .setBody("{}")
            }
        }
        server.start()
        val executor = Executors.newSingleThreadExecutor()
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { nowMs })
        val client = ApiClientFactory.createOkHttpClient(
            cookieJar = jar,
            dns = Dns { listOf(InetAddress.getLoopbackAddress()) },
        )
        try {
            val url = server.url("/x").newBuilder().host("api.bilibili.com").build()
            val future = executor.submit<Int> {
                client.newCall(Request.Builder().url(url).build()).execute().use { it.code }
            }
            assertTrue(requestStarted.await(5, TimeUnit.SECONDS))

            // 请求按 epoch 0 发出；响应到达前新登录 B 推进 epoch 并写入 B Cookie。
            val bEpoch = jar.authGuard.advance()
            assertTrue(
                jar.putCookies(
                    listOf(StoredCookie(name = "SESSDATA", value = "b-cookie", domain = ProtocolConfig.COOKIE_DOMAIN)),
                    bEpoch,
                ),
            )
            releaseResponse.countDown()

            assertEquals(200, future.get(5, TimeUnit.SECONDS))
            assertEquals("b-cookie", jar.cookieValue("SESSDATA"))
            assertEquals(null, jar.cookieValue("bili_jct"))
            assertEquals(listOf("b-cookie"), jar.all().map { it.value })
            assertEquals(listOf("b-cookie"), store.readAll().map { it.value })
        } finally {
            releaseResponse.countDown()
            server.shutdown()
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
            executor.shutdownNow()
        }
    }

    @Test
    fun `bound auth flow epoch is sent to okhttp and stale set-cookie is rejected`() {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                assertNull(request.getHeader(AUTH_EPOCH_HEADER))
                return MockResponse()
                    .setResponseCode(200)
                    .addHeader(HttpHeaders.SetCookie, "SESSDATA=stale-a; Path=/; Domain=bilibili.com")
                    .addHeader(HttpHeaders.SetCookie, "bili_jct=stale-jct; Path=/; Domain=bilibili.com")
                    .setBody("{}")
            }
        }
        server.start()
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { nowMs })
        val httpClient = ApiClientFactory.createHttpClient(
            cookieJar = jar,
            dns = Dns { listOf(InetAddress.getLoopbackAddress()) },
        )
        val client = ApiClient(
            httpClient = httpClient,
            retryPolicy = RetryPolicy(maxRetries = 0),
            sleeper = {},
            jitter = { 0L },
        )
        try {
            val aEpoch = jar.authGuard.capture()
            val bEpoch = jar.authGuard.advance()
            assertTrue(
                jar.putCookies(
                    listOf(StoredCookie(name = "SESSDATA", value = "b-cookie", domain = ProtocolConfig.COOKIE_DOMAIN)),
                    bEpoch,
                ),
            )

            runBlocking {
                withContext(jar.authGuard.epochContext(aEpoch)) {
                    val result = client.get(
                        server.url("/x").newBuilder().host("api.bilibili.com").build().toString(),
                    )
                    assertIs<AppResult.Success<RawResponse>>(result)
                }
            }

            assertEquals("b-cookie", jar.cookieValue("SESSDATA"))
            assertNull(jar.cookieValue("bili_jct"))
            assertEquals(listOf("b-cookie"), jar.all().map { it.value })
            assertEquals(listOf("b-cookie"), store.readAll().map { it.value })
        } finally {
            client.close()
            server.shutdown()
        }
    }

    @Test
    fun `stale login JSON cookies are rejected before touching store`() = runTest {
        val store = InMemoryCookieStore()
        val jar = BiliCookieJar(store, nowMs = { nowMs })
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keyPair.public.encoded) +
            "\n-----END PUBLIC KEY-----\n"
        val engine = MockEngine {
            // 模拟 appPasswordLogin 请求发出后（已捕获旧 epoch），新登录先提交并写入 B Cookie。
            val bEpoch = jar.authGuard.advance()
            assertTrue(
                jar.putCookies(
                    listOf(StoredCookie(name = "SESSDATA", value = "b-cookie", domain = ProtocolConfig.COOKIE_DOMAIN)),
                    bEpoch,
                ),
            )
            respond(
                content = """{"code":0,"message":"0","data":{"status":0,"token_info":{"access_token":"a-access","refresh_token":"a-refresh"},"cookie_info":{"cookies":[{"name":"SESSDATA","value":"stale-a"},{"name":"bili_jct","value":"stale-jct"}]}}}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val apiClient = ApiClient(
            httpClient = ApiClientFactory.createHttpClient(cookieJar = jar, engine = engine),
            retryPolicy = RetryPolicy(),
            sleeper = {},
            jitter = { 0L },
        )
        val api = KtorBiliApi(
            apiClient = apiClient,
            cookieJar = jar,
            wbiKeyStore = InMemoryWbiKeyStore(),
            dispatcherProvider = DefaultDispatcherProvider(),
            clockSeconds = { nowSec },
            clockMillis = { nowMs },
        )
        try {
            val result = assertIs<AppResult.Success<LoginResult>>(
                api.appPasswordLogin(
                    username = "a@example.com",
                    password = "pw",
                    passwordKey = PasswordKey(hash = "0123456789abcdef0123456789abcdef", key = pem),
                ),
            )
            assertEquals(0, result.value.status)
            assertEquals("b-cookie", jar.cookieValue("SESSDATA"))
            assertEquals(setOf("b-cookie"), store.readAll().map { it.value }.toSet())
            assertEquals(listOf("b-cookie"), jar.all().map { it.value })
        } finally {
            apiClient.close()
        }
    }
}
