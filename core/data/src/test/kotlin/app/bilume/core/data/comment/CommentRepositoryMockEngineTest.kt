package app.bilume.core.data.comment

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.network.ApiClient
import app.bilume.core.network.ApiClientFactory
import app.bilume.core.network.BiliCookieJar
import app.bilume.core.network.InMemoryCookieStore
import app.bilume.core.network.KtorBiliApi
import app.bilume.core.network.KtorBiliWriteApi
import app.bilume.core.network.RetryPolicy
import app.bilume.core.network.StoredCookie
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 真实 Ktor + MockEngine 管线下的评论仓库测试：游标回复分页、点踩/取消互斥与失败回滚、在途保护。
 */
class CommentRepositoryMockEngineTest {

    private val realDispatchers = object : DispatcherProvider {
        override val io = Dispatchers.Default
        override val default = Dispatchers.Default
    }

    private class Harness(
        val dispatchers: DispatcherProvider,
        val handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ) {
        val jar: BiliCookieJar
        private val apiClient: ApiClient
        val repository: CommentRepository

        init {
            val cookies = listOf(
                StoredCookie(
                    name = "bili_jct",
                    value = "csrf-token",
                    domain = "bili.invalid",
                    path = "/",
                    hostOnly = true,
                ),
            )
            jar = BiliCookieJar(
                store = InMemoryCookieStore(cookies),
                nowMs = { 1_702_204_169_000L },
                allowedDomain = "bili.invalid",
            )
            val engine = MockEngine { request -> handler(request) }
            val httpClient = ApiClientFactory.createHttpClient(cookieJar = jar, engine = engine)
            apiClient = ApiClient(
                httpClient = httpClient,
                retryPolicy = RetryPolicy(),
                sleeper = {},
                jitter = { 0L },
                clockMs = { 1_702_204_169_000L },
            )
            val api = KtorBiliApi(
                apiClient = apiClient,
                cookieJar = jar,
                dispatcherProvider = dispatchers,
                clockSeconds = { 1_702_204_169L },
                clockMillis = { 1_702_204_169_000L },
            )
            val write = KtorBiliWriteApi(
                apiClient = apiClient,
                cookieJar = jar,
                dispatcherProvider = dispatchers,
                baseUrl = "https://api.bili.invalid",
                onAuthRequired = { _, _ -> },
                clockSeconds = { 1_702_204_169L },
            )
            repository = CommentRepository(
                api = api,
                writeApi = BiliCommentWriteApi(write),
                dispatcherProvider = dispatchers,
                clockSec = { 1_702_204_169L },
            )
        }

        fun close() {
            apiClient.close()
        }
    }

    private fun MockRequestHandleScope.json(body: String) = respond(
        content = body,
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )

    private suspend fun formBody(request: HttpRequestData): Map<String, String> {
        val text = request.body.toByteArray().decodeToString()
        return text.split('&').filter { it.isNotEmpty() }.associate { part ->
            val index = part.indexOf('=')
            val rawKey = if (index >= 0) part.substring(0, index) else part
            val rawValue = if (index >= 0) part.substring(index + 1) else ""
            URLDecoder.decode(rawKey, Charsets.UTF_8.name()) to URLDecoder.decode(rawValue, Charsets.UTF_8.name())
        }
    }

    private fun replyJson(rpid: Long, content: String, root: Long = 500L) =
        """{"rpid":$rpid,"root":$root,"parent":$root,"member":{"mid":77,"uname":"回复者"},"content":{"message":"$content"},"like":2,"ctime":1700000200}"""

    private fun replyPageJson(replies: List<String>, num: Int, size: Int, count: Int) =
        """{"code":0,"data":{"replies":[${replies.joinToString(",")}],"page":{"num":$num,"size":$size,"count":$count}}}"""

    @Test
    fun `replies pager loads cursor pages and reports server total`() = runBlocking {
        val requestedPages = ArrayList<String>()
        val harness = Harness(realDispatchers) { request ->
            assertEquals("/x/v2/reply/reply", request.url.encodedPath)
            requestedPages += request.url.parameters["pn"].orEmpty()
            assertEquals("17", request.url.parameters["type"])
            assertEquals("500", request.url.parameters["root"])
            assertEquals("1", request.url.parameters["sort"])
            val pn = request.url.parameters["pn"]?.toInt() ?: 1
            if (pn == 1) {
                json(replyPageJson(listOf(replyJson(601, "第一页一"), replyJson(602, "第一页二")), num = 1, size = 20, count = 25))
            } else {
                json(replyPageJson(listOf(replyJson(603, "第二页")), num = 2, size = 20, count = 25))
            }
        }
        try {
            val pager = harness.repository.createRepliesPager(
                scope = this,
                root = 500L,
                oid = 9001L,
                type = 17,
            )
            assertEquals(0, pager.total.value)
            pager.refresh()
            val firstPage = withTimeout(5_000) { pager.state.first { it.initialized && !it.refreshing } }
            assertEquals("state=$firstPage", 25, pager.total.value)
            assertEquals(listOf(601L, 602L), firstPage.items.map { it.rpid })
            assertFalse(firstPage.end)

            pager.loadMore()
            val secondPage = withTimeout(5_000) { pager.state.first { it.end } }
            assertEquals(listOf(601L, 602L, 603L), secondPage.items.map { it.rpid })
            assertEquals(25, pager.total.value)
            assertTrue(pager.state.value.end)
            assertEquals(listOf("1", "2"), requestedPages)
        } finally {
            harness.close()
        }
    }

