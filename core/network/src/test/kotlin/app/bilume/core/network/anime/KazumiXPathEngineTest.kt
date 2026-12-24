package app.bilume.core.network.anime

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.RuleChapter
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KazumiXPathEngineTest {
    private class FakePageLoader(
        private val responder: suspend (KazumiPageRequest) -> AppResult<String>,
    ) : KazumiPageLoader {
        val requests = mutableListOf<KazumiPageRequest>()

        override suspend fun load(request: KazumiPageRequest): AppResult<String> {
            requests += request
            return responder(request)
        }
    }

    private fun ruleJson(
        searchURL: String = "https://example.com/search?wd=@keyword",
        searchList: String = "//div[@class='list']//li",
        searchName: String = "//a/@title",
        searchResult: String = "//a/@href",
        chapterRoads: String = "",
        chapterResult: String = "//a",
        baseURL: String = "https://example.com/",
        referer: String = "",
        userAgent: String = "",
        usePost: Boolean = false,
    ): String = buildJsonObject {
        put("name", "TestRule")
        put("searchURL", searchURL)
        put("searchList", searchList)
        put("searchName", searchName)
        put("searchResult", searchResult)
        put("chapterRoads", chapterRoads)
        put("chapterResult", chapterResult)
        put("baseURL", baseURL)
        put("referer", referer)
        put("userAgent", userAgent)
        put("usePost", usePost)
    }.toString()

    @Test
    fun `search resolves relative links inside item scope and filters invalid links`() = runTest {
        val html = """
            <html><body>
              <div class="list">
                <ul>
                  <li><div><a href="/play/1" title="  One   Piece  ">One</a></div></li>
                  <li><div><a href="play/2" title="Two">Two</a></div></li>
                  <li><div><a href="javascript:void(0)" title="Bad">Bad</a></div></li>
                  <li><div><a href="" title="Empty">Empty</a></div></li>
                  <li><div><a title="NoHref">NoHref</a></div></li>
                </ul>
              </div>
              <div>
                <ul><li><div><a href="/wrong" title="Wrong">Wrong</a></div></li></ul>
              </div>
            </body></html>
        """.trimIndent()
        val loader = FakePageLoader { AppResult.Success(html) }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            searchList = "//div[1]/ul//li",
            searchName = "//div/a/@title",
            searchResult = "//div/a/@href",
        )

        val result = engine.search(rule, "one piece")

        val items = assertIs<AppResult.Success<List<RuleSearchItem>>>(result).value
        assertEquals(listOf("One Piece", "Two"), items.map { it.title })
        assertEquals(
            listOf("https://example.com/play/1", "https://example.com/play/2"),
            items.map { it.url },
        )

        val request = loader.requests.single()
        assertEquals("https://example.com/search?wd=one%20piece", request.url)
        assertEquals(DEFAULT_KAZUMI_USER_AGENT, request.headers["User-Agent"])
        assertEquals("https://example.com/", request.headers["Referer"])
        assertEquals("zh-CN,zh;q=0.9", request.headers["Accept-Language"])
        assertNull(request.formBody)
    }

    @Test
    fun `search supports post form body normalize-space name and wrapper link node`() = runTest {
        val html = """
            <ul>
              <li>
                <div class="entry">
                  <span>   One   Piece  </span>
                  <a href="/play/9">Open</a>
                </div>
              </li>
            </ul>
        """.trimIndent()
        val loader = FakePageLoader { AppResult.Success(html) }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            searchURL = "https://example.com/search?wd=@keyword&page=1",
            searchList = "//ul/li",
            searchName = "normalize-space(.//span)",
            searchResult = "//div[@class='entry']",
            userAgent = "CustomUA/1.0",
            referer = "https://ref.example/",
            usePost = true,
        )

        val result = engine.search(rule, "进击 的巨人")

        val items = assertIs<AppResult.Success<List<RuleSearchItem>>>(result).value
        assertEquals(1, items.size)
        assertEquals("One Piece", items.single().title)
        assertEquals("https://example.com/play/9", items.single().url)

        val request = loader.requests.single()
        assertEquals("https://example.com/search", request.url)
        assertEquals(mapOf("wd" to "进击 的巨人", "page" to "1"), request.formBody)
        assertEquals("CustomUA/1.0", request.headers["User-Agent"])
        assertEquals("https://ref.example/", request.headers["Referer"])
        assertEquals("zh-CN,zh;q=0.9", request.headers["Accept-Language"])
    }

    @Test
    fun `search caps results at thirty and skips blank titles`() = runTest {
        val itemsHtml = buildString {
            append("""<li><a href="/skip" title="   "></a></li>""")
            for (index in 1..35) {
                append("""<li><a href="/play/$index" title="Title $index">x</a></li>""")
            }
        }
        val loader = FakePageLoader { AppResult.Success("<ul>$itemsHtml</ul>") }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            searchList = "//li",
            searchName = "//a/@title",
            searchResult = "//a/@href",
        )

        val items = assertIs<AppResult.Success<List<RuleSearchItem>>>(engine.search(rule, "x")).value

        assertEquals(30, items.size)
        assertEquals("Title 1", items.first().title)
        assertEquals("Title 30", items.last().title)
        assertEquals("https://example.com/play/30", items.last().url)
    }

    @Test
    fun `search propagates loader failure unchanged`() = runTest {
        val loaderError = AppError.Api(502, "bad gateway", ApiErrorKind.Server)
        val loader = FakePageLoader { AppResult.Failure(loaderError) }
        val engine = KazumiXPathEngine(loader)

        val result = engine.search(ruleJson(), "keyword")

        assertEquals(AppResult.Failure(loaderError), result)
        assertEquals(1, loader.requests.size)
    }

    @Test
    fun `search upgrades same host http links to https when base url is https`() = runTest {
        val html = """
            <html><body>
              <div class="modal fade login_modal" id="loginModal"></div>
              <div class="body_content_wrapper">
                <div class="container xcontainer">
                  <section>
                    <div id="search_results_wrapper">
                      <div id="cata_video_list" class="row">
                        <div class="col-md-12">
                          <div class="card cata_video_item">
                            <div class="d-flex">
                              <div class="video_cover">
                                <div class="video_cover_wrapper">
                                  <a href="http://www.agedm.io/detail/20220121" title="孤独摇滚！"><img></a>
                                </div>
                              </div>
                              <div class="card-body">
                                <h5 class="card-title"><a href="http://www.agedm.io/detail/20220121">孤独摇滚！</a></h5>
                              </div>
                            </div>
                          </div>
                        </div>
                      </div>
                    </div>
                  </section>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        val loader = FakePageLoader { AppResult.Success(html) }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            searchURL = "https://www.agedm.io/search?query=@keyword",
            searchList = "//div[2]/div/section/div/div/div/div",
            searchName = "//div/div[2]/h5/a",
            searchResult = "//div/div[2]/h5/a",
            baseURL = "https://www.agedm.io/",
        )

        val items = assertIs<AppResult.Success<List<RuleSearchItem>>>(engine.search(rule, "孤独摇滚！")).value

        assertEquals(
            listOf(RuleSearchItem("孤独摇滚！", "https://www.agedm.io/detail/20220121")),
            items,
        )
    }

    @Test
    fun `search keeps http links when base url is http or the host differs`() = runTest {
        val html = """
            <ul>
              <li><a href="http://www.example.com/detail/1" title="SameHost">SameHost</a></li>
              <li><a href="http://other.example/detail/2" title="OtherHost">OtherHost</a></li>
              <li><a href="http://www.example.com:8080/detail/3" title="CustomPort">CustomPort</a></li>
            </ul>
        """.trimIndent()
        val loader = FakePageLoader { AppResult.Success(html) }
        val engine = KazumiXPathEngine(loader)
        val httpsRule = ruleJson(
            searchURL = "https://www.example.com/search?wd=@keyword",
            searchList = "//li",
            searchName = "//a/@title",
            searchResult = "//a/@href",
            baseURL = "https://www.example.com/",
        )

        val httpsItems = assertIs<AppResult.Success<List<RuleSearchItem>>>(engine.search(httpsRule, "x")).value

        assertEquals(
            listOf(
                "https://www.example.com/detail/1",
                "http://other.example/detail/2",
                "http://www.example.com:8080/detail/3",
            ),
            httpsItems.map { it.url },
        )

        val httpRule = ruleJson(
            searchURL = "http://www.example.com/search?wd=@keyword",
            searchList = "//li",
            searchName = "//a/@title",
            searchResult = "//a/@href",
            baseURL = "http://www.example.com/",
        )

        val httpItems = assertIs<AppResult.Success<List<RuleSearchItem>>>(engine.search(httpRule, "x")).value

        assertEquals(
            listOf(
                "http://www.example.com/detail/1",
                "http://other.example/detail/2",
                "http://www.example.com:8080/detail/3",
            ),
            httpItems.map { it.url },
        )
    }

    @Test
    fun `chapters resolves AGE detail page and upgrades http episode links`() = runTest {
        val html = """
            <html><body>
              <div class="modal fade login_modal" id="loginModal"></div>
              <div class="body_content_wrapper">
                <div class="container xcontainer">
                  <section>
                    <div class="video_detail_wrapper d-flex">
                      <div class="video_detail_left"></div>
                      <div class="video_detail_right">
                        <div class="video_detail_info"></div>
                        <div class="video_detail_playlist_wrapper">
                          <div class="tab-nav"></div>
                          <div class="tab-content">
                            <div class="tab-pane fade show active" id="playlist-source-xigua">
                              <ul>
                                <li><a href="/play/20220121/1/1">第01集</a></li>
                                <li><a href="http://www.agedm.io/play/20220121/1/2">第02集</a></li>
                              </ul>
                            </div>
                            <div class="tab-pane fade" id="playlist-source-hnm3u8">
                              <ul>
                                <li><a href="/play/20220121/2/1">第01集</a></li>
                              </ul>
                            </div>
                          </div>
                        </div>
                      </div>
                    </div>
                  </section>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        val loader = FakePageLoader { AppResult.Success(html) }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            searchURL = "https://www.agedm.io/search?query=@keyword",
            baseURL = "https://www.agedm.io/",
            chapterRoads = "//div[2]/div/section/div/div[2]/div[2]/div[2]/div",
            chapterResult = "//ul/li/a",
        )

        val roads = assertIs<AppResult.Success<List<RuleChapterRoad>>>(
            engine.chapters(rule, "https://www.agedm.io/detail/20220121"),
        ).value

        assertEquals("https://www.agedm.io/detail/20220121", loader.requests.single().url)
        assertEquals(2, roads.size)
        assertEquals(
            listOf(
                RuleChapter("第01集", "https://www.agedm.io/play/20220121/1/1"),
                RuleChapter("第02集", "https://www.agedm.io/play/20220121/1/2"),
            ),
            roads[0].chapters,
        )
        assertEquals(
            listOf(RuleChapter("第01集", "https://www.agedm.io/play/20220121/2/1")),
            roads[1].chapters,
        )
    }

    @Test
    fun `search fails when xpath expression is invalid`() = runTest {
        val loader = FakePageLoader { AppResult.Success("<ul><li></li></ul>") }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(searchList = "//li[", searchName = "//a", searchResult = "//a/@href")

        val result = engine.search(rule, "keyword")

        val error = assertIs<AppError.Parse>(assertIs<AppResult.Failure>(result).error)
        assertEquals("kazumi.search", error.path)
    }

    @Test
    fun `chapters parses multiple roads dedupes links and fills default titles`() = runTest {
        val html = """
            <div class="playlist">
              <div class="road" data-title="线路A">
                <ul>
                  <li><a href="/play/1-1">第1集</a></li>
                  <li><a href="/play/1-1">第1集 重复</a></li>
                  <li><a href="play/1-2"></a></li>
                  <li><a href="javascript:void(0)">广告</a></li>
                  <li><a href="https://other.example/p/1-3"> 第三集 </a></li>
                </ul>
              </div>
              <div class="road">
                <h3>线路B</h3>
                <ul>
                  <li><a href="/play/2-1">EP1</a></li>
                </ul>
              </div>
              <div class="road">
                <span>线路C</span>
                <ul>
                  <li><a href="/play/3-1">EP3</a></li>
                </ul>
              </div>
            </div>
        """.trimIndent()
        val loader = FakePageLoader { AppResult.Success(html) }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            chapterRoads = "//div[@class='playlist']//div[@class='road']",
            chapterResult = "//ul/li/a",
        )

        val roads = assertIs<AppResult.Success<List<RuleChapterRoad>>>(
            engine.chapters(rule, "https://example.com/detail/42.html"),
        ).value

        assertEquals(listOf("线路A", "线路B", "线路C"), roads.map { it.name })
        assertEquals(
            listOf(
                RuleChapter("第1集", "https://example.com/play/1-1"),
                RuleChapter("第2集", "https://example.com/play/1-2"),
                RuleChapter("第三集", "https://other.example/p/1-3"),
            ),
            roads[0].chapters,
        )
        assertEquals(
            listOf(RuleChapter("EP1", "https://example.com/play/2-1")),
            roads[1].chapters,
        )
        assertEquals(
            listOf(RuleChapter("EP3", "https://example.com/play/3-1")),
            roads[2].chapters,
        )

        val request = loader.requests.single()
        assertEquals("https://example.com/detail/42.html", request.url)
        assertEquals(DEFAULT_KAZUMI_USER_AGENT, request.headers["User-Agent"])
        assertEquals("https://example.com/", request.headers["Referer"])
        assertEquals("zh-CN,zh;q=0.9", request.headers["Accept-Language"])
        assertNull(request.formBody)
    }

    @Test
    fun `chapters numbers untitled roads when road nodes contain direct anchors`() = runTest {
        val html = """
            <div class="road">
              <a href="/play/1-1">第1集</a>
              <a href="/play/1-2">第2集</a>
            </div>
            <div class="road">
              <a href="/play/2-1">第1集</a>
            </div>
        """.trimIndent()
        val loader = FakePageLoader { AppResult.Success(html) }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            chapterRoads = "//div[@class='road']",
            chapterResult = "//a",
        )

        val roads = assertIs<AppResult.Success<List<RuleChapterRoad>>>(
            engine.chapters(rule, "https://example.com/detail/1.html"),
        ).value

        assertEquals(listOf("线路1", "线路2"), roads.map { it.name })
        assertEquals(2, roads[0].chapters.size)
        assertEquals(1, roads[1].chapters.size)
    }

    @Test
    fun `chapters treats blank chapterRoads as a single road`() = runTest {
        val html = """
            <div id="list">
              <a href="/ep/1">第1集</a>
              <a href="/ep/2"></a>
              <a href="/ep/1">重复</a>
              <a href="javascript:;">广告</a>
            </div>
        """.trimIndent()
        val loader = FakePageLoader { AppResult.Success(html) }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            chapterRoads = "",
            chapterResult = "//div[@id='list']//a",
        )

        val roads = assertIs<AppResult.Success<List<RuleChapterRoad>>>(
            engine.chapters(rule, "https://example.com/detail/1.html"),
        ).value

        assertEquals(1, roads.size)
        assertEquals("线路1", roads.single().name)
        assertEquals(
            listOf(
                RuleChapter("第1集", "https://example.com/ep/1"),
                RuleChapter("第2集", "https://example.com/ep/2"),
            ),
            roads.single().chapters,
        )
    }

    @Test
    fun `chapters fails with not found message when every link is invalid`() = runTest {
        val html = """<div class="road"><a href="javascript:void(0)">广告</a><a href="">空</a></div>"""
        val loader = FakePageLoader { AppResult.Success(html) }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            chapterRoads = "//div[@class='road']",
            chapterResult = "//a",
        )

        val result = engine.chapters(rule, "https://example.com/detail/1.html")

        val error = assertIs<AppError.Parse>(assertIs<AppResult.Failure>(result).error)
        assertEquals("kazumi.chapters", error.path)
        assertEquals("未找到剧集", error.cause)
    }

    @Test
    fun `chapters caps each road at three hundred episodes`() = runTest {
        val links = buildString {
            for (index in 1..305) {
                append("""<a href="/ep/$index">第${index}集</a>""")
            }
        }
        val loader = FakePageLoader { AppResult.Success("""<div class="road">$links</div>""") }
        val engine = KazumiXPathEngine(loader)
        val rule = ruleJson(
            chapterRoads = "//div[@class='road']",
            chapterResult = "//a",
        )

        val roads = assertIs<AppResult.Success<List<RuleChapterRoad>>>(
            engine.chapters(rule, "https://example.com/detail/1.html"),
        ).value

        val chapters = roads.single().chapters
        assertEquals(300, chapters.size)
        assertEquals("第300集", chapters.last().title)
        assertEquals("https://example.com/ep/300", chapters.last().url)
    }

    @Test
    fun `chapters propagates loader failure unchanged`() = runTest {
        val loaderError = AppError.Api(500, "server error", ApiErrorKind.Server)
        val loader = FakePageLoader { AppResult.Failure(loaderError) }
        val engine = KazumiXPathEngine(loader)

        val result = engine.chapters(ruleJson(), "https://example.com/detail/1.html")

        assertEquals(AppResult.Failure(loaderError), result)
        assertEquals(1, loader.requests.size)
    }

    @Test
    fun `chapters rejects non http detail url without loading a page`() = runTest {
        val loader = FakePageLoader { AppResult.Success("") }
        val engine = KazumiXPathEngine(loader)

        val result = engine.chapters(ruleJson(), "file:///tmp/detail.html")

        assertTrue(result is AppResult.Failure)
        assertTrue(loader.requests.isEmpty())
    }
}
