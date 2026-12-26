package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.model.Comment
import app.bilume.core.model.CommentKind
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.io.Closeable
import java.net.URLDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BiliWriteApiTest {

    private class Harness(
        cookies: List<StoredCookie>,
        val authErrors: MutableList<AppError>,
    ) : Closeable {
        val server = MockWebServer()
        private val jar: BiliCookieJar
        private val client: ApiClient
        val api: KtorBiliWriteApi
        var nowSeconds: Long = 1_702_204_169L

        fun advanceEpoch() {
            jar.authGuard.advance()
        }

        init {
            server.start()
            jar = BiliCookieJar(
                store = InMemoryCookieStore(cookies),
                nowMs = { 1_702_204_169_000L },
                allowedDomain = "localhost",
            )
            val httpClient = ApiClientFactory.createHttpClient(cookieJar = jar)
            client = ApiClient(
                httpClient = httpClient,
                retryPolicy = RetryPolicy(),
                sleeper = {},
                jitter = { 0L },
                clockMs = { 1_702_204_169_000L },
            )
            api = KtorBiliWriteApi(
                apiClient = client,
                cookieJar = jar,
                dispatcherProvider = DefaultDispatcherProvider(),
                baseUrl = server.url("/").toString().trimEnd('/'),
                onAuthRequired = { error, _ -> authErrors += error },
                clockSeconds = { nowSeconds },
            )
        }

        override fun close() {
            client.close()
            server.shutdown()
        }
    }

    private fun cookie(name: String, value: String) = StoredCookie(
        name = name,
        value = value,
        domain = "localhost",
        path = "/",
        hostOnly = true,
    )

    private fun loggedInCookies(csrf: String = "csrf-token") = listOf(
        cookie("bili_jct", csrf),
        cookie("DedeUserID", "42"),
    )

    private fun withApi(
        cookies: List<StoredCookie> = loggedInCookies(),
        block: suspend (Harness) -> Unit,
    ) = runTest {
        val authErrors = mutableListOf<AppError>()
        val harness = Harness(cookies, authErrors)
        try {
            block(harness)
        } finally {
            harness.close()
        }
    }

    private fun formOf(request: RecordedRequest): Map<String, String> =
        request.body.readUtf8().split('&').filter { it.isNotEmpty() }.associate { part ->
            val index = part.indexOf('=')
            val rawKey = if (index >= 0) part.substring(0, index) else part
            val rawValue = if (index >= 0) part.substring(index + 1) else ""
            URLDecoder.decode(rawKey, Charsets.UTF_8.name()) to
                URLDecoder.decode(rawValue, Charsets.UTF_8.name())
        }

    private fun take(harness: Harness): RecordedRequest =
        assertNotNull(harness.server.takeRequest(2, TimeUnit.SECONDS))

    @Test
    fun `like posts csrf and toggled like flag`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))

        val result = h.api.like(aid = 123L, liked = true)

        assertEquals(AppResult.Success(Unit), result)
        val request = take(h)
        assertEquals("POST", request.method)
        assertEquals("/x/web-interface/archive/like", request.path)
        val form = formOf(request)
        assertEquals("123", form["aid"])
        assertEquals("1", form["like"])
        assertEquals("csrf-token", form["csrf"])
        assertTrue(request.getHeader("Cookie").orEmpty().contains("bili_jct=csrf-token"))
        assertTrue(request.getHeader("Referer").orEmpty().startsWith("https://www.bilibili.com"))

        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))
        assertEquals(AppResult.Success(Unit), h.api.like(aid = 123L, liked = false))
        assertEquals("2", formOf(take(h))["like"])
    }

    @Test
    fun `coin posts multiply select_like and csrf`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))

        val result = h.api.coin(aid = 456L, count = 2, selectLike = true)

        assertEquals(AppResult.Success(Unit), result)
        val request = take(h)
        assertEquals("POST", request.method)
        assertEquals("/x/web-interface/coin/add", request.path)
        val form = formOf(request)
        assertEquals("456", form["aid"])
        assertEquals("2", form["multiply"])
        assertEquals("1", form["select_like"])
        assertEquals("csrf-token", form["csrf"])
    }

    @Test
    fun `favorite uses given folder for add and remove`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))
        assertEquals(AppResult.Success(Unit), h.api.favorite(aid = 789L, favorite = true, folderId = 55L))
        var request = take(h)
        assertEquals("/x/v3/fav/resource/deal", request.path)
        var form = formOf(request)
        assertEquals("789", form["rid"])
        assertEquals("2", form["type"])
        assertEquals("55", form["add_media_ids"])
        assertEquals("csrf-token", form["csrf"])

        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))
        assertEquals(AppResult.Success(Unit), h.api.favorite(aid = 789L, favorite = false, folderId = 55L))
        request = take(h)
        assertEquals("/x/v3/fav/resource/deal", request.path)
        form = formOf(request)
        assertEquals("55", form["del_media_ids"])
        assertEquals(null, form["add_media_ids"])
    }

    @Test
    fun `favorite without folder resolves default folder from created list`() = withApi { h ->
        h.server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(
                "{\"code\":0,\"data\":{\"list\":[{\"id\":10,\"fid\":10,\"attr\":0,\"title\":\"普通\"},{\"id\":20,\"fid\":20,\"attr\":1,\"title\":\"默认\"}]}}",
            ),
        )
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))

        val result = h.api.favorite(aid = 789L, favorite = true, folderId = null)

        assertEquals(AppResult.Success(Unit), result)
        val folderRequest = take(h)
        assertEquals("GET", folderRequest.method)
        assertEquals("/x/v3/fav/folder/created/list-all?up_mid=42", folderRequest.path)
        val deal = take(h)
        assertEquals("/x/v3/fav/resource/deal", deal.path)
        val form = formOf(deal)
        assertEquals("20", form["add_media_ids"])
        assertEquals("789", form["rid"])

        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))

        assertEquals(AppResult.Success(Unit), h.api.favorite(aid = 789L, favorite = false, folderId = null))

        val removeDeal = take(h)
        assertEquals("/x/v3/fav/resource/deal", removeDeal.path)
        val removeForm = formOf(removeDeal)
        assertEquals("20", removeForm["del_media_ids"])
        assertEquals(null, removeForm["add_media_ids"])
    }

    @Test
    fun `relation modify posts follow and unfollow actions`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))
        assertEquals(AppResult.Success(Unit), h.api.modifyRelation(mid = 99L, follow = true))
        var request = take(h)
        assertEquals("/x/relation/modify", request.path)
        var form = formOf(request)
        assertEquals("99", form["fid"])
        assertEquals("1", form["act"])
        assertEquals("11", form["re_src"])
        assertEquals("csrf-token", form["csrf"])

        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))
        assertEquals(AppResult.Success(Unit), h.api.modifyRelation(mid = 99L, follow = false))
        request = take(h)
        form = formOf(request)
        assertEquals("2", form["act"])
    }

    @Test
    fun `share posts aid and csrf`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))

        assertEquals(AppResult.Success(Unit), h.api.share(aid = 321L))

        val request = take(h)
        assertEquals("/x/web-interface/share/add", request.path)
        val form = formOf(request)
        assertEquals("321", form["aid"])
        assertEquals("csrf-token", form["csrf"])
    }

    @Test
    fun `add comment posts fields and parses created reply`() = withApi { h ->
        h.server.enqueue(
            MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(
                "{\"code\":0,\"data\":{\"rpid\":999,\"reply\":{\"rpid\":999,\"oid\":100,\"root\":0,\"parent\":0,\"ctime\":1700," +
                    "\"content\":{\"message\":\"hello\"},\"member\":{\"mid\":42,\"uname\":\"tester\",\"face\":\"\"}}}}",
            ),
        )

        val result = h.api.addComment(oid = 100L, rootId = 0L, parentId = 0L, message = "hello")

        val comment = assertIs<AppResult.Success<Comment>>(result).value
        assertEquals(999L, comment.rpid)
        assertEquals("hello", comment.content)
        assertEquals(CommentKind.Text, comment.kind)
        val request = take(h)
        assertEquals("/x/v2/reply/add", request.path)
        val form = formOf(request)
        assertEquals("1", form["type"])
        assertEquals("100", form["oid"])
        assertEquals("hello", form["message"])
        assertEquals("csrf-token", form["csrf"])
        assertEquals(null, form["root"])
        assertEquals(null, form["parent"])
    }

    @Test
    fun `add reply includes root and parent and falls back to rpid`() = withApi { h ->
        h.server.enqueue(
            MockResponse().setResponseCode(200).setBody("{\"code\":0,\"data\":{\"rpid\":1001,\"rpid_str\":\"1001\"}}"),
        )

        val result = h.api.addComment(oid = 100L, rootId = 10L, parentId = 11L, message = "回复")

        val comment = assertIs<AppResult.Success<Comment>>(result).value
        assertEquals(1001L, comment.rpid)
        assertEquals("回复", comment.content)
        assertEquals(10L, comment.rootId)
        assertEquals(11L, comment.parentId)
        val form = formOf(take(h))
        assertEquals("10", form["root"])
        assertEquals("11", form["parent"])
    }

    @Test
    fun `comment like cancel dislike and cancel dislike map to reply endpoints`() = withApi { h ->
        repeat(4) {
            h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))
        }

        assertEquals(AppResult.Success(Unit), h.api.likeComment(oid = 100L, rpid = 999L, liked = true))
        var request = take(h)
        assertEquals("/x/v2/reply/action", request.path)
        var form = formOf(request)
        assertEquals("1", form["type"])
        assertEquals("100", form["oid"])
        assertEquals("999", form["rpid"])
        assertEquals("1", form["action"])
        assertEquals("csrf-token", form["csrf"])

        assertEquals(AppResult.Success(Unit), h.api.likeComment(oid = 100L, rpid = 999L, liked = false))
        request = take(h)
        assertEquals("/x/v2/reply/action", request.path)
        assertEquals("0", formOf(request)["action"])

        assertEquals(AppResult.Success(Unit), h.api.dislikeComment(oid = 100L, rpid = 999L, disliked = true))
        request = take(h)
        assertEquals("/x/v2/reply/hate", request.path)
        form = formOf(request)
        assertEquals("1", form["type"])
        assertEquals("100", form["oid"])
        assertEquals("999", form["rpid"])
        assertEquals("1", form["action"])
        assertEquals("csrf-token", form["csrf"])

        assertEquals(AppResult.Success(Unit), h.api.dislikeComment(oid = 100L, rpid = 999L, disliked = false))
        request = take(h)
        assertEquals("/x/v2/reply/hate", request.path)
        assertEquals("0", formOf(request)["action"])
    }

    @Test
    fun `comment actions accept explicit comment type`() = withApi { h ->
        repeat(3) {
            h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))
        }

        assertEquals(
            AppResult.Success(Unit),
            h.api.likeComment(oid = 555L, rpid = 7L, liked = true, type = 17),
        )
        var form = formOf(take(h))
        assertEquals("17", form["type"])
        assertEquals("555", form["oid"])
        assertEquals("7", form["rpid"])
        assertEquals("1", form["action"])

        assertEquals(
            AppResult.Success(Unit),
            h.api.dislikeComment(oid = 555L, rpid = 7L, disliked = true, type = 17),
        )
        form = formOf(take(h))
        assertEquals("17", form["type"])
        assertEquals("1", form["action"])

        assertEquals(
            AppResult.Success(Unit),
            h.api.likeComment(oid = 555L, rpid = 7L, liked = false, type = 17),
        )
        assertEquals("0", formOf(take(h))["action"])
    }

    @Test
    fun `dynamic like posts json body with csrf and cancel value`() = withApi { h ->
        repeat(2) {
            h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))
        }

        assertEquals(AppResult.Success(Unit), h.api.likeDynamic(dynamicId = "9001", liked = true))
        var request = take(h)
        assertEquals("/x/dynamic/feed/dyn/thumb", request.requestUrl?.encodedPath)
        assertTrue(request.path!!.contains("csrf=csrf-token"))
        val body = request.body.readUtf8()
        assertTrue(body.contains("\"dyn_id_str\":\"9001\""))
        assertTrue(body.contains("\"up\":1"))

        assertEquals(AppResult.Success(Unit), h.api.likeDynamic(dynamicId = "9001", liked = false))
        request = take(h)
        assertTrue(request.body.readUtf8().contains("\"up\":2"))
    }

    @Test
    fun `favorite caches default folder until ttl expires`() = withApi { h ->
        val folders = "{\"code\":0,\"data\":{\"list\":[{\"id\":20,\"attr\":1}]}}"
        h.server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(folders))
        repeat(2) {
            h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))
        }

        assertEquals(AppResult.Success(Unit), h.api.favorite(aid = 789L, favorite = true, folderId = null))
        assertEquals("GET", take(h).method)
        assertEquals("20", formOf(take(h))["add_media_ids"])

        assertEquals(AppResult.Success(Unit), h.api.favorite(aid = 789L, favorite = false, folderId = null))
        val cachedDeal = take(h)
        assertEquals("/x/v3/fav/resource/deal", cachedDeal.path)
        assertEquals("20", formOf(cachedDeal)["del_media_ids"])
        assertEquals(3, h.server.requestCount)

        h.nowSeconds += 301L
        h.server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody(folders))
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":0,\"message\":\"0\"}"))

        assertEquals(AppResult.Success(Unit), h.api.favorite(aid = 789L, favorite = true, folderId = null))
        assertEquals("GET", take(h).method)
        assertEquals("20", formOf(take(h))["add_media_ids"])
    }

    @Test
    fun `missing csrf fails unauthorized without sending request`() = withApi(cookies = listOf(cookie("DedeUserID", "42"))) { h ->
        val result = h.api.like(aid = 1L, liked = true)

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
        assertEquals(-101, error.code)
        assertEquals(ApiErrorKind.Unauthorized, error.kind)
        assertEquals(1, h.authErrors.size)
        assertEquals(0, h.server.requestCount)
    }

    @Test
    fun `business unauthorized triggers auth callback`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":-101,\"message\":\"账号未登录\"}"))

        val result = h.api.coin(aid = 1L, count = 1)

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
        assertEquals(-101, error.code)
        assertEquals(ApiErrorKind.Unauthorized, error.kind)
        assertEquals(1, h.authErrors.size)
    }

    @Test
    fun `stale unauthorized response after epoch advance does not notify`() = withApi { h ->
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        h.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                return MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"code":-101,"message":"账号未登录"}""")
            }
        }

        val job = coroutineScope {
            val request = async(start = CoroutineStart.UNDISPATCHED) { h.api.coin(aid = 1L, count = 1) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            h.advanceEpoch()
            release.countDown()
            request.await()
        }

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(job).error)
        assertEquals(-101, error.code)
        assertTrue(h.authErrors.isEmpty(), "stale callback should be suppressed: ${h.authErrors}")
    }

    @Test
    fun `business risk control code maps to risk control`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("{\"code\":-352,\"message\":\"风控校验失败\"}"))

        val result = h.api.modifyRelation(mid = 5L, follow = true)

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
        assertEquals(-352, error.code)
        assertEquals(ApiErrorKind.RiskControl, error.kind)
    }

    @Test
    fun `http 412 maps to risk control`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(412).setBody("blocked"))

        val result = h.api.like(aid = 1L, liked = true)

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
        assertEquals(412, error.code)
        assertEquals(ApiErrorKind.RiskControl, error.kind)
    }

    @Test
    fun `http 429 maps to rate limited`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(429).setBody("too many"))

        val result = h.api.share(aid = 1L)

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
        assertEquals(429, error.code)
        assertEquals(ApiErrorKind.RateLimited, error.kind)
    }

    @Test
    fun `invalid json maps to parse error`() = withApi { h ->
        h.server.enqueue(MockResponse().setResponseCode(200).setBody("not json"))

        val result = h.api.like(aid = 1L, liked = true)

        assertIs<AppError.Parse>(assertIs<AppResult.Failure>(result).error)
    }
}