    @Test
    fun `dislike cancels like first and failure rolls back interaction`() = runBlocking {
        val calls = ArrayList<String>()
        val failedAction = AtomicInteger(-1)
        val harness = Harness(realDispatchers) { request ->
            val form = formBody(request)
            val path = request.url.encodedPath
            calls += "${path.substringAfterLast('/')}:${form["action"]}"
            if (form["action"] == failedAction.get().toString() && path == "/x/v2/reply/hate") {
                json("""{"code":-1,"message":"操作失败"}""")
            } else {
                json("""{"code":0,"message":"0"}""")
            }
        }
        try {
            val repository = harness.repository
            // 已赞状态下点踩：先取消赞（action=0），再点踩（action=1）。
            val disliking = repository.toggleDislike(
                oid = 9001L,
                rpid = 601L,
                currentLiked = true,
                currentLikeCount = 5,
                currentDisliked = false,
                type = 17,
            )
            assertTrue(disliking is AppResult.Success)
            val first = (disliking as AppResult.Success).value
            assertTrue(first.disliked)
            assertFalse(first.liked)
            assertEquals(4, first.likeCount)
            assertEquals(listOf("action:0", "hate:1"), calls)
            val comment = app.bilume.core.model.Comment(rpid = 601L, oid = 9001L, likeCount = 5, liked = true)
            val effective = repository.effectiveComment(comment)
            assertTrue(effective.disliked)
            assertFalse(effective.liked)
            assertEquals(4, effective.likeCount)

            // 再点一次取消点踩（action=0）。
            calls.clear()
            val cancelled = repository.toggleDislike(
                oid = 9001L,
                rpid = 601L,
                currentLiked = false,
                currentLikeCount = 4,
                currentDisliked = true,
                type = 17,
            )
            assertTrue(cancelled is AppResult.Success)
            assertFalse((cancelled as AppResult.Success).value.disliked)
            assertEquals(listOf("hate:0"), calls)
            assertEquals(4, cancelled.value.likeCount)

            // 点踩失败：恢复点踩前状态（未赞未踩）。
            calls.clear()
            failedAction.set(1)
            val failed = repository.toggleDislike(
                oid = 9001L,
                rpid = 601L,
                currentLiked = false,
                currentLikeCount = 4,
                currentDisliked = false,
                type = 17,
            )
            assertTrue(failed is AppResult.Failure)
            val restored = repository.effectiveComment(comment.copy(liked = false, likeCount = 4))
            assertFalse(restored.disliked)
            assertFalse(restored.liked)
            assertEquals(4, restored.likeCount)
            assertEquals(listOf("hate:1"), calls)
        } finally {
            harness.close()
        }
    }

    @Test
    fun `in-flight reaction blocks concurrent opposite toggle`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = ArrayList<String>()
        val harness = Harness(realDispatchers) { request ->
            val form = formBody(request)
            calls += "${request.url.encodedPath.substringAfterLast('/')}:${form["action"]}"
            if (release.isCompleted.not()) {
                started.complete(Unit)
                release.await()
            }
            json("""{"code":0,"message":"0"}""")
        }
        try {
            val repository = harness.repository
            val first = async {
                repository.toggleLike(
                    oid = 9001L,
                    rpid = 602L,
                    currentLiked = false,
                    currentLikeCount = 3,
                    type = 17,
                )
            }
            started.await()
            // 在途期间点踩直接返回当前乐观状态，不发送任何请求。
            val concurrent = repository.toggleDislike(
                oid = 9001L,
                rpid = 602L,
                currentLiked = false,
                currentLikeCount = 3,
                currentDisliked = false,
                type = 17,
            )
            val blocked = (concurrent as AppResult.Success).value
            assertTrue(blocked.liked)
            assertEquals(4, blocked.likeCount)
            assertEquals(listOf("action:1"), calls)

            release.complete(Unit)
            val done = (first.await() as AppResult.Success).value
            assertTrue(done.liked)
            assertEquals(listOf("action:1"), calls)

            // 正向切换：已点踩再点赞会先取消点踩，再点赞。
            calls.clear()
            val switched = repository.toggleLike(
                oid = 9001L,
                rpid = 602L,
                currentLiked = false,
                currentLikeCount = 4,
                type = 17,
            )
            // 当前缓存为已赞（首次成功），再次点赞是取消赞。
            assertTrue(switched is AppResult.Success)
            assertFalse((switched as AppResult.Success).value.liked)
            assertEquals(listOf("action:0"), calls)
        } finally {
            harness.close()
        }
    }
}
