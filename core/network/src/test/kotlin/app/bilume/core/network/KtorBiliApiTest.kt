package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.model.CommentKind
import app.bilume.core.model.FeedItem
import app.bilume.core.model.SearchType
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoSummary
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.io.Closeable
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class KtorBiliApiTest {
    private val nowSec = 1_702_204_169L
    private val keys = WbiKeys(
        imgKey = "7cd084941338484aae1ad9425b84077c",
        subKey = "4932caff0ff746eab6f01bf08b70ac45",
        fetchedAtEpochMs = nowSec * 1000L,
    )
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "缺少 fixture: $name" }
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    private class Harness(
        val api: KtorBiliApi,
        val apiClient: ApiClient,
        val jar: BiliCookieJar,
        val store: InMemoryCookieStore,
        val wbiStore: InMemoryWbiKeyStore,
        val requests: MutableList<HttpRequestData>,
    ) : Closeable {
        override fun close() {
            apiClient.close()
        }
    }

    private fun harness(
        initialKeys: WbiKeys? = null,
        initialCookies: List<StoredCookie> = emptyList(),
        onAuthRequired: (AppError, Long) -> Unit = { _, _ -> },
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): Harness {
        val store = InMemoryCookieStore(initialCookies)
        val jar = BiliCookieJar(store, nowMs = { nowSec * 1000L })
        val wbiStore = InMemoryWbiKeyStore(initialKeys)
        val requests = mutableListOf<HttpRequestData>()
        val engine = MockEngine { request ->
            requests.add(request)
            handler(request)
        }
        val httpClient = ApiClientFactory.createHttpClient(cookieJar = jar, engine = engine)
        val apiClient = ApiClient(
            httpClient = httpClient,
            retryPolicy = RetryPolicy(),
            sleeper = {},
            jitter = { 0L },
        )
        val api = KtorBiliApi(
            apiClient = apiClient,
            cookieJar = jar,
            wbiKeyStore = wbiStore,
            dispatcherProvider = DefaultDispatcherProvider(),
            clockSeconds = { nowSec },
            clockMillis = { nowSec * 1000L },
            onAuthRequired = onAuthRequired,
        )
        return Harness(api, apiClient, jar, store, wbiStore, requests)
    }

    private fun MockRequestHandleScope.json(content: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(content = content, status = status, headers = jsonHeaders)

    private fun MockRequestHandleScope.jsonFixture(name: String) = json(fixture(name))

    private fun formParams(bodyText: String): Map<String, String> =
        bodyText.split("&").filter { it.isNotEmpty() }.associate { pair ->
            val index = pair.indexOf('=')
            val rawKey = if (index >= 0) pair.substring(0, index) else pair
            val rawValue = if (index >= 0) pair.substring(index + 1) else ""
            java.net.URLDecoder.decode(rawKey, Charsets.UTF_8) to
                java.net.URLDecoder.decode(rawValue, Charsets.UTF_8)
        }

    @Test
    fun `nav parses login profile wbi keys and caches them`() = runTest {
        val h = harness { jsonFixture("nav_login.json") }
        val result = h.api.nav()
        val state = assertIs<AppResult.Success<NavState>>(result).value
        assertTrue(state.isLogin)
        assertEquals(900_000_001L, state.mid)
        assertEquals("测试用户", state.uname)
        assertEquals("https://i0.hdslb.com/bfs/face/test.jpg", state.face)
        assertEquals(6, state.level)
        assertTrue(state.isVip)
        assertEquals("大会员", state.vipLabel)
        assertEquals(keys, state.wbiKeys)
        assertEquals(keys, h.wbiStore.get())

        val request = h.requests.single()
        assertEquals("api.bilibili.com", request.url.host)
        assertEquals("/x/web-interface/nav", request.url.encodedPath)
        assertEquals(HttpMethod.Get, request.method)
        assertEquals(ProtocolConfig.DEFAULT_USER_AGENT, request.headers[HttpHeaders.UserAgent])
        assertEquals(ProtocolConfig.DEFAULT_REFERER, request.headers["Referer"])
        assertNull(request.headers["Origin"])
        h.close()
    }

    @Test
    fun `nav -101 still caches wbi keys and reports login required`() = runTest {
        val h = harness { jsonFixture("nav_guest.json") }
        val result = h.api.nav()
        val failure = assertIs<AppResult.Failure>(result)
        val error = assertIs<AppError.Api>(failure.error)
        assertEquals(-101, error.code)
        assertEquals(ApiErrorKind.Unauthorized, error.kind)
        assertTrue(error.loginRequired)
        assertEquals(keys, h.wbiStore.get())
        h.close()
    }

    @Test
    fun `feed recommend signs with wbi keys and parses cards`() = runTest {
        val h = harness(initialKeys = keys) { jsonFixture("feed_recommend.json") }
        val page = assertIs<AppResult.Success<app.bilume.core.model.FeedPage>>(h.api.feedRecommend()).value
        assertEquals(3, page.items.size)
        assertIs<FeedItem.Video>(page.items[0])
        assertIs<FeedItem.Unknown>(page.items[1])
        assertEquals("next-key-001", page.nextKey)
        assertEquals(false, page.end)

        val url = h.requests.single().url
        assertEquals("api.bilibili.com", url.host)
        assertEquals("/x/web-interface/wbi/index/top/feed/rcmd", url.encodedPath)
        assertEquals("12", url.parameters["ps"])
        assertEquals("4", url.parameters["fresh_type"])
        assertEquals("V8", url.parameters["feed_version"])
        assertEquals("1430650", url.parameters["web_location"])
        assertEquals("1702204169", url.parameters["wts"])
        assertEquals("7b6624a044271f3bcccd83ad1756446d", url.parameters["w_rid"])

        val second = assertIs<AppResult.Success<app.bilume.core.model.FeedPage>>(
            h.api.feedRecommend(key = "next-key-001", refresh = false),
        ).value
        assertNotNull(second)
        val secondUrl = h.requests[1].url
        assertEquals("3", secondUrl.parameters["fresh_type"])
        assertEquals("next-key-001", secondUrl.parameters["key"])
        assertEquals("1702204169", secondUrl.parameters["wts"])
        assertEquals("75545721046f61b91a9f925a36fcdf82", secondUrl.parameters["w_rid"])
        h.close()
    }

    @Test
    fun `feed recommend fetches nav first when wbi keys are missing`() = runTest {
        val h = harness(initialKeys = null) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.NAV -> jsonFixture("nav_login.json")
                ProtocolConfig.Paths.FEED_RECOMMEND -> jsonFixture("feed_recommend.json")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val result = h.api.feedRecommend()
        assertIs<AppResult.Success<*>>(result)
        assertEquals(listOf(ProtocolConfig.Paths.NAV, ProtocolConfig.Paths.FEED_RECOMMEND), h.requests.map { it.url.encodedPath })
        assertEquals(keys, h.wbiStore.get())
        assertEquals("7b6624a044271f3bcccd83ad1756446d", h.requests[1].url.parameters["w_rid"])
        h.close()
    }

    @Test
    fun `signature 403 refreshes wbi keys once and retries`() = runTest {
        val staleKeys = WbiKeys(imgKey = "a".repeat(32), subKey = "b".repeat(32), fetchedAtEpochMs = 1L)
        var feedCalls = 0
        val h = harness(initialKeys = staleKeys) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.NAV -> jsonFixture("nav_login.json")
                ProtocolConfig.Paths.FEED_RECOMMEND -> {
                    feedCalls += 1
                    if (feedCalls == 1) {
                        json("""{"code":-403,"message":"请求被拦截，签名校验失败"}""")
                    } else {
                        jsonFixture("feed_recommend.json")
                    }
                }
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val result = h.api.feedRecommend()
        assertIs<AppResult.Success<*>>(result)
        assertEquals(
            listOf(ProtocolConfig.Paths.FEED_RECOMMEND, ProtocolConfig.Paths.NAV, ProtocolConfig.Paths.FEED_RECOMMEND),
            h.requests.map { it.url.encodedPath },
        )
        assertEquals(keys, h.wbiStore.get())
        assertEquals("7b6624a044271f3bcccd83ad1756446d", h.requests[2].url.parameters["w_rid"])
        h.close()
    }

    @Test
    fun `signature 403 does not loop when retry still fails`() = runTest {
        val h = harness(initialKeys = keys) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.NAV -> jsonFixture("nav_login.json")
                ProtocolConfig.Paths.FEED_RECOMMEND -> json("""{"code":-403,"message":"签名错误"}""")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val failure = assertIs<AppResult.Failure>(h.api.feedRecommend())
        val error = assertIs<AppError.Api>(failure.error)
        assertEquals(-403, error.code)
        assertEquals(ApiErrorKind.Forbidden, error.kind)
        assertEquals(3, h.requests.size)
        h.close()
    }

    @Test
    fun `playUrl -101 is media login required with wbi params`() = runTest {
        val h = harness(initialKeys = keys) { json("""{"code":-101,"message":"账号未登录"}""") }
        val failure = assertIs<AppResult.Failure>(h.api.playUrl("BV1TEST000001", 10001001L, 80))
        assertEquals(AppError.Media(-101, MediaErrorKind.LoginRequired), failure.error)

        val url = h.requests.single().url
        assertEquals("/x/player/wbi/playurl", url.encodedPath)
        assertEquals("BV1TEST000001", url.parameters["bvid"])
        assertEquals("10001001", url.parameters["cid"])
        assertEquals("80", url.parameters["qn"])
        assertEquals("4048", url.parameters["fnval"])
        assertEquals("0", url.parameters["fnver"])
        assertEquals("1", url.parameters["fourk"])
        assertEquals("1702204169", url.parameters["wts"])
        assertEquals("d48a235eefadbe75ce7e6b5f31cfbd98", url.parameters["w_rid"])
        h.close()
    }

    @Test
    fun `account endpoints map -101 to unauthorized and -352 to risk control`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.POPULAR -> json("""{"code":-101,"message":"账号未登录"}""")
                ProtocolConfig.Paths.VIDEO_VIEW -> json("""{"code":-352,"message":"风控校验失败"}""")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val unauthorized = assertIs<AppResult.Failure>(h.api.popular(1))
        val apiError = assertIs<AppError.Api>(unauthorized.error)
        assertEquals(-101, apiError.code)
        assertEquals(ApiErrorKind.Unauthorized, apiError.kind)
        assertTrue(apiError.loginRequired)

        val risk = assertIs<AppResult.Failure>(h.api.videoView("BV1TEST000001"))
        val riskError = assertIs<AppError.Api>(risk.error)
        assertEquals(-352, riskError.code)
        assertEquals(ApiErrorKind.RiskControl, riskError.kind)
        h.close()
    }

    @Test
    fun `account -101 and -111 notify onAuthRequired once with the mapped error`() = runTest {
        val notified = mutableListOf<AppError>()
        val h = harness(onAuthRequired = { error, _ -> notified += error }) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.POPULAR -> json("""{"code":-101,"message":"账号未登录"}""")
                ProtocolConfig.Paths.VIDEO_VIEW -> json("""{"code":-111,"message":"csrf 校验失败"}""")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val first = assertIs<AppResult.Failure>(h.api.popular(1))
        val second = assertIs<AppResult.Failure>(h.api.videoView("BV1TEST000001"))

        assertEquals(listOf(first.error, second.error), notified)
        assertEquals(AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized), notified[0])
        assertEquals(AppError.Api(-111, "csrf 校验失败", ApiErrorKind.Unauthorized), notified[1])
        h.close()
    }

    @Test
    fun `auth callback carries request epoch and stale -101 after epoch advance is ignored`() = runTest {
        val notified = mutableListOf<Pair<AppError, Long>>()
        val h = harness(onAuthRequired = { error, epoch -> notified += error to epoch }) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.POPULAR -> json("""{"code":-101,"message":"账号未登录"}""")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val requestEpoch = h.jar.authGuard.currentEpoch()
        assertIs<AppResult.Failure>(h.api.popular(1))
        assertEquals(1, notified.size)
        assertEquals(AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized), notified.single().first)
        assertEquals(requestEpoch, notified.single().second)

        notified.clear()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val stale = harness(onAuthRequired = { error, epoch -> notified += error to epoch }) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.POPULAR -> {
                    started.complete(Unit)
                    release.await()
                    json("""{"code":-101,"message":"账号未登录"}""")
                }

                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val job = async { stale.api.popular(1) }
        started.await()
        stale.jar.authGuard.advance()
        release.complete(Unit)
        assertIs<AppResult.Failure>(job.await())
        assertTrue(notified.isEmpty(), "stale callback should be suppressed: $notified")
        stale.close()
        h.close()
    }

    @Test
    fun `cookie refresh stops before confirm when epoch advances after refresh step`() = runTest {
        val refreshStarted = CompletableDeferred<Unit>()
        val releaseRefresh = CompletableDeferred<Unit>()
        lateinit var h: Harness
        h = harness(
            initialCookies = listOf(
                StoredCookie(name = "bili_jct", value = "csrf-fixture", domain = "bilibili.com"),
                StoredCookie(name = "refresh_csrf", value = "rcsrf-cookie", domain = "bilibili.com"),
            ),
        ) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.COOKIE_INFO -> json(
                    """{"code":0,"data":{"refresh":true,"timestamp":1700001111,"refresh_csrf":"rcsrf","refresh_token":"rtoken"}}""",
                )

                ProtocolConfig.Paths.COOKIE_REFRESH -> {
                    refreshStarted.complete(Unit)
                    releaseRefresh.await()
                    json(
                        """{"code":0,"data":{"refresh":true,"timestamp":1700002222,"refresh_csrf":"rcsrf2","refresh_token":"rtoken2"}}""",
                    )
                }

                ProtocolConfig.Paths.COOKIE_CONFIRM -> error("confirm must not be called after epoch change")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val job = async { h.api.cookieRefresh() }
        refreshStarted.await()
        h.jar.authGuard.advance()
        releaseRefresh.complete(Unit)

        val result = job.await()
        assertIs<AppResult.Failure>(result)
        assertEquals(AppError.LoginRequired, result.error)
        assertEquals(
            listOf(ProtocolConfig.Paths.COOKIE_INFO, ProtocolConfig.Paths.COOKIE_REFRESH),
            h.requests.map { it.url.encodedPath },
        )
        h.close()
    }

    @Test
    fun `cookie refresh in new epoch does not join stale refresh flight`() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        var infoCalls = 0
        val h = harness(
            initialCookies = listOf(
                StoredCookie(name = "bili_jct", value = "csrf-fixture", domain = "bilibili.com"),
            ),
        ) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.COOKIE_INFO -> {
                    infoCalls++
                    if (infoCalls == 1) {
                        firstStarted.complete(Unit)
                        releaseFirst.await()
                        json("""{"code":0,"data":{"refresh":true,"timestamp":1700001111,"refresh_csrf":"rcsrf","refresh_token":"rtoken"}}""")
                    } else {
                        json("""{"code":0,"data":{"refresh":false}}""")
                    }
                }

                ProtocolConfig.Paths.COOKIE_REFRESH,
                ProtocolConfig.Paths.COOKIE_CONFIRM -> error("stale refresh must not continue")

                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val stale = async { h.api.cookieRefresh() }
        firstStarted.await()
        h.jar.authGuard.advance()

        val fresh = assertIs<AppResult.Success<CookieRefreshResult>>(h.api.cookieRefresh())
        assertEquals(false, fresh.value.refreshed)
        assertEquals(2, infoCalls)

        releaseFirst.complete(Unit)
        val staleResult = assertIs<AppResult.Failure>(stale.await())
        assertEquals(AppError.LoginRequired, staleResult.error)
        h.close()
    }

    @Test
    fun `playUrl -101 notifies onAuthRequired with media login required`() = runTest {
        val notified = mutableListOf<AppError>()
        val h = harness(initialKeys = keys, onAuthRequired = { error, _ -> notified += error }) {
            json("""{"code":-101,"message":"账号未登录"}""")
        }
        val failure = assertIs<AppResult.Failure>(h.api.playUrl("BV1TEST000001", 10001001L, 80))

        assertEquals(AppError.Media(-101, MediaErrorKind.LoginRequired), failure.error)
        assertEquals(listOf(failure.error), notified)
        h.close()
    }

    @Test
    fun `non auth failures and successful nav do not notify onAuthRequired`() = runTest {
        val notified = mutableListOf<AppError>()
        val h = harness(onAuthRequired = { error, _ -> notified += error }) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.NAV -> jsonFixture("nav_login.json")
                ProtocolConfig.Paths.POPULAR -> json("""{"code":-352,"message":"风控校验失败"}""")
                ProtocolConfig.Paths.VIDEO_VIEW -> json("""{"code":-403,"message":"访问权限不足"}""")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        assertIs<AppResult.Success<NavState>>(h.api.nav())
        assertIs<AppResult.Failure>(h.api.popular(1))
        assertIs<AppResult.Failure>(h.api.videoView("BV1TEST000001"))

        assertTrue(notified.isEmpty())
        h.close()
    }

    @Test
    fun `wbi retry notifies onAuthRequired only for the final auth failure`() = runTest {
        val notified = mutableListOf<AppError>()
        var feedCalls = 0
        val h = harness(initialKeys = keys, onAuthRequired = { error, _ -> notified += error }) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.NAV -> jsonFixture("nav_login.json")
                ProtocolConfig.Paths.FEED_RECOMMEND -> {
                    feedCalls += 1
                    if (feedCalls == 1) {
                        json("""{"code":-403,"message":"请求被拦截，签名校验失败"}""")
                    } else {
                        json("""{"code":-101,"message":"账号未登录"}""")
                    }
                }
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val failure = assertIs<AppResult.Failure>(h.api.feedRecommend())

        assertEquals(AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized), failure.error)
        assertEquals(listOf<AppError>(failure.error), notified)
        assertEquals(3, h.requests.size)
        h.close()
    }

    @Test
    fun `comments sends pagination_str and parses heterogeneous comments`() = runTest {
        val h = harness(initialKeys = keys) { jsonFixture("comments.json") }
        val page = assertIs<AppResult.Success<CommentPage>>(
            h.api.comments(oid = 900001L, cursor = "cursor-2", sort = CommentSort.Hot),
        ).value
        assertEquals(5, page.comments.size)
        assertEquals("cursor-2", page.nextCursor)
        assertEquals(false, page.end)
        assertTrue(page.comments[0].isPinned)
        assertEquals(CommentKind.Unknown, page.comments[3].kind)
        assertEquals("[暂不支持的内容]", page.comments[3].content)

        val url = h.requests.single().url
        assertEquals("/x/v2/reply/wbi/main", url.encodedPath)
        assertEquals("900001", url.parameters["oid"])
        assertEquals("1", url.parameters["type"])
        assertEquals("3", url.parameters["mode"])
        assertEquals("1", url.parameters["plat"])
        assertEquals("20", url.parameters["ps"])
        assertEquals("""{"offset":"cursor-2"}""", url.parameters["pagination_str"])
        assertEquals("1702204169", url.parameters["wts"])
        assertEquals("93c3670ccf8c56574e9b8db378fc03d3", url.parameters["w_rid"])
        h.close()
    }

    @Test
    fun `qr poll maps scanning codes through passport endpoint`() = runTest {
        val responses = listOf(
            """{"code":0,"data":{"code":86101,"message":"未扫码"}}""",
            """{"code":0,"data":{"code":86090,"message":"已扫码未确认"}}""",
            """{"code":0,"data":{"code":0,"message":"","url":"https://passport.biligame.com/x?a=1","refresh_token":"refresh-fixture","timestamp":1700000000}}""",
            """{"code":0,"data":{"code":86038,"message":"二维码已失效"}}""",
        )
        val index = AtomicInteger(0)
        val h = harness { request ->
            assertEquals("passport.bilibili.com", request.url.host)
            assertEquals(ProtocolConfig.Paths.QR_POLL, request.url.encodedPath)
            assertEquals("qr-key-fixture", request.url.parameters["qrcode_key"])
            json(responses[index.getAndIncrement()])
        }
        val expected = listOf(QrPollStatus.NotScanned, QrPollStatus.Scanned, QrPollStatus.Success, QrPollStatus.Expired)
        for (status in expected) {
            val poll = assertIs<AppResult.Success<QrPoll>>(h.api.qrPoll("qr-key-fixture")).value
            assertEquals(status, poll.status)
            if (status == QrPollStatus.Success) {
                assertEquals("https://passport.biligame.com/x?a=1", poll.url)
                assertEquals("refresh-fixture", poll.refreshToken)
                assertEquals(1_700_000_000L, poll.timestamp)
            }
            if (status == QrPollStatus.Expired) {
                assertEquals(86038, poll.code)
            }
        }
        assertEquals(4, h.requests.size)
        h.close()
    }

    @Test
    fun `passwordLogin encrypts password with fetched password key`() = runTest {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keyPair.public.encoded) +
            "\n-----END PUBLIC KEY-----\n"
        val hash = "0123456789abcdef0123456789abcdef"
        var capturedForm: Map<String, String>? = null
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.PASSWORD_KEY -> json("""{"code":0,"data":{"hash":"$hash","key":${kotlinx.serialization.json.JsonPrimitive(pem)}}}""")
                ProtocolConfig.Paths.PASSWORD_LOGIN -> {
                    capturedForm = formParams(request.body.toByteArray().decodeToString())
                    json("""{"code":0,"data":{"status":0,"message":"","url":"https://www.bilibili.com","refresh_token":"rt","timestamp":1700000001}}""")
                }
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val login = assertIs<AppResult.Success<LoginResult>>(
            h.api.passwordLogin(
                username = "user-fixture",
                password = "pass 中",
                geetest = GeetestResult(token = "t", challenge = "c", validate = "v"),
            ),
        ).value
        assertTrue(login.isSuccess)
        assertEquals("rt", login.refreshToken)
        assertEquals(
            listOf(ProtocolConfig.Paths.PASSWORD_KEY, ProtocolConfig.Paths.PASSWORD_LOGIN),
            h.requests.map { it.url.encodedPath },
        )
        val loginRequest = h.requests[1]
        assertEquals(HttpMethod.Post, loginRequest.method)
        assertEquals("passport.bilibili.com", loginRequest.url.host)
        assertEquals(ProtocolConfig.DEFAULT_ORIGIN, loginRequest.headers["Origin"])

        val form = assertNotNull(capturedForm)
        assertEquals("user-fixture", form["username"])
        assertEquals("0", form["keep"])
        assertEquals("t", form["token"])
        assertEquals("c", form["challenge"])
        assertEquals("v", form["validate"])
        assertEquals("v|jordan", form["seccode"])
        assertEquals("main_web", form["source"])

        val encrypted = assertNotNull(form["password"])
        val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, keyPair.private)
        val decrypted = String(cipher.doFinal(Base64.getDecoder().decode(encrypted)), Charsets.UTF_8)
        assertEquals(hash + "pass 中", decrypted)
        h.close()
    }

    @Test
    fun `passwordLogin uses injected password key without fetching`() = runTest {
        val h = harness { request ->
            if (request.url.encodedPath == ProtocolConfig.Paths.PASSWORD_LOGIN) {
                json("""{"code":0,"data":{"status":2,"message":"需要验证"}}""")
            } else {
                error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val dummyPem = PasswordCryptoTestSupport.pem()
        val result = h.api.passwordLogin(
            username = "user-fixture",
            password = "secret",
            geetest = GeetestResult("t", "c", "v"),
            passwordKey = PasswordKey(hash = "hash-fixture", key = dummyPem),
            keep = true,
            goUrl = "https://www.bilibili.com/",
        )
        val login = assertIs<AppResult.Success<LoginResult>>(result).value
        assertEquals(2, login.status)
        assertTrue(login.requiresRiskChallenge)
        assertEquals(1, h.requests.size)
        h.close()
    }

    @Test
    fun `danmaku segment returns binary and maps json error`() = runTest {
        val bytes = byteArrayOf(0x08, 0x01, 0x12, 0x03, 0x61, 0x62, 0x63)
        var jsonResponse = false
        val h = harness(initialKeys = keys) { request ->
            if (jsonResponse) {
                json("""{"code":-404,"message":"啥都木有"}""")
            } else {
                respond(content = bytes, status = HttpStatusCode.OK, headers = headersOf(HttpHeaders.ContentType, "application/octet-stream"))
            }
        }
        val segment = assertIs<AppResult.Success<ByteArray>>(h.api.danmakuSegment(10001001L, 1)).value
        assertContentEquals(bytes, segment)
        val url = h.requests[0].url
        assertEquals("/x/v2/dm/web/seg.so", url.encodedPath)
        assertEquals("1", url.parameters["type"])
        assertEquals("10001001", url.parameters["oid"])
        assertEquals("1", url.parameters["segment_index"])

        val wbiSegment = assertIs<AppResult.Success<ByteArray>>(
            h.api.danmakuSegment(10001001L, 2, wbi = true),
        ).value
        assertContentEquals(bytes, wbiSegment)
        val wbiUrl = h.requests[1].url
        assertEquals("/x/v2/dm/wbi/web/seg.so", wbiUrl.encodedPath)
        assertEquals("2", wbiUrl.parameters["segment_index"])
        assertEquals("1702204169", wbiUrl.parameters["wts"])
        assertNotNull(wbiUrl.parameters["w_rid"])

        jsonResponse = true
        val failure = assertIs<AppResult.Failure>(h.api.danmakuSegment(10001001L, 3))
        val error = assertIs<AppError.Api>(failure.error)
        assertEquals(-404, error.code)
        assertEquals(ApiErrorKind.NotFound, error.kind)
        h.close()
    }

    @Test
    fun `fingerSpi and genWebTicket persist cookies`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.FINGER_SPI -> json("""{"code":0,"data":{"b_3":"buvid3-fixture","b_4":"buvid4-fixture"}}""")
                ProtocolConfig.Paths.WEB_TICKET -> {
                    assertEquals("api.bilibili.com", request.url.host)
                    assertEquals(HttpMethod.Post, request.method)
                    assertEquals("ec02", request.url.parameters["key_id"])
                    assertEquals(
                        "4899d09c73cc357c191a77c41562ea9a7b07e858e534040cf2a24bbadbecbbbf",
                        request.url.parameters["hexsign"],
                    )
                    assertEquals("1702204169", request.url.parameters["context[ts]"])
                    assertEquals("", request.url.parameters["csrf"])
                    json("""{"code":0,"data":{"ticket":"ticket-fixture","created_at":1702204169,"ttl":259200,"nav":{"img":"https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png","sub":"https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"}}}""")
                }
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val pair = assertIs<AppResult.Success<BuvidPair>>(h.api.fingerSpi()).value
        assertEquals("buvid3-fixture", pair.buvid3)
        assertEquals("buvid4-fixture", pair.buvid4)
        assertEquals("buvid3-fixture", h.jar.cookieValue("buvid3"))
        assertEquals("buvid4-fixture", h.jar.cookieValue("buvid4"))

        val ticket = assertIs<AppResult.Success<BiliTicketResult>>(h.api.genWebTicket()).value
        assertEquals("ticket-fixture", ticket.ticket)
        assertEquals(259_200L, ticket.ttlSec)
        assertEquals(keys.imgKey, ticket.navImgKey)
        assertEquals(keys.subKey, ticket.navSubKey)
        assertEquals("ticket-fixture", h.jar.cookieValue("bili_ticket"))
        val stored = h.store.readAll().single { it.name == "bili_ticket" }
        assertEquals((1_702_204_169L + 259_200L) * 1000L, stored.expiresAtEpochMs)
        h.close()
    }

    @Test
    fun `cookie refresh chains info refresh and confirm`() = runTest {
        var confirmForm: Map<String, String>? = null
        var refreshForm: Map<String, String>? = null
        val h = harness(
            initialCookies = listOf(
                StoredCookie(name = "bili_jct", value = "csrf-fixture", domain = "bilibili.com"),
                StoredCookie(name = "refresh_csrf", value = "rcsrf-cookie", domain = "bilibili.com"),
            ),
        ) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.COOKIE_INFO -> {
                    assertEquals(HttpMethod.Get, request.method)
                    assertEquals("csrf-fixture", request.url.parameters["csrf"])
                    json("""{"code":0,"data":{"refresh":true,"timestamp":1700001111,"refresh_csrf":"rcsrf","refresh_token":"rtoken"}}""")
                }
                ProtocolConfig.Paths.COOKIE_REFRESH -> {
                    refreshForm = formParams(request.body.toByteArray().decodeToString())
                    json("""{"code":0,"data":{"refresh":true,"timestamp":1700002222,"refresh_csrf":"rcsrf2","refresh_token":"rtoken2"}}""")
                }
                ProtocolConfig.Paths.COOKIE_CONFIRM -> {
                    confirmForm = formParams(request.body.toByteArray().decodeToString())
                    json("""{"code":0,"data":{"refresh":false}}""")
                }
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val result = assertIs<AppResult.Success<CookieRefreshResult>>(h.api.cookieRefresh()).value
        assertTrue(result.refreshed)
        assertEquals("rtoken", result.info.refreshToken)
        assertEquals(
            listOf(ProtocolConfig.Paths.COOKIE_INFO, ProtocolConfig.Paths.COOKIE_REFRESH, ProtocolConfig.Paths.COOKIE_CONFIRM),
            h.requests.map { it.url.encodedPath },
        )
        assertEquals("csrf-fixture", refreshForm?.get("csrf"))
        assertEquals("rcsrf", refreshForm?.get("refresh_csrf"))
        assertEquals("main_web", refreshForm?.get("source"))
        assertEquals("rtoken", refreshForm?.get("refresh_token"))
        assertEquals("1700001111", refreshForm?.get("timestamp"))
        assertEquals("csrf-fixture", confirmForm?.get("csrf"))
        assertEquals("rtoken2", confirmForm?.get("refresh_token"))
        assertEquals("1700002222", confirmForm?.get("timestamp"))
        h.close()
    }

    @Test
    fun `cookie refresh no-op and incomplete parameters`() = runTest {
        val noop = harness { json("""{"code":0,"data":{"refresh":false}}""") }
        val noopResult = assertIs<AppResult.Success<CookieRefreshResult>>(noop.api.cookieRefresh()).value
        assertEquals(false, noopResult.refreshed)
        assertEquals(1, noop.requests.size)
        noop.close()

        val incomplete = harness { json("""{"code":0,"data":{"refresh":true,"timestamp":1700001111}}""") }
        val failure = assertIs<AppResult.Failure>(incomplete.api.cookieRefresh())
        val error = assertIs<AppError.Api>(failure.error)
        assertEquals(-1, error.code)
        assertEquals(ApiErrorKind.Unknown, error.kind)
        assertTrue(error.message.contains("Cookie 刷新参数不完整"))
        assertEquals(1, incomplete.requests.size)
        incomplete.close()
    }

    @Test
    fun `search dispatches all and video endpoints with wbi`() = runTest {
        val h = harness(initialKeys = keys) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.SEARCH_ALL -> jsonFixture("search_all.json")
                ProtocolConfig.Paths.SEARCH_TYPE -> json("""{"code":0,"data":{"page":1,"numPages":1,"numResults":1,"result":[{"bvid":"BV1TEST000001","aid":1,"title":"视频","duration":"01:00"}]}}""")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val all = assertIs<AppResult.Success<app.bilume.core.model.SearchResult>>(
            h.api.search("测试", SearchType.All, 1),
        ).value
        assertEquals(4, all.items.size)
        val allUrl = h.requests[0].url
        assertEquals("测试", allUrl.parameters["keyword"])
        assertEquals("20", allUrl.parameters["page_size"])
        assertNull(allUrl.parameters["search_type"])
        assertNotNull(allUrl.parameters["w_rid"])

        val video = assertIs<AppResult.Success<app.bilume.core.model.SearchResult>>(
            h.api.search("测试", SearchType.Video, 1),
        ).value
        assertEquals(1, video.items.size)
        assertEquals("video", h.requests[1].url.parameters["search_type"])
        assertTrue(video.end)
        h.close()
    }

    @Test
    fun `search suggest requests suggest host with encoded term and parses tags`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.SEARCH_SUGGEST -> jsonFixture("search_suggest.json")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val suggestions = assertIs<AppResult.Success<List<String>>>(h.api.searchSuggest("洛天依")).value
        assertContentEquals(
            listOf("洛天依", "洛天依 演唱会", "洛天依 歌曲", "洛天依 翻唱"),
            suggestions,
        )

        val request = h.requests.single()
        assertEquals("s.search.bilibili.com", request.url.host)
        assertEquals("/main/suggest", request.url.encodedPath)
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("洛天依", request.url.parameters["term"])
        assertTrue(request.url.encodedQuery.contains("term=%E6%B4%9B%E5%A4%A9%E4%BE%9D"))
        assertNull(request.url.parameters["w_rid"])
        assertNull(request.url.parameters["wts"])
        h.close()
    }

    @Test
    fun `search suggest maps business error and treats missing tag as empty`() = runTest {
        val h = harness { request ->
            when (request.url.parameters["term"]) {
                "空" -> json("""{"code":3,"result":{"tag":[]},"total_count":0}""")
                "缺字段" -> json("""{"code":0,"result":{}}""")
                "空标签" -> json("""{"code":0,"result":{"tag":[]}}""")
                else -> error("unexpected term: ${request.url.parameters["term"]}")
            }
        }
        val failure = assertIs<AppResult.Failure>(h.api.searchSuggest("空"))
        val error = assertIs<AppError.Api>(failure.error)
        assertEquals(3, error.code)
        assertTrue(assertIs<AppResult.Success<List<String>>>(h.api.searchSuggest("缺字段")).value.isEmpty())
        assertTrue(assertIs<AppResult.Success<List<String>>>(h.api.searchSuggest("空标签")).value.isEmpty())
        h.close()
    }

    @Test
    fun `dynamic feed comments replies history favorites and userSpace parse endpoints`() = runTest {
        val h = harness(initialKeys = keys) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.DYNAMIC_FEED -> jsonFixture("dynamic_feed.json")
                ProtocolConfig.Paths.REPLIES -> jsonFixture("replies.json")
                ProtocolConfig.Paths.HISTORY_CURSOR -> jsonFixture("history.json")
                ProtocolConfig.Paths.FAV_FOLDERS -> jsonFixture("fav_folders.json")
                ProtocolConfig.Paths.FAV_ITEMS -> jsonFixture("fav_items.json")
                ProtocolConfig.Paths.SPACE_ACC_INFO -> json("""{"code":0,"data":{"mid":900000002,"name":"UP主甲","face":"//i0.hdslb.com/bfs/face/up1.jpg","sign":"签名","level":6,"vip":{"status":1,"label":{"text":"年度大会员"}}}}""")
                ProtocolConfig.Paths.SPACE_ARC_SEARCH -> json("""{"code":0,"data":{"list":{"vlist":[{"bvid":"BV1TEST000001","aid":900001,"title":"投稿一","pic":"//i0.hdslb.com/bfs/archive/cover1.jpg","length":"05:12","play":100,"danmaku":2,"created":1700000000}]}}}""")
                ProtocolConfig.Paths.PLAYER_V2 -> jsonFixture("player_v2.json")
                ProtocolConfig.Paths.PLAY_URL -> jsonFixture("playurl.json")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val dynamic = assertIs<AppResult.Success<DynamicPage>>(h.api.dynamicFeed("offset-1")).value
        assertEquals(6, dynamic.items.size)
        assertEquals("offset-1", h.requests[0].url.parameters["offset"])
        assertEquals("all", h.requests[0].url.parameters["type"])
        assertEquals("-480", h.requests[0].url.parameters["timezone_offset"])

        val replies = assertIs<AppResult.Success<ReplyPage>>(h.api.replies(root = 5003L, cursor = "2", oid = 900001L)).value
        assertEquals(2, replies.replies.size)
        assertEquals("2", h.requests[1].url.parameters["pn"])
        assertEquals("900001", h.requests[1].url.parameters["oid"])
        assertEquals("5003", h.requests[1].url.parameters["root"])

        val history = assertIs<AppResult.Success<HistoryPage>>(h.api.history("1700009000:1700008000")).value
        assertEquals(2, history.items.size)
        assertEquals("1700009000", h.requests[2].url.parameters["max"])
        assertEquals("1700008000", h.requests[2].url.parameters["view_at"])
        assertEquals("archive", h.requests[2].url.parameters["business"])

        val folders = assertIs<AppResult.Success<List<app.bilume.core.model.FavoriteFolder>>>(h.api.favoriteFolders(900000002L)).value
        assertEquals(2, folders.size)
        assertEquals("900000002", h.requests[3].url.parameters["up_mid"])

        val favItems = assertIs<AppResult.Success<FavoriteItemsPage>>(h.api.favList("7000", 2)).value
        assertEquals(2, favItems.items.size)
        assertEquals("7000", h.requests[4].url.parameters["media_id"])
        assertEquals("2", h.requests[4].url.parameters["pn"])

        val space = assertIs<AppResult.Success<app.bilume.core.model.UserSpace>>(h.api.userSpace(900000002L, 1)).value
        assertEquals("UP主甲", space.user.name)
        assertTrue(space.user.isVip)
        assertEquals(1, space.videos.size)
        assertEquals("投稿一", space.videos[0].title)
        assertEquals("UP主甲", space.videos[0].up.name)
        assertEquals("900000002", h.requests[5].url.parameters["mid"])
        assertEquals("1", h.requests[6].url.parameters["pn"])

        val player = assertIs<AppResult.Success<PlayerV2Info>>(h.api.playerV2("BV1TEST000001", 10001001L)).value
        assertEquals(1, player.subtitles.size)
        assertEquals(2, player.viewPoints.size)
        assertNotNull(h.requests[7].url.parameters["w_rid"])

        val play = assertIs<AppResult.Success<PlayUrl>>(h.api.playUrl("BV1TEST000001", 10001001L, 80)).value
        assertEquals(80, play.quality)
        assertNotNull(play.dash)
        assertEquals("d48a235eefadbe75ce7e6b5f31cfbd98", h.requests[8].url.parameters["w_rid"])
        h.close()
    }

    @Test
    fun `video view popular heartbeat and exchangeCookie wire requests`() = runTest {
        var heartbeatForm: Map<String, String>? = null
        val h = harness(
            initialCookies = listOf(StoredCookie(name = "bili_jct", value = "csrf-cookie", domain = "bilibili.com")),
        ) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.VIDEO_VIEW -> jsonFixture("video_view.json")
                ProtocolConfig.Paths.POPULAR -> json("""{"code":0,"data":{"list":[{"id":1,"bvid":"BV1TEST000009","goto":"av","title":"热门视频","duration":30,"owner":{"mid":1,"name":"UP"},"stat":{"view":9}}],"no_more":true}}""")
                ProtocolConfig.Paths.HEARTBEAT -> {
                    assertEquals(HttpMethod.Post, request.method)
                    heartbeatForm = formParams(request.body.toByteArray().decodeToString())
                    json("""{"code":0,"message":"0"}""")
                }
                ProtocolConfig.Paths.EXCHANGE_COOKIE -> {
                    assertEquals(HttpMethod.Post, request.method)
                    assertEquals("passport.bilibili.com", request.url.host)
                    assertEquals("code-fixture", formParams(request.body.toByteArray().decodeToString())["code"])
                    json("""{"code":0,"data":{"status":0}}""")
                }
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val detail: VideoDetail = assertIs<AppResult.Success<VideoDetail>>(h.api.videoView("BV1TEST000001")).value
        assertEquals("BV1TEST000001", detail.bvid)

        val popular = assertIs<AppResult.Success<app.bilume.core.model.FeedPage>>(h.api.popular(2)).value
        assertEquals(1, popular.items.size)
        assertTrue(popular.end)
        assertEquals("2", h.requests[1].url.parameters["pn"])
        assertEquals("20", h.requests[1].url.parameters["ps"])

        val heartbeat = h.api.heartbeat(aid = 900001L, bvid = "BV1TEST000001", cid = 10001001L, playedTimeSec = 12L)
        assertIs<AppResult.Success<Unit>>(heartbeat)
        val form = assertNotNull(heartbeatForm)
        assertEquals("900001", form["aid"])
        assertEquals("BV1TEST000001", form["bvid"])
        assertEquals("10001001", form["cid"])
        assertEquals("12", form["played_time"])
        assertEquals("csrf-cookie", form["csrf"])
        assertEquals("api.bilibili.com", h.requests[2].url.host)

        assertIs<AppResult.Success<Unit>>(h.api.exchangeCookie("code-fixture"))
        h.close()
    }

    @Test
    fun `video related requests anonymous get and parses array`() = runTest {
        val h = harness { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.VIDEO_RELATED -> jsonFixture("video_related.json")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val related = assertIs<AppResult.Success<List<VideoSummary>>>(h.api.videoRelated("BV1p2j26LE66")).value
        assertEquals(listOf("BV1AB411c7XX", "BV1CD411c7YY"), related.map { it.bvid })
        val first = related[0]
        assertEquals(116799186146823L, first.aid)
        assertEquals(39343230250L, first.cid)
        assertEquals("相关推荐 & 演示", first.title)
        assertEquals("https://i0.hdslb.com/bfs/archive/related1.jpg", first.coverUrl)
        assertEquals(32L, first.durationSec)
        assertEquals(1_766_670_100L, first.publishedAtSec)
        assertEquals(304580068L, first.up.mid)
        assertEquals("UP主乙", first.up.name)
        assertEquals(98765432101L, first.stat.viewCount)
        assertEquals(56789L, first.stat.likeCount)
        val minimal = related[1]
        assertEquals("缺字段视频", minimal.title)
        assertEquals(0L, minimal.up.mid)
        assertEquals("", minimal.up.name)
        assertEquals(0L, minimal.stat.viewCount)

        val request = h.requests.single()
        assertEquals("api.bilibili.com", request.url.host)
        assertEquals("/x/web-interface/archive/related", request.url.encodedPath)
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("BV1p2j26LE66", request.url.parameters["bvid"])
        assertNull(request.url.parameters["w_rid"])
        assertNull(request.url.parameters["wts"])
        h.close()
    }

    @Test
    fun `video related maps business errors and tolerates missing or empty data`() = runTest {
        val authErrors = mutableListOf<AppError>()
        val h = harness(onAuthRequired = { error, _ -> authErrors += error }) { request ->
            when (request.url.parameters["bvid"]) {
                "BV1ERR" -> json("""{"code":-404,"message":"啥都木有"}""")
                "BV1MISSING" -> json("""{"code":0,"message":"OK"}""")
                "BV1EMPTY" -> json("""{"code":0,"message":"OK","data":[]}""")
                else -> error("unexpected bvid: ${request.url.parameters["bvid"]}")
            }
        }
        val failure = assertIs<AppResult.Failure>(h.api.videoRelated("BV1ERR"))
        val error = assertIs<AppError.Api>(failure.error)
        assertEquals(-404, error.code)
        assertEquals("啥都木有", error.message)
        assertTrue(authErrors.isEmpty())
        assertTrue(assertIs<AppResult.Success<List<VideoSummary>>>(h.api.videoRelated("BV1MISSING")).value.isEmpty())
        assertTrue(assertIs<AppResult.Success<List<VideoSummary>>>(h.api.videoRelated("BV1EMPTY")).value.isEmpty())
        h.close()
    }

    @Test
    fun `concurrent missing wbi key requests share a single nav refresh`() = runTest {
        val navStarted = CompletableDeferred<Unit>()
        val releaseNav = CompletableDeferred<Unit>()
        var navCalls = 0
        val h = harness(initialKeys = null) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.NAV -> {
                    navCalls += 1
                    navStarted.complete(Unit)
                    releaseNav.await()
                    jsonFixture("nav_login.json")
                }
                ProtocolConfig.Paths.FEED_RECOMMEND -> jsonFixture("feed_recommend.json")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val jobs = List(5) { async { h.api.feedRecommend() } }
        navStarted.await()
        advanceUntilIdle()
        releaseNav.complete(Unit)
        val results = jobs.awaitAll()

        assertTrue(results.all { it is AppResult.Success<*> }, "results=$results")
        assertEquals(1, navCalls)
        assertEquals(5, h.requests.count { it.url.encodedPath == ProtocolConfig.Paths.FEED_RECOMMEND })
        assertEquals(keys, h.wbiStore.get())
        h.close()
    }

    @Test
    fun `concurrent signature failures share a single wbi refresh`() = runTest {
        val staleKeys = WbiKeys(imgKey = "a".repeat(32), subKey = "b".repeat(32), fetchedAtEpochMs = 1L)
        val allRejected = CompletableDeferred<Unit>()
        val releaseNav = CompletableDeferred<Unit>()
        val rejectedKeys = mutableSetOf<String>()
        var navCalls = 0
        val h = harness(initialKeys = staleKeys) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.NAV -> {
                    navCalls += 1
                    releaseNav.await()
                    jsonFixture("nav_login.json")
                }
                ProtocolConfig.Paths.FEED_RECOMMEND -> {
                    val key = request.url.parameters["key"].orEmpty()
                    if (rejectedKeys.add(key)) {
                        if (rejectedKeys.size == 5) allRejected.complete(Unit)
                        json("""{"code":-403,"message":"请求被拦截，签名校验失败"}""")
                    } else {
                        jsonFixture("feed_recommend.json")
                    }
                }
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val jobs = List(5) { index -> async { h.api.feedRecommend(key = "k$index") } }
        allRejected.await()
        advanceUntilIdle()
        releaseNav.complete(Unit)
        val results = jobs.awaitAll()

        assertTrue(results.all { it is AppResult.Success<*> }, "results=$results")
        assertEquals(1, navCalls)
        assertEquals(10, h.requests.count { it.url.encodedPath == ProtocolConfig.Paths.FEED_RECOMMEND })
        assertEquals(keys, h.wbiStore.get())
        h.close()
    }

    @Test
    fun `concurrent cookie refresh calls share one refresh chain`() = runTest {
        val infoStarted = CompletableDeferred<Unit>()
        val releaseInfo = CompletableDeferred<Unit>()
        var infoCalls = 0
        val h = harness(
            initialCookies = listOf(
                StoredCookie(name = "bili_jct", value = "csrf-fixture", domain = "bilibili.com"),
                StoredCookie(name = "refresh_csrf", value = "rcsrf-cookie", domain = "bilibili.com"),
            ),
        ) { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.COOKIE_INFO -> {
                    infoCalls += 1
                    infoStarted.complete(Unit)
                    releaseInfo.await()
                    json("""{"code":0,"data":{"refresh":true,"timestamp":1700001111,"refresh_csrf":"rcsrf","refresh_token":"rtoken"}}""")
                }
                ProtocolConfig.Paths.COOKIE_REFRESH ->
                    json("""{"code":0,"data":{"refresh":true,"timestamp":1700002222,"refresh_csrf":"rcsrf2","refresh_token":"rtoken2"}}""")
                ProtocolConfig.Paths.COOKIE_CONFIRM ->
                    json("""{"code":0,"data":{"refresh":false}}""")
                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val jobs = List(3) { async { h.api.cookieRefresh() } }
        infoStarted.await()
        advanceUntilIdle()
        releaseInfo.complete(Unit)
        val results = jobs.awaitAll()

        assertTrue(results.all { it is AppResult.Success<*> }, "results=$results")
        assertEquals(1, infoCalls)
        assertEquals(
            listOf(
                ProtocolConfig.Paths.COOKIE_INFO,
                ProtocolConfig.Paths.COOKIE_REFRESH,
                ProtocolConfig.Paths.COOKIE_CONFIRM,
            ),
            h.requests.map { it.url.encodedPath },
        )
        h.close()
    }

    @Test
    fun `tvQrGenerate posts signed query with app user agent and parses auth code`() = runTest {
        val h = harness { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("passport.bilibili.com", request.url.host)
            assertEquals(ProtocolConfig.Paths.TV_QR_AUTH_CODE, request.url.encodedPath)
            assertEquals("dfca71928277209b", request.url.parameters["appkey"])
            assertEquals("0", request.url.parameters["local_id"])
            assertEquals("android", request.url.parameters["platform"])
            assertEquals("android_hd", request.url.parameters["mobi_app"])
            assertEquals(nowSec.toString(), request.url.parameters["ts"])
            assertEquals("2363e835ed6692c875d988579ef7b24e", request.url.parameters["sign"])
            assertEquals(ProtocolConfig.APP_USER_AGENT, request.headers[HttpHeaders.UserAgent])
            assertNull(request.headers["Origin"])
            assertEquals("", request.body.toByteArray().decodeToString())
            json("""{"code":0,"message":"0","data":{"url":"https://passport.bilibili.com/h5-app/passport/login/scan?auth_code=tv-auth","auth_code":"tv-auth"}}""")
        }

        val generated = assertIs<AppResult.Success<QrGenerate>>(h.api.tvQrGenerate()).value
        assertEquals("tv-auth", generated.qrcodeKey)
        assertTrue(generated.url.contains("auth_code=tv-auth"))
        h.close()
    }

    @Test
    fun `tvQrPoll maps root status codes and persists all cookies with tokens on success`() = runTest {
        val bodies = listOf(
            """{"code":86039,"message":"待确认"}""",
            """{"code":86090,"message":"已扫码未确认"}""",
            """{"code":86038,"message":"二维码已失效"}""",
            """{"code":0,"message":"0","data":{"token_info":{"access_token":"tv-access","refresh_token":"tv-refresh"},"cookie_info":{"cookies":[{"name":"SESSDATA","value":"sess","domain":"bilibili.com","path":"/","expires":1800000000},{"name":"bili_jct","value":"jct"},{"name":"DedeUserID","value":"1001"},{"name":"sid","value":"sid-value"}]}}}""",
        )
        var index = 0
        val h = harness { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals(ProtocolConfig.Paths.TV_QR_POLL, request.url.encodedPath)
            assertEquals("dfca71928277209b", request.url.parameters["appkey"])
            assertEquals("auth-code", request.url.parameters["auth_code"])
            assertEquals("0", request.url.parameters["local_id"])
            assertEquals(nowSec.toString(), request.url.parameters["ts"])
            assertEquals("1a3ab475a5d1cebda4a6b1872edc204c", request.url.parameters["sign"])
            assertEquals(ProtocolConfig.APP_USER_AGENT, request.headers[HttpHeaders.UserAgent])
            json(bodies[index++])
        }

        val waiting = assertIs<AppResult.Success<QrPoll>>(h.api.tvQrPoll("auth-code")).value
        assertEquals(QrPollStatus.NotScanned, waiting.status)
        assertEquals(86039, waiting.code)
        assertEquals(QrPollStatus.Scanned, assertIs<AppResult.Success<QrPoll>>(h.api.tvQrPoll("auth-code")).value.status)
        assertEquals(QrPollStatus.Expired, assertIs<AppResult.Success<QrPoll>>(h.api.tvQrPoll("auth-code")).value.status)

        val success = assertIs<AppResult.Success<QrPoll>>(h.api.tvQrPoll("auth-code")).value
        assertEquals(QrPollStatus.Success, success.status)
        assertEquals("tv-access", success.accessToken)
        assertEquals("tv-refresh", success.refreshToken)
        assertEquals("sess", h.jar.cookieValue("SESSDATA"))
        assertEquals("jct", h.jar.cookieValue("bili_jct"))
        assertEquals("1001", h.jar.cookieValue("DedeUserID"))
        assertEquals("sid-value", h.jar.cookieValue("sid"))
        h.close()
    }

    @Test
    fun `appPasswordLogin signs form with empty captcha and persists login cookies`() = runTest {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keyPair.public.encoded) +
            "\n-----END PUBLIC KEY-----\n"
        val hash = "0123456789abcdef0123456789abcdef"
        var capturedForm: Map<String, String>? = null
        val h = harness { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("passport.bilibili.com", request.url.host)
            assertEquals(ProtocolConfig.Paths.APP_PASSWORD_LOGIN, request.url.encodedPath)
            assertEquals(ProtocolConfig.ANDROID_APP_USER_AGENT, request.headers[HttpHeaders.UserAgent])
            assertNull(request.headers["Origin"])
            capturedForm = formParams(request.body.toByteArray().decodeToString())
            json(
                """{"code":0,"message":"0","data":{"status":0,"token_info":{"access_token":"pw-access","refresh_token":"pw-refresh"},"cookie_info":{"cookies":[{"name":"SESSDATA","value":"sess"},{"name":"bili_jct","value":"jct"}]}}}""",
            )
        }

        val login = assertIs<AppResult.Success<LoginResult>>(
            h.api.appPasswordLogin(
                username = "user@example.com",
                password = "p a+中",
                passwordKey = PasswordKey(hash = hash, key = pem),
            ),
        ).value
        assertTrue(login.isSuccess)
        assertEquals("pw-access", login.accessToken)
        assertEquals("pw-refresh", login.refreshToken)
        assertEquals("sess", h.jar.cookieValue("SESSDATA"))
        assertEquals("jct", h.jar.cookieValue("bili_jct"))

        val form = assertNotNull(capturedForm)
        assertEquals("user@example.com", form["username"])
        assertEquals("appkey", form["actionKey"])
        assertEquals("783bbb7264451d82", form["appkey"])
        assertEquals("6270200", form["build"])
        assertEquals("", form["captcha"])
        assertEquals("", form["challenge"])
        assertEquals("bili", form["channel"])
        assertEquals("phone", form["device"])
        assertEquals("android", form["mobi_app"])
        assertEquals("ALL", form["permission"])
        assertEquals("android", form["platform"])
        assertEquals("", form["seccode"])
        assertEquals("1", form["subid"])
        assertEquals("", form["validate"])
        assertEquals(nowSec.toString(), form["ts"])
        val expectedSign = AppSign.sign(
            params = form,
            appKey = AppSign.APP_KEY_ANDROID,
            appSec = AppSign.APP_SEC_ANDROID,
            ts = nowSec,
        ).getValue("sign")
        assertEquals(expectedSign, form["sign"])

        val cipher = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, keyPair.private)
        val decrypted = String(cipher.doFinal(Base64.getDecoder().decode(form.getValue("password"))), Charsets.UTF_8)
        assertEquals(hash + "p a+中", decrypted)
        h.close()
    }

    @Test
    fun `appPasswordLogin returns risk challenge data without cookies`() = runTest {
        val riskUrl = "https://passport.bilibili.com/h5-app/passport/risk/verify?tmp_token=t&request_id=r&source=risk"
        val h = harness { request ->
            assertEquals(ProtocolConfig.Paths.APP_PASSWORD_LOGIN, request.url.encodedPath)
            json(
                """{"code":0,"message":"0","data":{"status":2,"message":"本次登录环境存在风险, 需使用手机号进行验证或绑定","url":"$riskUrl","token_info":null}}""",
            )
        }

        val login = assertIs<AppResult.Success<LoginResult>>(
            h.api.appPasswordLogin(
                username = "user",
                password = "pw",
                passwordKey = PasswordKey(hash = "h", key = PasswordCryptoTestSupport.pem()),
            ),
        ).value
        assertEquals(2, login.status)
        assertTrue(login.requiresRiskChallenge)
        assertEquals(riskUrl, login.url)
        assertNull(h.jar.cookieValue("SESSDATA"))
        assertNull(h.jar.cookieValue("bili_jct"))
        h.close()
    }

    @Test
    fun `appAccessToken signs buvid and code then persists tokens and cookies`() = runTest {
        var capturedForm: Map<String, String>? = null
        val h = harness(
            initialCookies = listOf(
                StoredCookie(name = "buvid3", value = "buvid-fixture", domain = "bilibili.com", path = "/"),
            ),
        ) { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals(ProtocolConfig.Paths.APP_ACCESS_TOKEN, request.url.encodedPath)
            assertEquals(ProtocolConfig.ANDROID_APP_USER_AGENT, request.headers[HttpHeaders.UserAgent])
            capturedForm = formParams(request.body.toByteArray().decodeToString())
            json(
                """{"code":0,"message":"0","data":{"status":0,"token_info":{"access_token":"risk-access","refresh_token":"risk-refresh"},"cookie_info":{"cookies":[{"name":"SESSDATA","value":"sess-risk"},{"name":"DedeUserID","value":"1001"}]}}}""",
            )
        }

        val login = assertIs<AppResult.Success<LoginResult>>(h.api.appAccessToken("exchange-code")).value
        assertTrue(login.isSuccess)
        assertEquals("risk-access", login.accessToken)
        assertEquals("risk-refresh", login.refreshToken)
        assertEquals("sess-risk", h.jar.cookieValue("SESSDATA"))

        val form = assertNotNull(capturedForm)
        assertEquals("exchange-code", form["code"])
        assertEquals("authorization_code", form["grant_type"])
        assertEquals("buvid-fixture", form["buvid"])
        assertEquals("android", form["mobi_app"])
        assertEquals("android", form["platform"])
        assertEquals("0", form["local_id"])
        assertEquals("0", form["disable_rcmd"])
        assertEquals("6270200", form["build"])
        assertEquals("783bbb7264451d82", form["appkey"])
        assertEquals(nowSec.toString(), form["ts"])
        assertEquals(
            AppSign.sign(form, AppSign.APP_KEY_ANDROID, AppSign.APP_SEC_ANDROID, nowSec).getValue("sign"),
            form["sign"],
        )
        h.close()
    }

    @Test
    fun `geetestClientConfig requests gettype with gt challenge and referer`() = runTest {
        val h = harness { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("api.geetest.com", request.url.host)
            assertEquals("/gettype.php", request.url.encodedPath)
            assertEquals("gt-fixture", request.url.parameters["gt"])
            assertEquals("challenge-fixture", request.url.parameters["challenge"])
            assertEquals(ProtocolConfig.DEFAULT_REFERER, request.headers["Referer"])
            respond(
                content = """({"status":"success","data":{"type":"fullpage","fullpage":"/static/js/fullpage.9.2.0-guwyxh.js"}})""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
            )
        }

        val config = assertIs<AppResult.Success<GeetestClientConfig>>(
            h.api.geetestClientConfig("gt-fixture", "challenge-fixture"),
        ).value
        val json = BiliJson.parseToJsonElement(config.configJson) as JsonObject
        assertEquals("gt-fixture", json.string("gt"))
        assertEquals("challenge-fixture", json.string("challenge"))
        assertEquals("/static/js/fullpage.9.2.0-guwyxh.js", json.string("fullpage"))
        assertEquals("true", json["https"].toString())
        assertEquals("https://", json.string("protocol"))
        assertEquals(1, h.requests.size)
        h.close()
    }

    @Test
    fun `geetestClientConfig maps error status to parse without leaking body`() = runTest {
        val h = harness {
            respond(
                content = """({"status":"raw-status-secret","data":{"fullpage":"/static/js/fullpage.0.0.0.js"}})""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
            )
        }

        val failure = assertIs<AppResult.Failure>(h.api.geetestClientConfig("gt", "challenge"))
        val error = assertIs<AppError.Parse>(failure.error)
        assertEquals("极验配置无效", error.cause)
        assertFalse(error.cause.contains("raw-status-secret"))
        h.close()
    }

    @Test
    fun `geetestClientConfig maps malformed json to parse without leaking body`() = runTest {
        val h = harness {
            respond(
                content = "(raw-malformed-secret)",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
            )
        }

        val failure = assertIs<AppResult.Failure>(h.api.geetestClientConfig("gt", "challenge"))
        val error = assertIs<AppError.Parse>(failure.error)
        assertFalse(error.cause.contains("raw-malformed-secret"))
        h.close()
    }

    @Test
    fun `geetestClientConfig maps http failure to stable error without raw snippet`() = runTest {
        val h = harness {
            respond(
                content = """{"error":"raw-http-secret"}""",
                status = HttpStatusCode.InternalServerError,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val failure = assertIs<AppResult.Failure>(h.api.geetestClientConfig("gt", "challenge"))
        val error = assertIs<AppError.Api>(failure.error)
        assertEquals(500, error.code)
        assertEquals("极验配置请求失败", error.message)
        assertFalse(error.message.contains("raw-http-secret"))
        h.close()
    }

    @Test
    fun `geetestClientConfig rejects body larger than 64 kib`() = runTest {
        val oversized = "(" + "a".repeat(70_000) + ")"
        val h = harness {
            respond(
                content = oversized,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/javascript"),
            )
        }

        val failure = assertIs<AppResult.Failure>(h.api.geetestClientConfig("gt", "challenge"))
        val error = assertIs<AppError.Parse>(failure.error)
        assertEquals("极验配置响应过大", error.cause)
        h.close()
    }
}


/** 测试内共享的 RSA 公钥 PEM 生成器（不包含任何真实密钥）。 */
internal object PasswordCryptoTestSupport {
    private val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    fun pem(): String = "-----BEGIN PUBLIC KEY-----\n" +
        Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keyPair.public.encoded) +
        "\n-----END PUBLIC KEY-----\n"
}
