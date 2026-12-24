package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

class EmbyEndpointTest {
    private fun withEndpoint(
        client: OkHttpClient = OkHttpClient(),
        block: suspend (MockWebServer, HttpEmbyEndpoint) -> Unit,
    ) = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val endpoint = HttpEmbyEndpoint(client)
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
    fun `testConnection calls system info and users with token header`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{"ServerName":"家庭影院"}"""))
        server.enqueue(jsonResponse("""[{"Id":"user-1","Name":"客厅"},{"Id":"user-2"}]"""))

        val connection = assertIsSuccess(
            endpoint.testConnection(server.url("/").toString(), "emby-key"),
        )

        assertEquals("user-1", connection.userId)
        assertEquals("客厅", connection.userName)
        assertEquals("家庭影院", connection.serverName)

        val first = assertNotNull(server.takeRequest())
        assertEquals("GET", first.method)
        assertEquals("/emby/System/Info", first.requestUrl?.encodedPath)
        assertEquals("emby-key", first.getHeader("X-Emby-Token"))
        val second = assertNotNull(server.takeRequest())
        assertEquals("/emby/Users", second.requestUrl?.encodedPath)
        assertEquals("emby-key", second.getHeader("X-Emby-Token"))
    }

    @Test
    fun `testConnection falls back to Name and handles empty users`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{"Name":"备用服务名"}"""))
        server.enqueue(jsonResponse("""[{"Id":"u-9"}]"""))
        val connection = assertIsSuccess(endpoint.testConnection(server.url("/").toString(), "key"))
        assertEquals("备用服务名", connection.serverName)
        assertEquals("u-9", connection.userId)
        assertEquals("", connection.userName)

        server.enqueue(jsonResponse("""{}"""))
        server.enqueue(jsonResponse("""[]"""))
        val failure = assertIsFailure(endpoint.testConnection(server.url("/").toString(), "key"))
        assertTrue(failureMessage(failure).contains("未找到可用用户"))
    }

    @Test
    fun `testConnection rejects blank api key before network request`() = withEndpoint { server, endpoint ->
        val failure = assertIsFailure(endpoint.testConnection(server.url("/").toString(), "   "))
        assertTrue(failureMessage(failure).contains("API Key 不能为空"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `listSeries sends expected query and parses missing optional fields`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                {
                  "Items": [
                    {
                      "Id": "s1",
                      "Name": "葬送的芙莉莲",
                      "Overview": "简介",
                      "ProductionYear": 2023,
                      "CommunityRating": 9.2,
                      "Genres": ["动画", "奇幻"],
                      "ImageTags": {"Primary": "primary-tag"},
                      "BackdropImageTags": ["backdrop-tag"]
                    },
                    {"Id": "s2", "Name": "仅有名称"},
                    {"Id": "", "Name": "缺少 ID"}
                  ],
                  "TotalRecordCount": 25
                }
                """.trimIndent(),
            ),
        )

        val page = assertIsSuccess(
            endpoint.listSeries(server.url("/").toString(), "key", "user-1", startIndex = 0, limit = 10),
        )

        assertEquals(2, page.items.size)
        assertEquals(25, page.total)
        assertTrue(page.hasMore)
        val first = page.items[0]
        assertEquals("s1", first.id)
        assertEquals("葬送的芙莉莲", first.name)
        assertEquals("简介", first.overview)
        assertEquals(2023, first.productionYear)
        assertEquals(9.2, first.communityRating)
        assertEquals(listOf("动画", "奇幻"), first.genres)
        assertEquals("primary-tag", first.imageTag)
        assertEquals("backdrop-tag", first.backdropImageTag)
        val second = page.items[1]
        assertEquals("s2", second.id)
        assertEquals("", second.overview)
        assertEquals(null, second.communityRating)
        assertTrue(second.genres.isEmpty())

        val recorded = assertNotNull(server.takeRequest())
        assertEquals("/emby/Users/user-1/Items", recorded.requestUrl?.encodedPath)
        assertEquals("Series", recorded.requestUrl?.queryParameter("IncludeItemTypes"))
        assertEquals("true", recorded.requestUrl?.queryParameter("Recursive"))
        assertEquals("0", recorded.requestUrl?.queryParameter("StartIndex"))
        assertEquals("10", recorded.requestUrl?.queryParameter("Limit"))
        assertEquals(HttpEmbyEndpoint.SERIES_FIELDS, recorded.requestUrl?.queryParameter("Fields"))
        assertEquals("SortName", recorded.requestUrl?.queryParameter("SortBy"))
        assertEquals("Ascending", recorded.requestUrl?.queryParameter("SortOrder"))
        assertEquals(null, recorded.requestUrl?.queryParameter("SearchTerm"))
        assertEquals("key", recorded.getHeader("X-Emby-Token"))
    }

    @Test
    fun `listSeries handles empty and missing Items`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{"Items":[],"TotalRecordCount":0}"""))
        val empty = assertIsSuccess(endpoint.listSeries(server.url("/").toString(), "key", "user-1"))
        assertTrue(empty.items.isEmpty())
        assertEquals(0, empty.total)
        assertFalse(empty.hasMore)

        server.enqueue(jsonResponse("""{}"""))
        val missing = assertIsSuccess(endpoint.listSeries(server.url("/").toString(), "key", "user-1"))
        assertTrue(missing.items.isEmpty())
        assertFalse(missing.hasMore)
    }

    @Test
    fun `searchSeries sends encoded SearchTerm and start index`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{"Items":[{"Id":"s9","Name":"巨人"}],"TotalRecordCount":1}"""))

        val page = assertIsSuccess(
            endpoint.searchSeries(
                baseUrl = server.url("/").toString(),
                apiKey = "key",
                userId = "user-1",
                query = "进击 巨人",
                startIndex = 20,
                limit = 20,
            ),
        )

        assertEquals(listOf("s9"), page.items.map { it.id })
        assertFalse(page.hasMore)
        val recorded = assertNotNull(server.takeRequest())
        assertEquals("进击 巨人", recorded.requestUrl?.queryParameter("SearchTerm"))
        assertEquals("20", recorded.requestUrl?.queryParameter("StartIndex"))
        assertEquals("20", recorded.requestUrl?.queryParameter("Limit"))
        assertEquals("Series", recorded.requestUrl?.queryParameter("IncludeItemTypes"))
    }

    @Test
    fun `seriesDetail requests item path with fields and parses`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """{"Id":"s1","Name":"详情","Overview":"内容","CommunityRating":8.8,"Genres":["A"],"ImageTags":{"Primary":"t"}}""",
            ),
        )

        val series = assertIsSuccess(
            endpoint.seriesDetail(server.url("/").toString(), "key", "user-1", "s 1"),
        )

        assertEquals("s1", series.id)
        assertEquals("详情", series.name)
        assertEquals(8.8, series.communityRating)
        assertEquals("t", series.imageTag)
        val recorded = assertNotNull(server.takeRequest())
        assertEquals("/emby/Users/user-1/Items/s%201", recorded.requestUrl?.encodedPath)
        assertEquals(HttpEmbyEndpoint.SERIES_FIELDS, recorded.requestUrl?.queryParameter("Fields"))
    }

    @Test
    fun `episodes parses runtime ticks and skips invalid items`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                [
                  {
                    "Id": "e1",
                    "Name": "第1话",
                    "SeriesId": "s1",
                    "ParentIndexNumber": 1,
                    "IndexNumber": 1,
                    "Overview": "开篇",
                    "RunTimeTicks": 14400000000,
                    "Container": "mp4"
                  },
                  {"Name": "缺少 Id"}
                ]
                """.trimIndent(),
            ),
        )

        val episodes = assertIsSuccess(
            endpoint.episodes(server.url("/").toString(), "key", "user-1", "s1"),
        )

        assertEquals(1, episodes.size)
        val episode = episodes.single()
        assertEquals("e1", episode.id)
        assertEquals("第1话", episode.name)
        assertEquals("s1", episode.seriesId)
        assertEquals(1, episode.seasonNumber)
        assertEquals(1, episode.episodeNumber)
        assertEquals("开篇", episode.overview)
        assertEquals(1_440_000L, episode.durationMs)
        assertEquals("mp4", episode.container)
        val recorded = assertNotNull(server.takeRequest())
        assertEquals("/emby/Shows/s1/Episodes", recorded.requestUrl?.encodedPath)
        assertEquals("user-1", recorded.requestUrl?.queryParameter("UserId"))
        assertEquals(
            "Overview,RunTimeTicks,IndexNumber,ParentIndexNumber",
            recorded.requestUrl?.queryParameter("Fields"),
        )
        assertEquals("ParentIndexNumber,IndexNumber", recorded.requestUrl?.queryParameter("SortBy"))
    }

    @Test
    fun `episodes accepts wrapped Items and negative ticks become zero`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{"Items":[{"Id":"e2","Name":"第2话","RunTimeTicks":-1}]}"""))
        val episodes = assertIsSuccess(endpoint.episodes(server.url("/").toString(), "key", "user-1", "s1"))
        assertEquals("s1", episodes.single().seriesId)
        assertEquals(0L, episodes.single().durationMs)
    }

    @Test
    fun `url helpers encode segments and keep stream api key out of query`() {
        val cover = EmbyUrls.coverUrl("http://host:8096/", "item 1/2", "api key", "tag+1")
        val coverUrl = cover.toHttpUrlOrNull()
        assertNotNull(coverUrl)
        assertEquals("/emby/Items/item%201%2F2/Images/Primary", coverUrl!!.encodedPath)
        assertEquals("480", coverUrl.queryParameter("maxHeight"))
        assertEquals("90", coverUrl.queryParameter("quality"))
        assertEquals("tag+1", coverUrl.queryParameter("tag"))
        assertEquals("api key", coverUrl.queryParameter("api_key"))

        val noTag = EmbyUrls.coverUrl("http://host", "i1", "k").toHttpUrlOrNull()
        assertNotNull(noTag)
        assertEquals(null, noTag!!.queryParameter("tag"))
        assertEquals("k", noTag.queryParameter("api_key"))

        val existingEmby = EmbyUrls.coverUrl("http://host/emby/", "i1", "k").toHttpUrlOrNull()
        assertEquals("/emby/Items/i1/Images/Primary", existingEmby!!.encodedPath)

        val stream = EmbyUrls.streamUrl("http://host:8096/emby", "ep 1?x")
        val streamUrl = stream.toHttpUrlOrNull()
        assertNotNull(streamUrl)
        assertEquals("/emby/Videos/ep%201%3Fx/stream", streamUrl!!.encodedPath)
        assertEquals("true", streamUrl.queryParameter("Static"))
        assertEquals("ep 1?x", streamUrl.queryParameter("MediaSourceId"))
        assertFalse(stream.contains("api_key"))
        assertEquals(null, streamUrl.queryParameter("api_key"))
        assertEquals(mapOf("X-Emby-Token" to "secret"), EmbyUrls.streamHeaders("secret"))
    }

    @Test
    fun `auth failures map to readable api errors`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("{}", code = 401))
        val unauthorized = assertIsFailure(endpoint.listSeries(server.url("/").toString(), "bad", "u"))
        val authError = assertIs<AppError.Api>((unauthorized as AppResult.Failure).error)
        assertEquals(401, authError.code)
        assertEquals(ApiErrorKind.Unauthorized, authError.kind)
        assertEquals("Emby 鉴权失败，请检查 API Key 或用户权限", authError.message)

        server.enqueue(jsonResponse("{}", code = 403))
        val forbidden = assertIsFailure(endpoint.testConnection(server.url("/").toString(), "bad"))
        val forbiddenError = assertIs<AppError.Api>((forbidden as AppResult.Failure).error)
        assertEquals(403, forbiddenError.code)
        assertEquals(ApiErrorKind.Forbidden, forbiddenError.kind)
        assertTrue(forbiddenError.message.contains("Emby 鉴权失败"))

        server.enqueue(jsonResponse("{}", code = 404))
        val notFound = assertIsFailure(endpoint.seriesDetail(server.url("/").toString(), "k", "u", "missing"))
        val notFoundError = assertIs<AppError.Api>((notFound as AppResult.Failure).error)
        assertEquals(404, notFoundError.code)
        assertEquals(ApiErrorKind.NotFound, notFoundError.kind)
        assertTrue(notFoundError.message.contains("HTTP 404"))

        server.enqueue(jsonResponse("{}", code = 500))
        val serverError = assertIsFailure(endpoint.episodes(server.url("/").toString(), "k", "u", "s1"))
        val apiError = assertIs<AppError.Api>((serverError as AppResult.Failure).error)
        assertEquals(500, apiError.code)
        assertEquals(ApiErrorKind.Server, apiError.kind)
        assertTrue(apiError.message.contains("HTTP 500"))
    }

    @Test
    fun `malformed and oversized responses return parse failures`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("not-json"))
        val malformed = assertIsFailure(endpoint.listSeries(server.url("/").toString(), "k", "u"))
        val parseError = assertIs<AppError.Parse>((malformed as AppResult.Failure).error)
        assertEquals("emby.series", parseError.path)
        assertTrue(parseError.cause.isNotBlank())

        server.enqueue(jsonResponse("\"bad\""))
        val wrongRoot = assertIsFailure(endpoint.episodes(server.url("/").toString(), "k", "u", "s1"))
        assertIs<AppError.Parse>((wrongRoot as AppResult.Failure).error)

        val oversized = "x".repeat((HttpEmbyEndpoint.MAX_RESPONSE_BYTES + 1L).toInt())
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(oversized, 64 * 1024))
        val tooLarge = assertIsFailure(endpoint.listSeries(server.url("/").toString(), "k", "u"))
        val sizeError = assertIs<AppError.Parse>((tooLarge as AppResult.Failure).error)
        assertTrue(sizeError.cause.contains("MiB"))
    }

    @Test
    fun `call timeout maps to timeout error`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(200).setHeadersDelay(2, TimeUnit.SECONDS).setBody("{}"),
            )
            val client = OkHttpClient.Builder().callTimeout(250, TimeUnit.MILLISECONDS).build()
            val endpoint = HttpEmbyEndpoint(client)

            val result = endpoint.listSeries(server.url("/").toString(), "k", "u")

            val failure = assertIs<AppResult.Failure>(result)
            assertEquals(AppError.Timeout, failure.error)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `cancellation cancels in-flight emby call`() = runBlocking {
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
                MockResponse().setResponseCode(200).setHeadersDelay(10, TimeUnit.SECONDS).setBody("[]"),
            )
            val endpoint = HttpEmbyEndpoint(client)
            val job = launch(Dispatchers.Default) {
                endpoint.listSeries(server.url("/").toString(), "k", "u")
            }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))

            withTimeout(5_000L) { job.cancelAndJoin() }
            withTimeout(5_000L) { canceled.await() }
            assertTrue(job.isCancelled)
        } finally {
            server.shutdown()
        }
    }
}

private fun <T> assertIsSuccess(result: AppResult<T>): T {
    val success = result as? AppResult.Success<T>
        ?: error("Expected success but was $result")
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
