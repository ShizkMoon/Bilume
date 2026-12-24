package app.bilume.core.network.anime

import app.bilume.core.common.AppResult
import app.bilume.core.model.AnimeSource
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BiliAnimeEndpointTest {

    private fun withEndpoint(block: suspend (MockWebServer, HttpBiliAnimeEndpoint) -> Unit) = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val endpoint = HttpBiliAnimeEndpoint(
                httpClient = OkHttpClient(),
                baseUrl = server.url("/"),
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
    fun `popular requests expected query with headers and maps subjects`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                {
                  "code": 0,
                  "message": "0",
                  "data": {
                    "has_next": 1,
                    "list": [
                      {
                        "season_id": 101,
                        "title": "葬送的芙莉莲",
                        "subTitle": "葬送のフリーレン",
                        "cover": "http://i0.hdslb.com/cover.jpg",
                        "index_show": "全28话",
                        "is_finish": 1,
                        "score": "9.7",
                        "badge": "",
                        "badge_info": {"text": "会员"},
                        "first_ep": {"ep_id": 1001, "cover": "https://i0.hdslb.com/ep.jpg"}
                      },
                      {
                        "season_id": 102,
                        "title": "无封面回退",
                        "subTitle": "",
                        "cover": "",
                        "index_show": "更新至第3话",
                        "score": "",
                        "first_ep": {"ep_id": 1002, "cover": "//i0.hdslb.com/fallback.jpg"}
                      }
                    ]
                  }
                }
                """.trimIndent(),
            ),
        )

        val result = endpoint.popular(page = 2)
        val page = assertIs<AppResult.Success<app.bilume.core.model.AnimeSubjectPage>>(result).value
        val first = page.items.first()
        assertEquals(101L, first.id)
        assertEquals("葬送的芙莉莲", first.name)
        assertEquals("葬送的芙莉莲", first.nameCn)
        assertEquals("葬送のフリーレン", first.subtitle)
        assertEquals("https://i0.hdslb.com/cover.jpg", first.coverUrl)
        assertEquals(9.7, first.rating)
        assertEquals(28, first.totalEpisodes)
        assertEquals("全28话", first.indexShow)
        assertEquals("会员", first.badge)
        assertEquals(AnimeSource.BILIBILI, first.source)
        val second = page.items[1]
        assertEquals("https://i0.hdslb.com/fallback.jpg", second.coverUrl)
        assertNull(second.rating)
        assertTrue(page.hasNext)

        val recorded = assertNotNull(server.takeRequest())
        assertEquals("GET", recorded.method)
        assertEquals("/pgc/season/index/result", recorded.requestUrl?.encodedPath)
        assertEquals("1", recorded.requestUrl?.queryParameter("season_type"))
        assertEquals("2", recorded.requestUrl?.queryParameter("page"))
        assertEquals("20", recorded.requestUrl?.queryParameter("pagesize"))
        assertEquals("1", recorded.requestUrl?.queryParameter("type"))
        assertEquals("1", recorded.requestUrl?.queryParameter("st"))
        assertEquals("3", recorded.requestUrl?.queryParameter("sort"))
        assertEquals(HttpBiliAnimeEndpoint.BILI_ANIME_USER_AGENT, recorded.getHeader("User-Agent"))
        assertEquals(HttpBiliAnimeEndpoint.BILI_REFERER, recorded.getHeader("Referer"))
    }

    @Test
    fun `timeline parses grouped days empty days and today label`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                {
                  "code": 0,
                  "result": [
                    {
                      "date": "12-18",
                      "day_of_week": 4,
                      "is_today": true,
                      "episodes": [
                        {
                          "season_id": 201,
                          "title": "药屋少女的呢喃",
                          "square_cover": "//i0.hdslb.com/square.jpg",
                          "pub_index": "第12话",
                          "pub_time": "23:00",
                          "published": false
                        }
                      ]
                    },
                    {
                      "date": "12-19",
                      "day_of_week": 5,
                      "is_today": false,
                      "episodes": []
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val result = endpoint.timeline()
        val days = assertIs<AppResult.Success<List<app.bilume.core.model.AnimeCalendarDay>>>(result).value
        assertEquals(2, days.size)
        val first = days[0]
        assertEquals(4, first.weekday)
        assertEquals("今天 12-18", first.label)
        val subject = first.subjects.single()
        assertEquals(201L, subject.id)
        assertEquals("https://i0.hdslb.com/square.jpg", subject.coverUrl)
        assertEquals("第12话 · 23:00", subject.indexShow)
        assertEquals("未播出", subject.badge)
        val second = days[1]
        assertEquals("12-19 周五", second.label)
        assertTrue(second.subjects.isEmpty())
        assertEquals("/pgc/web/timeline", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun `search strips html entities and handles null result`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                {
                  "code": 0,
                  "data": {
                    "result": [
                      {
                        "season_id": 301,
                        "title": "<em class=\"keyword\">芙莉莲</em> &amp; 续作",
                        "org_title": "Frieren &lt;S2&gt;",
                        "cover": "//i0.hdslb.com/search.jpg",
                        "desc": "<p>勇者之后的故事</p>",
                        "styles": "漫画改/奇幻/热血",
                        "areas": "日本",
                        "index_show": "全28话",
                        "ep_size": 28,
                        "media_score": {"score": "9.6"},
                        "badges": [{"text": "独家"}]
                      }
                    ]
                  }
                }
                """.trimIndent(),
            ),
        )
        server.enqueue(jsonResponse("""{"code":0,"data":{"result":null}}"""))

        val first = endpoint.search("芙莉莲", page = 1)
        val items = assertIs<AppResult.Success<List<app.bilume.core.model.AnimeSubject>>>(first).value
        val subject = items.single()
        assertEquals(301L, subject.id)
        assertEquals("芙莉莲 & 续作", subject.nameCn)
        assertEquals("Frieren <S2>", subject.name)
        assertEquals("勇者之后的故事", subject.summary)
        assertEquals("https://i0.hdslb.com/search.jpg", subject.coverUrl)
        assertEquals(listOf("漫画改", "奇幻", "热血"), subject.tags)
        assertEquals(listOf("日本"), subject.areas)
        assertEquals(9.6, subject.rating)
        assertEquals("独家", subject.badge)
        assertEquals(28, subject.totalEpisodes)

        val second = endpoint.search("另一个", page = 2)
        val empty = assertIs<AppResult.Success<List<app.bilume.core.model.AnimeSubject>>>(second).value
        assertTrue(empty.isEmpty())

        val firstRequest = server.takeRequest()
        assertEquals("media_bangumi", firstRequest.requestUrl?.queryParameter("search_type"))
        assertEquals("芙莉莲", firstRequest.requestUrl?.queryParameter("keyword"))
        assertEquals("20", firstRequest.requestUrl?.queryParameter("page_size"))
        val secondRequest = server.takeRequest()
        assertEquals("2", secondRequest.requestUrl?.queryParameter("page"))
    }

    @Test
    fun `detail keeps main episodes and marks missing play addresses`() = withEndpoint { server, endpoint ->
        server.enqueue(
            jsonResponse(
                """
                {
                  "code": 0,
                  "result": {
                    "season_id": 47836,
                    "title": "葬送的芙莉莲",
                    "season_title": "葬送的芙莉莲 第一季",
                    "cover": "http://i0.hdslb.com/detail.jpg",
                    "evaluate": "<p>勇者之后的故事。</p>",
                    "styles": ["奇幻", "冒险"],
                    "areas": [{"name": "日本"}],
                    "total": 28,
                    "rating": {"score": "9.7"},
                    "new_ep": {"desc": "全28话"},
                    "episodes": [
                      {
                        "ep_id": 5001,
                        "bvid": "BV1xx411c7mD",
                        "cid": 9001,
                        "title": "1",
                        "long_title": "冒险的结束",
                        "duration": 1440000,
                        "pub_time": 1690000000,
                        "badge_info": {"text": "会员"}
                      },
                      {
                        "ep_id": 5002,
                        "bvid": "",
                        "cid": 0,
                        "title": "",
                        "long_title": "特别篇",
                        "duration": 0
                      },
                      {
                        "ep_id": 5003,
                        "bvid": "BV1pv",
                        "cid": 9003,
                        "title": "PV",
                        "pv": 1
                      },
                      {
                        "ep_id": 5004,
                        "bvid": "BV1sp",
                        "cid": 9004,
                        "title": "花絮",
                        "section_type": 1
                      }
                    ]
                  }
                }
                """.trimIndent(),
            ),
        )

        val result = endpoint.detail(47836L)
        val detail = assertIs<AppResult.Success<app.bilume.core.model.AnimeSubjectDetail>>(result).value
        val subject = detail.subject
        assertEquals(47836L, subject.id)
        assertEquals("葬送的芙莉莲", subject.nameCn)
        assertEquals("葬送的芙莉莲 第一季", subject.name)
        assertEquals("葬送的芙莉莲 第一季", subject.subtitle)
        assertEquals("https://i0.hdslb.com/detail.jpg", subject.coverUrl)
        assertEquals("勇者之后的故事。", subject.summary)
        assertEquals(listOf("奇幻", "冒险"), subject.tags)
        assertEquals(listOf("日本"), subject.areas)
        assertEquals(9.7, subject.rating)
        assertEquals(28, subject.totalEpisodes)
        assertEquals("全28话", subject.indexShow)

        assertEquals(2, detail.episodes.size)
        val playable = detail.episodes[0]
        assertEquals(5001L, playable.id)
        assertEquals("1", playable.title)
        assertEquals("冒险的结束", playable.titleCn)
        assertEquals("BV1xx411c7mD", playable.bvid)
        assertEquals(9001L, playable.cid)
        assertEquals("24:00", playable.duration)
        assertEquals("会员", playable.badge)
        assertTrue(playable.playable)
        val blocked = detail.episodes[1]
        assertEquals(5002L, blocked.id)
        assertEquals("2", blocked.title)
        assertFalse(blocked.playable)
        assertEquals("/pgc/view/web/season", server.takeRequest().requestUrl?.encodedPath)
    }

    @Test
    fun `api failure is mapped to failure and detail without rating keeps null`() = withEndpoint { server, endpoint ->
        server.enqueue(jsonResponse("""{"code":-404,"message":"啥都木有"}"""))
        val failure = endpoint.popular()
        assertIs<AppResult.Failure>(failure)

        server.enqueue(jsonResponse("""{"code":0,"data":{"list":[]}}"""))
        val emptyPage = assertIs<AppResult.Success<app.bilume.core.model.AnimeSubjectPage>>(endpoint.popular()).value
        assertTrue(emptyPage.items.isEmpty())
        assertTrue(!emptyPage.hasNext)

        server.enqueue(
            jsonResponse(
                """
                {
                  "code": 0,
                  "result": {
                    "season_id": 12,
                    "title": "无评分番剧",
                    "episodes": []
                  }
                }
                """.trimIndent(),
            ),
        )
        val detailResult = endpoint.detail(12L)
        val detail = assertIs<AppResult.Success<app.bilume.core.model.AnimeSubjectDetail>>(detailResult).value
        assertNull(detail.subject.rating)
        assertTrue(detail.episodes.isEmpty())
    }
}
