package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class DandanplayEndpointTest {
    private fun withEndpoint(
        client: OkHttpClient = OkHttpClient(),
        block: suspend (MockWebServer, HttpDandanplayEndpoint) -> Unit,
    ) = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val endpoint = HttpDandanplayEndpoint(
                httpClient = client,
                baseUrl = server.url("/").toString(),
                timestampProvider = { FIXED_TIMESTAMP },
            )
            block(server, endpoint)
        } finally {
            server.shutdown()
        }
    }

    private fun jsonResponse(body: String, code: Int = 200) = MockResponse()
        .setResponseCode(code)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    @Test
    fun `sign matches official formula and normalizes path`() {
        assertEquals(
            "JpD/fOHf3XDQAD1rgPStIxpHBAz4MgDEfZVdP40Wuow=",
            DandanplaySigner.sign("app", 1_700_000_000L, "/api/v2/search/episodes", "secret"),
        )
        assertEquals(
            "JpD/fOHf3XDQAD1rgPStIxpHBAz4MgDEfZVdP40Wuow=",
            DandanplaySigner.sign(
                "app",
                1_700_000_000L,
                "https://api.dandanplay.net/API/V2/Search/Episodes?anime=ignored",
                "secret",
            ),
        )
        assertEquals(
            "tKinuqDUDgD9vwrr4dDC/lXWTn2n0D0cN+2BJs4Z9mc=",
            DandanplaySigner.sign("app", 1_700_000_000L, "/api/v2/comment/123450001", "secret"),
        )
        assertEquals("/api/v2/search/episodes", DandanplaySigner.pathForSearch())
        assertEquals("/api/v2/comment/123450001", DandanplaySigner.pathForComments(123450001L))
        assertEquals("/api/v2/search/episodes", DandanplaySigner.normalizePath("api/v2/search/episodes?x=1"))
    }

    @Test
    fun `search sends signed headers and parses anime episodes`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                {
                  "animes": [
                    {
                      "animeTitle": "葬送的芙莉莲",
                      "episodes": [
                        {"episodeId": 123450001, "episodeTitle": "第1话"},
                        {"episodeTitle": "缺少 episodeId"},
                        {"episodeId": 0, "episodeTitle": "无效 ID"}
                      ]
                    },
                    {"animeTitle": "无剧集", "episodes": []},
                    {"episodes": [{"episodeId": 123450002, "episodeTitle": "第2话"}]}
                  ]
                }
                """.trimIndent(),
            ),
        )

        val episodes = assertIsSuccess(
            endpoint.search("葬送的芙莉莲", "第1话", "app", "secret"),
        )

        assertEquals(2, episodes.size)
        assertEquals(
            DandanplayEpisode(
                episodeId = 123450001L,
                animeTitle = "葬送的芙莉莲",
                episodeTitle = "第1话",
            ),
            episodes[0],
        )
        assertEquals(123450002L, episodes[1].episodeId)
        assertEquals("", episodes[1].animeTitle)

        val recorded = assertNotNull(server.takeRequest())
        assertEquals("/api/v2/search/episodes", recorded.requestUrl?.encodedPath)
        assertEquals("葬送的芙莉莲", recorded.requestUrl?.queryParameter("anime"))
        assertEquals("第1话", recorded.requestUrl?.queryParameter("episode"))
        assertEquals("app", recorded.getHeader("X-AppId"))
        assertEquals("1700000000", recorded.getHeader("X-Timestamp"))
        assertEquals(
            "JpD/fOHf3XDQAD1rgPStIxpHBAz4MgDEfZVdP40Wuow=",
            recorded.getHeader("X-Signature"),
        )
    }

    @Test
    fun `search query params do not affect signature and empty response is empty list`() =
        withEndpoint { server, endpoint ->
            server.enqueue(jsonResponse("""{"animes":[]}"""))
            val episodes = assertIsSuccess(endpoint.search("含 ? 与 & 的 名称", "EP 1", "app", "secret"))
            assertTrue(episodes.isEmpty())
            val recorded = assertNotNull(server.takeRequest())
            assertEquals("含 ? 与 & 的 名称", recorded.requestUrl?.queryParameter("anime"))
            assertEquals("EP 1", recorded.requestUrl?.queryParameter("episode"))
            assertEquals("1700000000", recorded.getHeader("X-Timestamp"))
            assertEquals(
                "JpD/fOHf3XDQAD1rgPStIxpHBAz4MgDEfZVdP40Wuow=",
                recorded.getHeader("X-Signature"),
            )
        }

    @Test
    fun `comments signs comment path and parses p and m with missing fields tolerated`() =
        withEndpoint { server, endpoint ->
            server.enqueue(
                jsonResponse(
                    """
                    {
                      "comments": [
                        {"cid": 101, "p": "12.5,1,16777215,user1,1700000000,0,abc", "m": "前方高能"},
                        {"cid": 102, "p": "3,4,255,0", "m": "底部白字"},
                        {"cid": 103, "p": "4.25,5,16711680", "m": "顶部红字"},
                        {"cid": 0, "p": "5,2", "m": "缺 cid 缺 color"},
                        {"cid": 104, "p": "bad,1,0", "m": "非法时间"},
                        {"cid": 105, "p": "6,1,0", "m": "   "},
                        {"cid": 106, "m": "缺 p"}
                      ]
                    }
                    """.trimIndent(),
                ),
            )

            val comments = assertIsSuccess(endpoint.comments(123450001L, "app", "secret"))

            assertEquals(4, comments.size)
            assertEquals(DandanplayComment(101L, 12.5, 1, 0xFFFFFF, "前方高能"), comments[0])
            assertEquals(DandanplayComment(102L, 3.0, 4, 0x0000FF, "底部白字"), comments[1])
            assertEquals(DandanplayComment(103L, 4.25, 5, 0xFF0000, "顶部红字"), comments[2])
            assertEquals(DandanplayComment(0L, 5.0, 2, 0xFFFFFF, "缺 cid 缺 color"), comments[3])

            val recorded = assertNotNull(server.takeRequest())
            assertEquals("/api/v2/comment/123450001", recorded.requestUrl?.encodedPath)
            assertEquals("true", recorded.requestUrl?.queryParameter("withRelated"))
            assertEquals("app", recorded.getHeader("X-AppId"))
            assertEquals("1700000000", recorded.getHeader("X-Timestamp"))
            assertEquals(
                "tKinuqDUDgD9vwrr4dDC/lXWTn2n0D0cN+2BJs4Z9mc=",
                recorded.getHeader("X-Signature"),
            )
        }

    @Test
    fun `comments missing array returns empty list`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{}"""))
        assertTrue(assertIsSuccess(endpoint.comments(1L, "app", "secret")).isEmpty())
    }

    @Test
    fun `blank credentials fail without network request`() = withEndpoint { server, endpoint ->
        val blankApp = assertIsFailure(endpoint.search("a", "1", " ", "secret"))
        assertTrue(failureMessage(blankApp).contains("AppId 不能为空"))
        val blankSecret = assertIsFailure(endpoint.comments(1L, "app", " "))
        assertTrue(failureMessage(blankSecret).contains("AppSecret 不能为空"))
        val invalidId = assertIsFailure(endpoint.comments(0L, "app", "secret"))
        assertTrue(failureMessage(invalidId).contains("剧集 ID 无效"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `auth and server failures map to readable errors`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{"message":"unauthorized"}""", code = 401))
        val unauthorized = assertIsFailure(endpoint.search("a", "1", "app", "bad"))
        val authError = assertIs<AppError.Api>((unauthorized as AppResult.Failure).error)
        assertEquals(401, authError.code)
        assertEquals(ApiErrorKind.Unauthorized, authError.kind)
        assertEquals("弹弹play 凭证无效或未获授权", authError.message)

        server.enqueue(jsonResponse("{}", code = 403))
        val forbidden = assertIsFailure(endpoint.comments(2L, "app", "bad"))
        val forbiddenError = assertIs<AppError.Api>((forbidden as AppResult.Failure).error)
        assertEquals(403, forbiddenError.code)
        assertEquals(ApiErrorKind.Forbidden, forbiddenError.kind)
        assertEquals("弹弹play 凭证无效或未获授权", forbiddenError.message)

        server.enqueue(jsonResponse("""{"errorCode":401,"errorMessage":"invalid app"}"""))
        val bodyAuth = assertIsFailure(endpoint.search("a", "1", "app", "bad"))
        assertEquals(
            "弹弹play 凭证无效或未获授权",
            (bodyAuth as AppResult.Failure).error.let { (it as AppError.Api).message },
        )

        server.enqueue(jsonResponse("{}", code = 500))
        val serverError = assertIsFailure(endpoint.comments(3L, "app", "secret"))
        val apiError = assertIs<AppError.Api>((serverError as AppResult.Failure).error)
        assertEquals(500, apiError.code)
        assertEquals(ApiErrorKind.Server, apiError.kind)
        assertTrue(apiError.message.contains("HTTP 500"))
    }

    @Test
    fun `malformed and oversized responses return parse failures`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("not-json"))
        val malformed = assertIsFailure(endpoint.search("a", "1", "app", "secret"))
        val parseError = assertIs<AppError.Parse>((malformed as AppResult.Failure).error)
        assertEquals("dandanplay.search", parseError.path)
        assertTrue(parseError.cause.isNotBlank())

        server.enqueue(jsonResponse("[]"))
        val wrongRoot = assertIsFailure(endpoint.comments(1L, "app", "secret"))
        assertIs<AppError.Parse>((wrongRoot as AppResult.Failure).error)

        val oversized = "x".repeat((HttpDandanplayEndpoint.MAX_RESPONSE_BYTES + 1L).toInt())
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(oversized, 64 * 1024))
        val tooLarge = assertIsFailure(endpoint.search("a", "1", "app", "secret"))
        val sizeError = assertIs<AppError.Parse>((tooLarge as AppResult.Failure).error)
        assertTrue(sizeError.cause.contains("MiB"))
    }

    @Test
    fun `cancellation cancels in-flight dandanplay call`() = runBlocking {
        val canceled = CompletableDeferred<Unit>()
        val client = OkHttpClient.Builder()
            .eventListener(
                object : EventListener() {
                    override fun canceled(call: Call) {
                        canceled.complete(Unit)
                    }
                },
            )
            .build()
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(200)
                    .setHeadersDelay(10, TimeUnit.SECONDS)
                    .setBody("""{"animes":[]}"""),
            )
            val endpoint = HttpDandanplayEndpoint(
                httpClient = client,
                baseUrl = server.url("/").toString(),
                timestampProvider = { FIXED_TIMESTAMP },
            )
            val job = launch(Dispatchers.Default) {
                endpoint.search("a", "1", "app", "secret")
            }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))

            withTimeout(5_000L) { job.cancelAndJoin() }
            withTimeout(5_000L) { canceled.await() }
            assertTrue(job.isCancelled)
        } finally {
            server.shutdown()
        }
    }

    private companion object {
        const val FIXED_TIMESTAMP = 1_700_000_000L
    }
}

private fun <T> assertIsSuccess(result: AppResult<T>): T {
    val success = result as? AppResult.Success<T> ?: error("Expected success but was $result")
    return success.value
}

private fun assertIsFailure(result: AppResult<*>): AppResult.Failure =
    result as? AppResult.Failure ?: error("Expected failure but was $result")

private fun failureMessage(failure: AppResult.Failure): String = when (val error = failure.error) {
    is AppError.Api -> error.message
    is AppError.Parse -> error.cause
    is AppError.Unknown -> error.cause?.message.orEmpty()
    else -> error.toString()
}
