package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.util.concurrent.TimeUnit

class BangumiEndpointTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun withEndpoint(block: suspend (MockWebServer, HttpBangumiEndpoint) -> Unit) = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val endpoint = HttpBangumiEndpoint(
                httpClient = OkHttpClient(),
                baseUrl = server.url("/"),
            )
            block(server, endpoint)
        } finally {
            server.shutdown()
        }
    }

    private fun jsonResponse(body: String) = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    @Test
    fun `search posts keyword with required headers and parses subjects`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                {
                  "total": 2,
                  "data": [
                    {
                      "id": 1001,
                      "name": "Shingeki no Kyojin",
                      "name_cn": "进击的巨人",
                      "summary": "人类与巨人",
                      "images": {
                        "large": "https://img.example/large.jpg",
                        "common": "https://img.example/common.jpg",
                        "medium": "https://img.example/medium.jpg",
                        "small": "https://img.example/small.jpg",
                        "grid": "https://img.example/grid.jpg"
                      },
                      "rating": {"score": 8.7, "rank": 15},
                      "tags": [{"name": "热血"}, {"name": "奇幻"}],
                      "eps": 25,
                      "date": "2013-04-07",
                      "air_weekday": 7
                    },
                    {
                      "id": 1002,
                      "name": "Second",
                      "name_cn": "",
                      "images": {"large": "", "common": "https://img.example/c2.jpg"},
                      "rating": {"score": 7.1},
                      "tags": [
                        {"name": "T1"}, {"name": "T2"}, {"name": "T3"}, {"name": "T4"},
                        {"name": "T5"}, {"name": "T6"}, {"name": "T7"}, {"name": "T8"},
                        {"name": "T9"}, {"name": "T10"}, {"name": "T11"}, {"name": "T12"},
                        {"name": "T13"}
                      ]
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val result = endpoint.searchSubjects("进击的巨人")

        val subjects = assertIs<AppResult.Success<List<AnimeSubject>>>(result).value
        assertEquals(2, subjects.size)

        val first = subjects[0]
        assertEquals(1001L, first.id)
        assertEquals("Shingeki no Kyojin", first.name)
        assertEquals("进击的巨人", first.nameCn)
        assertEquals("人类与巨人", first.summary)
        assertEquals("https://img.example/large.jpg", first.coverUrl)
        assertEquals(8.7, first.rating)
        assertEquals(15, first.rank)
        assertEquals(listOf("热血", "奇幻"), first.tags)
        assertEquals(25, first.totalEpisodes)
        assertEquals("2013-04-07", first.airDate)
        assertEquals(7, first.airWeekday)

        val second = subjects[1]
        assertEquals("", second.nameCn)
        assertEquals("https://img.example/c2.jpg", second.coverUrl)
        assertEquals(7.1, second.rating)
        assertNull(second.rank)
        assertEquals(12, second.tags.size)
        assertEquals("T12", second.tags.last())
        assertNull(second.totalEpisodes)
        assertEquals("", second.airDate)
        assertNull(second.airWeekday)

        val recorded = assertNotNull(server.takeRequest())
        assertEquals("POST", recorded.method)
        assertEquals("/v0/search/subjects?limit=20&offset=0", recorded.path)
        assertEquals(ANIME_USER_AGENT, recorded.getHeader("User-Agent"))
        assertEquals("application/json", recorded.getHeader("Accept"))

        val body = json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        assertEquals("进击的巨人", body["keyword"]?.jsonPrimitive?.content)
        assertEquals("match", body["sort"]?.jsonPrimitive?.content)
        val filter = assertNotNull(body["filter"]).jsonObject
        assertEquals(
            listOf("2"),
            assertNotNull(filter["type"]).jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals("false", assertNotNull(filter["nsfw"]).jsonPrimitive.content)
    }

    @Test
    fun `search sends requested limit and offset zero`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{"total": 0, "data": []}"""))

        val result = endpoint.searchSubjects("hello", limit = 35)

        assertTrue(result is AppResult.Success)
        val recorded = assertNotNull(server.takeRequest())
        assertEquals("/v0/search/subjects?limit=35&offset=0", recorded.path)
    }

    @Test
    fun `calendar parses weekday labels with cn en ja and weekday fallbacks`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                [
                  {
                    "weekday": {"id": 1, "en": "Mon", "cn": "星期一", "ja": "月曜日"},
                    "items": [
                      {
                        "id": 2001,
                        "name": "A",
                        "name_cn": "甲",
                        "summary": "简介甲",
                        "images": {"large": "", "common": "https://img.example/c.jpg", "medium": "https://img.example/m.jpg"},
                        "rating": {"score": 6.5, "rank": 100},
                        "tags": [{"name": "tag1"}],
                        "eps": 12,
                        "date": "2024-01-01",
                        "air_weekday": 1
                      }
                    ]
                  },
                  {"weekday": {"id": 2, "en": "Tuesday", "cn": "", "ja": "火曜日"}, "items": []},
                  {"weekday": {"id": 3, "en": "", "cn": "", "ja": "水曜日"}, "items": []},
                  {"weekday": {"id": 4, "en": "", "cn": "", "ja": ""}, "items": []}
                ]
                """.trimIndent(),
            ),
        )

        val days = assertIs<AppResult.Success<List<AnimeCalendarDay>>>(endpoint.calendar()).value
        assertEquals(4, days.size)
        assertEquals(1, days[0].weekday)
        assertEquals("星期一", days[0].label)
        assertEquals(1, days[0].subjects.size)
        val subject = days[0].subjects.single()
        assertEquals(2001L, subject.id)
        assertEquals("甲", subject.nameCn)
        assertEquals("https://img.example/c.jpg", subject.coverUrl)
        assertEquals(6.5, subject.rating)
        assertEquals(100, subject.rank)
        assertEquals(listOf("tag1"), subject.tags)
        assertEquals(12, subject.totalEpisodes)
        assertEquals("2024-01-01", subject.airDate)
        assertEquals(1, subject.airWeekday)

        assertEquals(2, days[1].weekday)
        assertEquals("Tuesday", days[1].label)
        assertEquals(3, days[2].weekday)
        assertEquals("水曜日", days[2].label)
        assertEquals(4, days[3].weekday)
        assertEquals("周四", days[3].label)

        val recorded = assertNotNull(server.takeRequest())
        assertEquals("GET", recorded.method)
        assertEquals("/calendar", recorded.path)
        assertEquals(ANIME_USER_AGENT, recorded.getHeader("User-Agent"))
        assertEquals("application/json", recorded.getHeader("Accept"))
    }

    @Test
    fun `subject detail falls back name_cn paginates filters and sorts episodes`() =
        withEndpoint { server, endpoint ->
            server.enqueue(
                jsonResponse(
                    """
                    {
                      "id": 123,
                      "name": "Original Name",
                      "name_cn": "   ",
                      "summary": "简介",
                      "images": {"large": "", "common": "https://img.example/common.jpg"},
                      "rating": {"score": 8.5, "rank": 0},
                      "tags": [
                        {"name": "T1"}, {"name": "T2"}, {"name": "T3"}, {"name": "T4"},
                        {"name": "T5"}, {"name": "T6"}, {"name": "T7"}, {"name": "T8"},
                        {"name": "T9"}, {"name": "T10"}, {"name": "T11"}, {"name": "T12"},
                        {"name": "T13"}
                      ],
                      "eps": 0,
                      "date": "2023-10-01"
                    }
                    """.trimIndent(),
                ),
            )
            server.enqueue(
                jsonResponse(
                    """
                    {
                      "total": 201,
                      "limit": 200,
                      "offset": 0,
                      "data": [
                        {"id": 3002, "type": 0, "name": "Ep 2", "name_cn": "第2话", "sort": 2.0, "air_date": "2023-10-08", "duration": "24m", "desc": "d2"},
                        {"id": 3999, "type": 1, "name": "SP", "name_cn": "特别篇", "sort": 1.5},
                        {"id": 3001, "type": 0, "name": "Ep 1", "name_cn": "", "sort": 1.0, "air_date": "2023-10-01", "duration": "24m", "desc": "d1"}
                      ]
                    }
                    """.trimIndent(),
                ),
            )
            server.enqueue(
                jsonResponse(
                    """
                    {
                      "total": 201,
                      "limit": 200,
                      "offset": 200,
                      "data": [
                        {"id": 3003, "type": 0, "name": "Ep 3", "name_cn": "第3话", "sort": 1.5, "air_date": "2023-10-15", "duration": "23m", "desc": "d3"}
                      ]
                    }
                    """.trimIndent(),
                ),
            )

            val detail = assertIs<AppResult.Success<AnimeSubjectDetail>>(
                endpoint.subjectDetail(123L),
            ).value

            assertEquals("Original Name", detail.subject.nameCn)
            assertEquals("https://img.example/common.jpg", detail.subject.coverUrl)
            assertEquals(8.5, detail.subject.rating)
            assertNull(detail.subject.rank)
            assertEquals(12, detail.subject.tags.size)
            assertEquals("2023-10-01", detail.subject.airDate)
            assertEquals(3, detail.subject.totalEpisodes)

            val episodes = detail.episodes
            assertEquals(listOf(3001L, 3003L, 3002L), episodes.map { it.id })
            assertEquals(listOf(1.0, 1.5, 2.0), episodes.map { it.sort })
            assertTrue(episodes.all { it.subjectId == 123L })

            val first = episodes[0]
            assertEquals("Ep 1", first.title)
            assertEquals("", first.titleCn)
            assertEquals("2023-10-01", first.airDate)
            assertEquals("24m", first.duration)
            assertEquals("d1", first.description)

            val second = episodes[1]
            assertEquals("Ep 3", second.title)
            assertEquals("第3话", second.titleCn)
            assertEquals("d3", second.description)

            val subjectRequest = assertNotNull(server.takeRequest())
            assertEquals("/v0/subjects/123", subjectRequest.path)
            assertEquals(ANIME_USER_AGENT, subjectRequest.getHeader("User-Agent"))
            assertEquals("application/json", subjectRequest.getHeader("Accept"))

            val firstPage = assertNotNull(server.takeRequest())
            assertEquals("/v0/episodes?subject_id=123&type=0&limit=200&offset=0", firstPage.path)
            assertEquals(ANIME_USER_AGENT, firstPage.getHeader("User-Agent"))
            assertEquals("application/json", firstPage.getHeader("Accept"))

            val secondPage = assertNotNull(server.takeRequest())
            assertEquals("/v0/episodes?subject_id=123&type=0&limit=200&offset=200", secondPage.path)
        }

    @Test
    fun `subject detail stops episode pagination after five pages`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{"id": 9, "name": "Long Show"}"""))
        for (page in 0 until 5) {
            server.enqueue(
                jsonResponse(
                    """{"total": 5000, "data": [{"id": ${page + 1}, "type": 0, "name": "Ep ${page + 1}", "sort": ${page + 1}.0}]}""",
                ),
            )
        }

        val detail = assertIs<AppResult.Success<AnimeSubjectDetail>>(
            endpoint.subjectDetail(9L),
        ).value

        assertEquals(5, detail.episodes.size)
        assertEquals(5, detail.subject.totalEpisodes)

        val paths = mutableListOf<String>()
        repeat(6) {
            paths += assertNotNull(server.takeRequest()).path.orEmpty()
        }
        assertEquals("/v0/subjects/9", paths[0])
        assertEquals(
            listOf(
                "/v0/episodes?subject_id=9&type=0&limit=200&offset=0",
                "/v0/episodes?subject_id=9&type=0&limit=200&offset=200",
                "/v0/episodes?subject_id=9&type=0&limit=200&offset=400",
                "/v0/episodes?subject_id=9&type=0&limit=200&offset=600",
                "/v0/episodes?subject_id=9&type=0&limit=200&offset=800",
            ),
            paths.drop(1),
        )
    }

    @Test
    fun `http error maps to api error with bangumi message and kind`() = withEndpoint { server, endpoint ->
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))

        val result = endpoint.searchSubjects("missing")

        val error = assertIs<AppError.Api>(assertIs<AppResult.Failure>(result).error)
        assertEquals(404, error.code)
        assertEquals("Bangumi 请求失败 (HTTP 404)", error.message)
        assertEquals(ApiErrorKind.NotFound, error.kind)

        server.enqueue(MockResponse().setResponseCode(503).setBody("down"))
        val serverError = assertIs<AppError.Api>(assertIs<AppResult.Failure>(endpoint.calendar()).error)
        assertEquals(503, serverError.code)
        assertEquals("Bangumi 请求失败 (HTTP 503)", serverError.message)
        assertEquals(ApiErrorKind.Server, serverError.kind)
    }

    @Test
    fun `calendar cover urls upgrade http to https`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                [
                  {
                    "weekday": {"id": 1, "en": "Mon"},
                    "items": [
                      {"id": 2001, "name": "A", "images": {"large": "", "common": "  http://lain.bgm.tv/pic/cover/l/a.jpg  "}},
                      {"id": 2002, "name": "B", "images": {"medium": "HTTP://lain.bgm.tv/pic/cover/m/b.jpg"}},
                      {"id": 2003, "name": "C", "images": {"common": "https://lain.bgm.tv/pic/cover/c.jpg"}},
                      {"id": 2004, "name": "D", "images": {"common": "ftp://lain.bgm.tv/pic/cover/d.jpg"}}
                    ]
                  }
                ]
                """.trimIndent(),
            ),
        )

        val days = assertIs<AppResult.Success<List<AnimeCalendarDay>>>(endpoint.calendar()).value
        val subjects = days.single().subjects
        assertEquals("https://lain.bgm.tv/pic/cover/l/a.jpg", subjects[0].coverUrl)
        assertEquals("https://lain.bgm.tv/pic/cover/m/b.jpg", subjects[1].coverUrl)
        assertEquals("https://lain.bgm.tv/pic/cover/c.jpg", subjects[2].coverUrl)
        assertEquals("ftp://lain.bgm.tv/pic/cover/d.jpg", subjects[3].coverUrl)
    }

    @Test
    fun `search and subject detail cover urls upgrade http to https`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                {
                  "total": 1,
                  "data": [
                    {"id": 1001, "name": "A", "images": {"common": "http://lain.bgm.tv/pic/cover/s.jpg"}}
                  ]
                }
                """.trimIndent(),
            ),
        )
        server.enqueue(
            jsonResponse(
                """
                {
                  "id": 123,
                  "name": "Original Name",
                  "images": {"common": "http://lain.bgm.tv/pic/cover/detail.jpg"}
                }
                """.trimIndent(),
            ),
        )
        server.enqueue(
            jsonResponse(
                """
                {"total": 0, "data": []}
                """.trimIndent(),
            ),
        )

        val search = assertIs<AppResult.Success<List<AnimeSubject>>>(endpoint.searchSubjects("A")).value
        assertEquals("https://lain.bgm.tv/pic/cover/s.jpg", search.single().coverUrl)

        val detail = assertIs<AppResult.Success<AnimeSubjectDetail>>(endpoint.subjectDetail(123L)).value
        assertEquals("https://lain.bgm.tv/pic/cover/detail.jpg", detail.subject.coverUrl)
    }

    @Test
    fun `malformed json maps to parse failure`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("not-json"))

        val result = endpoint.calendar()

        val error = assertIs<AppError.Parse>(assertIs<AppResult.Failure>(result).error)
        assertEquals("bangumi.calendar", error.path)
        assertTrue(error.cause.isNotBlank())
    }

    @Test
    fun `oversized response is rejected with parse failure`() = withEndpoint { server, endpoint ->
        val oversized = "x".repeat((HttpBangumiEndpoint.MAX_RESPONSE_BYTES + 1L).toInt())
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(oversized, 64 * 1024))

        val result = endpoint.searchSubjects("big")

        val error = assertIs<AppError.Parse>(assertIs<AppResult.Failure>(result).error)
        assertEquals("bangumi.search", error.path)
        assertTrue(error.cause.contains("MiB"))
    }

    @Test
    fun `cancelling calendar cancels in-flight okhttp call`() = runBlocking {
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
                MockResponse()
                    .setResponseCode(200)
                    .setHeadersDelay(10, TimeUnit.SECONDS)
                    .setBody("[]"),
            )
            val endpoint = HttpBangumiEndpoint(httpClient = client, baseUrl = server.url("/"))
            val job = launch(Dispatchers.Default) { endpoint.calendar() }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))

            withTimeout(5_000L) { job.cancelAndJoin() }
            withTimeout(5_000L) { canceled.await() }
            assertTrue(job.isCancelled)
        } finally {
            server.shutdown()
        }
    }
}
