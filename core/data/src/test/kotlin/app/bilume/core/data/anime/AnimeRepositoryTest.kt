package app.bilume.core.data.anime

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.data.support.TestDispatcherProvider
import app.bilume.core.database.BilumeDatabase
import app.bilume.core.database.entity.AnimeFollowEntity
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.RuleChapter
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import app.bilume.core.model.SearchItem
import app.bilume.core.model.SearchResult
import app.bilume.core.model.SearchType
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoStat
import app.bilume.core.model.VideoSummary
import app.bilume.core.network.anime.AnimeRuleFetcher
import app.bilume.core.network.anime.BangumiEndpoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.MessageDigest
import java.util.Collections
import kotlin.test.assertIs

private class FakeBangumiEndpoint : BangumiEndpoint {
    val searchCalls = ArrayList<Pair<String, Int>>()
    val detailCalls = ArrayList<Long>()
    var searchResult: AppResult<List<AnimeSubject>> = AppResult.Success(emptyList())
    var calendarResult: AppResult<List<AnimeCalendarDay>> = AppResult.Success(emptyList())
    var detailResult: AppResult<AnimeSubjectDetail> =
        AppResult.Failure(AppError.Unknown(IllegalStateException("未设置详情结果")))

    override suspend fun searchSubjects(keyword: String, limit: Int): AppResult<List<AnimeSubject>> {
        searchCalls += keyword to limit
        return searchResult
    }

    override suspend fun calendar(): AppResult<List<AnimeCalendarDay>> = calendarResult

    override suspend fun subjectDetail(subjectId: Long): AppResult<AnimeSubjectDetail> {
        detailCalls += subjectId
        return detailResult
    }
}

private class FakeAnimeRuleEngine : AnimeRuleEngine {
    val searchCalls = Collections.synchronizedList(ArrayList<String>())
    val chapterCalls = Collections.synchronizedList(ArrayList<String>())
    var searchHandler: suspend (String) -> AppResult<List<RuleSearchItem>> =
        { AppResult.Success(emptyList()) }
    var chapterHandler: suspend (String) -> AppResult<List<RuleChapterRoad>> =
        { AppResult.Success(emptyList()) }

    override suspend fun search(ruleJson: String, keyword: String): AppResult<List<RuleSearchItem>> {
        searchCalls += keyword
        return searchHandler(keyword)
    }

    override suspend fun chapters(ruleJson: String, detailUrl: String): AppResult<List<RuleChapterRoad>> {
        chapterCalls += detailUrl
        return chapterHandler(detailUrl)
    }
}

private class FakeAnimeRuleFetcher : AnimeRuleFetcher {
    val calls = ArrayList<String>()
    var handler: (String) -> AppResult<String> = { AppResult.Success(it) }

    override suspend fun fetch(url: String): AppResult<String> {
        calls += url
        return handler(url)
    }
}

private class FakeAnimeDanmakuPort : AnimeDanmakuPort {
    val searchCalls = Collections.synchronizedList(ArrayList<String>())
    val cidCalls = Collections.synchronizedList(ArrayList<String>())
    val segmentCalls = Collections.synchronizedList(ArrayList<Pair<Long, Int>>())
    var searchHandler: suspend (String) -> AppResult<SearchResult> = { keyword ->
        AppResult.Success(SearchResult(keyword = keyword, type = SearchType.Video))
    }
    var cidHandler: suspend (String) -> AppResult<Long> = { AppResult.Success(0L) }
    var segmentHandler: suspend (Long, Int) -> AppResult<DanmakuSegment> = { cid, segmentIndex ->
        AppResult.Success(DanmakuSegment(cid, segmentIndex, emptyList(), 0L))
    }

    override suspend fun searchVideos(keyword: String): AppResult<SearchResult> {
        searchCalls += keyword
        return searchHandler(keyword)
    }

    override suspend fun videoCid(bvid: String): AppResult<Long> {
        cidCalls += bvid
        return cidHandler(bvid)
    }

    override suspend fun loadSegment(cid: Long, segmentIndex: Int): AppResult<DanmakuSegment> {
        segmentCalls += cid to segmentIndex
        return segmentHandler(cid, segmentIndex)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnimeRepositoryTest {
    private lateinit var database: BilumeDatabase
    private lateinit var bangumi: FakeBangumiEndpoint
    private lateinit var engine: FakeAnimeRuleEngine
    private lateinit var fetcher: FakeAnimeRuleFetcher
    private lateinit var danmakuPort: FakeAnimeDanmakuPort
    private var nowMs: Long = 1_700_000_000_000L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, BilumeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        bangumi = FakeBangumiEndpoint()
        engine = FakeAnimeRuleEngine()
        fetcher = FakeAnimeRuleFetcher()
        danmakuPort = FakeAnimeDanmakuPort()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun repository(
        dispatchers: DispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher()),
        db: BilumeDatabase? = database,
    ): AnimeRepository = AnimeRepository(
        bangumiEndpoint = bangumi,
        ruleEngine = engine,
        ruleFetcher = fetcher,
        danmaku = danmakuPort,
        database = db,
        dispatchers = dispatchers,
        clockMs = { nowMs },
    )

    private fun subject(id: Long, name: String = "进击的巨人"): AnimeSubject = AnimeSubject(
        id = id,
        name = name,
        nameCn = name,
        summary = "摘要",
        coverUrl = "https://img.example/$id.jpg",
        rating = 9.1,
        rank = 1,
        tags = listOf("热血", "奇幻"),
        totalEpisodes = 25,
        airDate = "2013-04-07",
        airWeekday = 7,
    )

    private fun video(
        bvid: String,
        cid: Long = 0L,
        title: String,
        upName: String = "UP",
        viewCount: Long = 0L,
    ): VideoSummary = VideoSummary(
        bvid = bvid,
        cid = cid,
        title = title,
        up = UserSummary(mid = 1L, name = upName),
        stat = VideoStat(viewCount = viewCount),
    )

    private fun searchResult(keyword: String, items: List<SearchItem>): SearchResult =
        SearchResult(keyword = keyword, type = SearchType.Video, items = items)

    private fun road(name: String, vararg chapters: Pair<String, String>): RuleChapterRoad =
        RuleChapterRoad(name = name, chapters = chapters.map { RuleChapter(it.first, it.second) })

    private fun expectedRuleId(name: String, baseUrl: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$name|$baseUrl".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }.take(16)
    }

    // region Bangumi

    @Test
    fun searchSubjects_blankReturnsEmptyWithoutCallingEndpoint() = runTest {
        val repo = repository()
        val result = repo.searchSubjects("   ")
        assertEquals(AppResult.Success(emptyList<AnimeSubject>()), result)
        assertTrue(bangumi.searchCalls.isEmpty())

        val subjects = listOf(subject(1L), subject(2L))
        bangumi.searchResult = AppResult.Success(subjects)
        val found = repo.searchSubjects(" 进击的巨人 ", limit = 5)
        assertEquals(AppResult.Success(subjects), found)
        assertEquals(listOf("进击的巨人" to 5), bangumi.searchCalls)
    }

    @Test
    fun searchSubjects_passesEndpointFailureThrough() = runTest {
        bangumi.searchResult = AppResult.Failure(AppError.Timeout)
        assertEquals(AppResult.Failure(AppError.Timeout), repository().searchSubjects("番剧"))
    }

    @Test
    fun calendar_passesEndpointResultThrough() = runTest {
        val days = listOf(
            AnimeCalendarDay(weekday = 7, label = "周日", subjects = listOf(subject(1L))),
        )
        bangumi.calendarResult = AppResult.Success(days)
        assertEquals(AppResult.Success(days), repository().calendar())

        bangumi.calendarResult = AppResult.Failure(AppError.NetworkUnavailable)
        assertEquals(AppResult.Failure(AppError.NetworkUnavailable), repository().calendar())
    }

    @Test
    fun subjectDetail_rejectsNonPositiveId_andPassesThroughValidId() = runTest {
        val repo = repository()
        assertTrue(repo.subjectDetail(0L) is AppResult.Failure)
        assertTrue(repo.subjectDetail(-3L) is AppResult.Failure)
        assertTrue(bangumi.detailCalls.isEmpty())

        val detail = AnimeSubjectDetail(
            subject = subject(42L),
            episodes = listOf(AnimeEpisode(id = 4201L, subjectId = 42L, sort = 1.0, title = "第一话")),
        )
        bangumi.detailResult = AppResult.Success(detail)
        assertEquals(AppResult.Success(detail), repo.subjectDetail(42L))
        assertEquals(listOf(42L), bangumi.detailCalls)

        bangumi.detailResult = AppResult.Failure(AppError.Http(404))
        assertEquals(AppResult.Failure(AppError.Http(404)), repo.subjectDetail(43L))
    }

    // endregion

    // region Follow

    @Test
    fun toggleFollow_addsThenCancels_andObserveReflectsState() = runTest {
        val repo = repository()
        val anime = subject(100L)

        assertTrue(repo.observeFollowed().first().isEmpty())
        assertTrue(repo.observeFollowedIds().first().isEmpty())

        assertEquals(AppResult.Success(true), repo.toggleFollow(anime))

        val followed = repo.observeFollowed().first()
        assertEquals(1, followed.size)
        assertEquals(anime, followed.first().subject)
        assertEquals(1_700_000_000L, followed.first().followedAtSec)
        assertEquals("", followed.first().lastEpisodeLabel)
        assertEquals(1_700_000_000L, followed.first().updatedAtSec)
        assertEquals(setOf(100L), repo.observeFollowedIds().first())

        assertEquals(AppResult.Success(false), repo.toggleFollow(anime))
        assertTrue(repo.observeFollowed().first().isEmpty())
        assertTrue(repo.observeFollowedIds().first().isEmpty())
    }

    @Test
    fun recordWatched_updatesOnlyFollowedSubject() = runTest {
        val repo = repository()
        val anime = subject(100L)
        val other = subject(200L, name = "另一部番剧")

        assertEquals(AppResult.Success(Unit), repo.recordWatched(other, "第1话"))
        assertNull(database.animeFollowDao().find(200L))

        assertEquals(AppResult.Success(true), repo.toggleFollow(anime))
        nowMs += 60_000L
        assertEquals(AppResult.Success(Unit), repo.recordWatched(anime, "第3话"))

        val followed = repo.observeFollowed().first().single()
        assertEquals(anime, followed.subject)
        assertEquals(1_700_000_000L, followed.followedAtSec)
        assertEquals("第3话", followed.lastEpisodeLabel)
        assertEquals(1_700_000_060L, followed.updatedAtSec)
        assertNull(database.animeFollowDao().find(200L))
    }

    @Test
    fun observeFollowed_skipsCorruptPayloadAndDefaultsMissingFields() = runTest {
        database.animeFollowDao().upsert(
            AnimeFollowEntity(bgmId = 5L, payload = "not-json", followedAtSec = 1L, updatedAtSec = 1L),
        )
        database.animeFollowDao().upsert(
            AnimeFollowEntity(
                bgmId = 6L,
                payload = """{"id":6}""",
                followedAtSec = 2L,
                lastEpisodeLabel = "第2话",
                updatedAtSec = 3L,
            ),
        )

        val followed = repository().observeFollowed().first()
        assertEquals(listOf(6L), followed.map { it.subject.id })
        val item = followed.single()
        assertEquals("", item.subject.name)
        assertEquals("", item.subject.nameCn)
        assertNull(item.subject.rating)
        assertTrue(item.subject.tags.isEmpty())
        assertEquals("第2话", item.lastEpisodeLabel)
        assertEquals(setOf(6L), repository().observeFollowedIds().first())
    }

    // endregion

    // region Rules

    @Test
    fun importRule_jsonParsesPersistsAndUsesExpectedId() = runTest {
        val repo = repository()
        val rule = assertIs<AppResult.Success<AnimeRule>>(repo.importRule("  $RULE_JSON  ")).value

        assertEquals(expectedRuleId("测试规则", "https://example.com/"), rule.id)
        assertEquals("测试规则", rule.name)
        assertEquals("1.2", rule.version)
        assertEquals("作者甲", rule.author)
        assertEquals("https://example.com/", rule.baseUrl)
        assertTrue(rule.enabled)
        assertEquals(1_700_000_000L, rule.updatedAtSec)
        assertEquals(RULE_JSON, rule.rawJson)
        assertTrue(fetcher.calls.isEmpty())
        assertEquals(listOf(rule), repo.observeRules().first())
    }

    @Test
    fun importRule_urlFetchesThenParses_andFetchFailurePassesThrough() = runTest {
        val repo = repository()
        fetcher.handler = { AppResult.Success(RULE_JSON) }

        val rule = assertIs<AppResult.Success<AnimeRule>>(
            repo.importRule("  https://rules.example/rule.json  "),
        ).value
        assertEquals(listOf("https://rules.example/rule.json"), fetcher.calls)
        assertEquals("测试规则", rule.name)
        assertEquals(expectedRuleId("测试规则", "https://example.com/"), rule.id)

        fetcher.handler = { AppResult.Failure(AppError.NetworkUnavailable) }
        assertEquals(
            AppResult.Failure(AppError.NetworkUnavailable),
            repo.importRule("https://rules.example/other.json"),
        )
        assertEquals(1, repo.observeRules().first().size)
    }

    @Test
    fun importRule_invalidInputsReturnChineseFailures() = runTest {
        val repo = repository()

        assertImportFailure(repo.importRule("   "), "规则内容为空")

        val missingField = """{"name":"缺字段规则","searchURL":"https://x/","searchList":"//a",""" +
            """"searchName":"//b","searchResult":"//c"}"""
        assertImportFailure(repo.importRule(missingField), "chapterResult")

        assertImportFailure(repo.importRule("这不是 JSON"), "规则格式无效")
        assertTrue(repo.observeRules().first().isEmpty())
        assertTrue(fetcher.calls.isEmpty())
    }

    private fun assertImportFailure(result: AppResult<AnimeRule>, expectedText: String) {
        val failure = assertIs<AppResult.Failure>(result)
        val error = assertIs<AppError.Unknown>(failure.error)
        val cause = assertIs<IllegalArgumentException>(error.cause)
        val message = cause.message.orEmpty()
        assertTrue("实际信息: $message", message.contains(expectedText))
    }

    @Test
    fun importRule_reimportPreservesEnabledFlag() = runTest {
        val repo = repository()
        val first = assertIs<AppResult.Success<AnimeRule>>(repo.importRule(RULE_JSON)).value
        assertEquals(AppResult.Success(Unit), repo.setRuleEnabled(first.id, false))

        nowMs += 5_000L
        val second = assertIs<AppResult.Success<AnimeRule>>(repo.importRule(RULE_JSON_V2)).value
        assertEquals(first.id, second.id)
        assertEquals("2.0", second.version)
        assertEquals("作者乙", second.author)
        assertFalse(second.enabled)
        assertEquals(RULE_JSON_V2, second.rawJson)
        assertEquals(1_700_000_005L, second.updatedAtSec)

        val rules = repo.observeRules().first()
        assertEquals(listOf(second), rules)
    }

    @Test
    fun setRuleEnabled_andDeleteRule_updateStoredRow() = runTest {
        val repo = repository()
        val rule = assertIs<AppResult.Success<AnimeRule>>(repo.importRule(RULE_JSON)).value

        assertEquals(AppResult.Success(Unit), repo.setRuleEnabled(rule.id, false))
        assertFalse(repo.observeRules().first().single().enabled)
        assertEquals(AppResult.Success(Unit), repo.setRuleEnabled(rule.id, true))
        assertTrue(repo.observeRules().first().single().enabled)

        assertEquals(AppResult.Success(Unit), repo.deleteRule(rule.id))
        assertTrue(repo.observeRules().first().isEmpty())
        assertEquals(AppResult.Success(Unit), repo.deleteRule("missing"))
    }

    @Test
    fun nullDatabase_returnsEmptyFlowsAndFailsWrites() = runTest {
        val repo = repository(db = null)
        val anime = subject(1L)

        assertTrue(repo.observeFollowed().first().isEmpty())
        assertTrue(repo.observeFollowedIds().first().isEmpty())
        assertTrue(repo.observeRules().first().isEmpty())
        assertTrue(repo.toggleFollow(anime) is AppResult.Failure)
        assertEquals(AppResult.Success(Unit), repo.recordWatched(anime, "第1话"))
        assertTrue(repo.importRule(RULE_JSON) is AppResult.Failure)
        assertTrue(repo.setRuleEnabled("id", true) is AppResult.Failure)
        assertTrue(repo.deleteRule("id") is AppResult.Failure)
    }

    // endregion

    // region findPlayOptions

    @Test
    fun findPlayOptions_prefersNumericEpisodeAcrossRoadsAndSites_dedupesUrls() = runTest {
        val repo = repository()
        val rule = AnimeRule(id = "rule-1", name = "测试线路", rawJson = "{}")

        engine.searchHandler = { keyword ->
            when (keyword) {
                "空结果标题" -> AppResult.Success(emptyList())
                "番剧" -> AppResult.Success(
                    listOf(
                        RuleSearchItem("番剧 第一季", "https://site/a"),
                        RuleSearchItem("番剧 第二季", "https://site/b"),
                        RuleSearchItem("无关视频", "https://site/c"),
                    ),
                )
                else -> AppResult.Failure(AppError.Unknown(IllegalStateException("意外关键词: $keyword")))
            }
        }
        engine.chapterHandler = { url ->
            when (url) {
                "https://site/a" -> AppResult.Success(
                    listOf(
                        road(
                            "线路一",
                            "第3话" to "https://play/3-a",
                            "第3话 备用" to "https://play/3-a",
                            "第1话" to "https://play/1",
                        ),
                        road("线路二", "E3" to "https://play/3-b"),
                    ),
                )
                "https://site/b" -> AppResult.Success(
                    listOf(road("线路一", "第3集" to "https://play/3-c")),
                )
                else -> AppResult.Failure(AppError.Unknown(IllegalStateException("不应抓取: $url")))
            }
        }

        val result = repo.findPlayOptions(
            rule = rule,
            titles = listOf("空结果标题", "番剧"),
            episodeSort = 3.0,
            episodeTitle = "第3话",
        )
        val options = assertIs<AppResult.Success<List<RulePlayOption>>>(result).value

        assertEquals(listOf("空结果标题", "番剧"), engine.searchCalls)
        assertEquals(listOf("https://site/a", "https://site/b"), engine.chapterCalls)
        assertEquals(
            listOf("https://play/3-a", "https://play/3-c", "https://play/3-b"),
            options.map { it.pageUrl },
        )
        val first = options.first()
        assertEquals("rule-1", first.ruleId)
        assertEquals("测试线路", first.ruleName)
        assertEquals("番剧 第一季", first.matchedTitle)
        assertEquals("线路一", first.roadName)
        assertEquals("第3话", first.chapterTitle)
        assertEquals(setOf("番剧 第一季", "番剧 第二季"), options.map { it.matchedTitle }.toSet())
        assertEquals("线路二", options.last().roadName)
        assertTrue(options.none { it.chapterTitle == "第1话" })
    }

    @Test
    fun findPlayOptions_fallsBackToTitleSimilarityWhenNoNumericMatch() = runTest {
        val repo = repository()
        val rule = AnimeRule(id = "rule-1", name = "测试线路", rawJson = "{}")

        engine.searchHandler = { AppResult.Success(listOf(RuleSearchItem("番剧", "https://site/a"))) }
        engine.chapterHandler = {
            AppResult.Success(
                listOf(
                    road(
                        "线路一",
                        "SP 总集篇" to "https://play/sp",
                        "幕后花絮" to "https://play/extra",
                    ),
                ),
            )
        }

        val result = repo.findPlayOptions(
            rule = rule,
            titles = listOf("番剧"),
            episodeSort = 3.0,
            episodeTitle = "总集篇",
        )
        val options = assertIs<AppResult.Success<List<RulePlayOption>>>(result).value
        assertEquals(listOf("SP 总集篇"), options.map { it.chapterTitle })
        assertEquals("https://play/sp", options.single().pageUrl)
    }

    @Test
    fun findPlayOptions_emptySearchOrEmptyChaptersReturnsEmptyList() = runTest {
        val repo = repository()
        val rule = AnimeRule(id = "rule-1", name = "测试线路", rawJson = "{}")

        engine.searchHandler = { AppResult.Success(emptyList()) }
        val noResults = repo.findPlayOptions(rule, listOf("番剧"), 3.0, "第3话")
        assertEquals(AppResult.Success(emptyList<RulePlayOption>()), noResults)
        assertTrue(engine.chapterCalls.isEmpty())

        engine.searchHandler = { AppResult.Success(listOf(RuleSearchItem("番剧", "https://site/a"))) }
        engine.chapterHandler = { AppResult.Success(emptyList()) }
        val noChapters = repo.findPlayOptions(rule, listOf("番剧"), 3.0, "第3话")
        assertEquals(AppResult.Success(emptyList<RulePlayOption>()), noChapters)

        val blankTitles = repo.findPlayOptions(rule, listOf("  "), 3.0, "第3话")
        assertEquals(AppResult.Success(emptyList<RulePlayOption>()), blankTitles)
    }

    @Test
    fun findPlayOptions_continuesOnChapterFailure_andReturnsLastErrorWhenAllFail() = runTest {
        val repo = repository()
        val rule = AnimeRule(id = "rule-1", name = "测试线路", rawJson = "{}")
        engine.searchHandler = {
            AppResult.Success(
                listOf(
                    RuleSearchItem("番剧 第一季", "https://site/a"),
                    RuleSearchItem("番剧 第二季", "https://site/b"),
                ),
            )
        }

        engine.chapterHandler = { url ->
            if (url == "https://site/a") {
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Success(listOf(road("线路一", "第3话" to "https://play/3")))
            }
        }
        val partial = repo.findPlayOptions(rule, listOf("番剧"), 3.0, "第3话")
        val options = assertIs<AppResult.Success<List<RulePlayOption>>>(partial).value
        assertEquals(listOf("https://play/3"), options.map { it.pageUrl })
        assertEquals("番剧 第二季", options.single().matchedTitle)

        engine.chapterHandler = { url ->
            if (url == "https://site/a") {
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Failure(AppError.Timeout)
            }
        }
        val allFailed = repo.findPlayOptions(rule, listOf("番剧"), 3.0, "第3话")
        assertEquals(AppResult.Failure(AppError.Timeout), allFailed)
    }

    @Test
    fun findPlayOptions_fetchesChaptersConcurrently_preservingSiteOrder() = runTest {
        val repo = repository()
        val rule = AnimeRule(id = "rule-1", name = "测试线路", rawJson = "{}")
        engine.searchHandler = {
            AppResult.Success(
                listOf(
                    RuleSearchItem("番剧 第一季", "https://site/a"),
                    RuleSearchItem("番剧 第二季", "https://site/b"),
                ),
            )
        }
        val gates = mapOf(
            "https://site/a" to CompletableDeferred<List<RuleChapterRoad>>(),
            "https://site/b" to CompletableDeferred<List<RuleChapterRoad>>(),
        )
        val started = Collections.synchronizedList(ArrayList<String>())
        val allStarted = CompletableDeferred<Unit>()
        engine.chapterHandler = { url ->
            started += url
            if (started.size == 2) allStarted.complete(Unit)
            AppResult.Success(gates.getValue(url).await())
        }

        val lookup = async { repo.findPlayOptions(rule, listOf("番剧"), 3.0, "第3话") }
        withTimeout(1_000L) { allStarted.await() }
        gates.getValue("https://site/b")
            .complete(listOf(road("线路一", "第3话" to "https://play/b-3")))
        gates.getValue("https://site/a")
            .complete(listOf(road("线路一", "第3话" to "https://play/a-3")))

        val result = lookup.await()
        val options = assertIs<AppResult.Success<List<RulePlayOption>>>(result).value
        assertEquals(listOf("https://play/a-3", "https://play/b-3"), options.map { it.pageUrl })
        assertEquals(setOf("https://site/a", "https://site/b"), started.toSet())
        assertEquals(2, engine.chapterCalls.size)
        assertEquals(setOf("https://site/a", "https://site/b"), engine.chapterCalls.toSet())
    }

    @Test
    fun findPlayOptions_concurrentFailuresKeepLastErrorOrPartialSuccess() = runTest {
        val repo = repository()
        val rule = AnimeRule(id = "rule-1", name = "测试线路", rawJson = "{}")
        engine.searchHandler = {
            AppResult.Success(
                listOf(
                    RuleSearchItem("番剧 第一季", "https://site/a"),
                    RuleSearchItem("番剧 第二季", "https://site/b"),
                ),
            )
        }
        var gates = mapOf(
            "https://site/a" to CompletableDeferred<AppResult<List<RuleChapterRoad>>>(),
            "https://site/b" to CompletableDeferred<AppResult<List<RuleChapterRoad>>>(),
        )
        var allStarted = CompletableDeferred<Unit>()
        var startedCount = 0
        engine.chapterHandler = { url ->
            startedCount += 1
            if (startedCount == gates.size) allStarted.complete(Unit)
            gates.getValue(url).await()
        }

        val partial = async { repo.findPlayOptions(rule, listOf("番剧"), 3.0, "第3话") }
        withTimeout(1_000L) { allStarted.await() }
        gates.getValue("https://site/b").complete(
            AppResult.Success(listOf(road("线路一", "第3话" to "https://play/b-3"))),
        )
        gates.getValue("https://site/a").complete(AppResult.Failure(AppError.NetworkUnavailable))
        val partialOptions = assertIs<AppResult.Success<List<RulePlayOption>>>(partial.await()).value
        assertEquals(listOf("https://play/b-3"), partialOptions.map { it.pageUrl })

        gates = mapOf(
            "https://site/a" to CompletableDeferred<AppResult<List<RuleChapterRoad>>>(),
            "https://site/b" to CompletableDeferred<AppResult<List<RuleChapterRoad>>>(),
        )
        allStarted = CompletableDeferred()
        startedCount = 0
        val allFailed = async { repo.findPlayOptions(rule, listOf("番剧"), 3.0, "第3话") }
        withTimeout(1_000L) { allStarted.await() }
        gates.getValue("https://site/b").complete(AppResult.Failure(AppError.Http(500)))
        gates.getValue("https://site/a").complete(AppResult.Failure(AppError.Timeout))
        assertEquals(AppResult.Failure(AppError.Http(500)), allFailed.await())
    }

    @Test
    fun findPlayOptions_allSearchFailuresReturnLastError() = runTest {
        val repo = repository()
        val rule = AnimeRule(id = "rule-1", name = "测试线路", rawJson = "{}")
        var calls = 0
        engine.searchHandler = {
            calls += 1
            if (calls == 1) AppResult.Failure(AppError.Timeout) else AppResult.Failure(AppError.Http(500))
        }

        val result = repo.findPlayOptions(rule, listOf("标题一", "标题二"), 3.0, "第3话")
        assertEquals(AppResult.Failure(AppError.Http(500)), result)
        assertEquals(listOf("标题一", "标题二"), engine.searchCalls)
    }

    @Test
    fun findPlayOptions_capsResultsAtEight() = runTest {
        val repo = repository()
        val rule = AnimeRule(id = "rule-1", name = "测试线路", rawJson = "{}")
        engine.searchHandler = { AppResult.Success(listOf(RuleSearchItem("番剧", "https://site/a"))) }
        val chapters = (1..12).map { index -> "第3话 线路$index" to "https://play/$index" }
        engine.chapterHandler = { AppResult.Success(listOf(road("线路一", *chapters.toTypedArray()))) }

        val result = repo.findPlayOptions(rule, listOf("番剧"), 3.0, "第3话")
        val options = assertIs<AppResult.Success<List<RulePlayOption>>>(result).value
        assertEquals(8, options.size)
        assertEquals(8, options.map { it.pageUrl }.toSet().size)
    }

    @Test
    fun episodeNumberPatterns_extractExpectedValues() {
        assertEquals(3.0, AnimeRepository.extractEpisodeNumber("第3话 标题"))
        assertEquals(12.0, AnimeRepository.extractEpisodeNumber("第 12 集"))
        assertEquals(4.0, AnimeRepository.extractEpisodeNumber("EP04"))
        assertEquals(5.0, AnimeRepository.extractEpisodeNumber("E 5"))
        assertEquals(6.0, AnimeRepository.extractEpisodeNumber("【6】"))
        assertEquals(7.0, AnimeRepository.extractEpisodeNumber("07"))
        assertEquals(12.5, AnimeRepository.extractEpisodeNumber("第12.5话"))
        assertNull(AnimeRepository.extractEpisodeNumber("总集篇"))
    }

    // endregion

    // region matchDanmaku

    @Test
    fun matchDanmaku_scoresSorts_dropsIrrelevant_andFallsBackToVideoCid() = runTest {
        val repo = repository()
        danmakuPort.searchHandler = { keyword ->
            assertEquals("番剧 第3集", keyword)
            AppResult.Success(
                searchResult(
                    keyword = keyword,
                    items = listOf(
                        SearchItem.Video(
                            video(
                                bvid = "BV_LOW",
                                cid = 111L,
                                title = "番剧 第3集 完整版",
                                upName = "UP-A",
                                viewCount = 100L,
                            ),
                        ),
                        SearchItem.Video(
                            video(
                                bvid = "BV_HIGH",
                                cid = 0L,
                                title = "番剧 第3集",
                                upName = "UP-B",
                                viewCount = 5_000L,
                            ),
                        ),
                        SearchItem.Video(
                            video(
                                bvid = "BV_OTHER",
                                cid = 333L,
                                title = "完全无关的视频",
                                upName = "UP-C",
                                viewCount = 999_999L,
                            ),
                        ),
                        SearchItem.User(user = UserSummary(mid = 9L, name = "用户")),
                    ),
                ),
            )
        }
        danmakuPort.cidHandler = { bvid ->
            if (bvid == "BV_HIGH") AppResult.Success(222L) else AppResult.Success(999L)
        }

        val result = repo.matchDanmaku("番剧", "第3集")
        val candidates = assertIs<AppResult.Success<List<DanmakuCandidate>>>(result).value

        assertEquals(listOf("番剧 第3集"), danmakuPort.searchCalls)
        assertEquals(listOf("BV_HIGH"), danmakuPort.cidCalls)
        assertEquals(listOf("BV_HIGH", "BV_LOW"), candidates.map { it.bvid })
        val top = candidates.first()
        assertEquals(222L, top.cid)
        assertEquals("番剧 第3集", top.title)
        assertEquals("UP-B", top.author)
        assertEquals(5_000L, top.viewCount)
        assertTrue(top.score > candidates[1].score)
        assertEquals(111L, candidates[1].cid)
        assertEquals("UP-A", candidates[1].author)
        assertEquals(100L, candidates[1].viewCount)
        assertTrue(candidates.none { it.bvid == "BV_OTHER" })
        assertTrue(candidates.all { it.score > 0.0 })
    }

    @Test
    fun matchDanmaku_fallsBackToSubjectOnlyWhenFirstSearchEmpty() = runTest {
        val repo = repository()
        danmakuPort.searchHandler = { keyword ->
            if (keyword == "番剧 第99集") {
                AppResult.Success(searchResult(keyword, emptyList()))
            } else {
                AppResult.Success(
                    searchResult(
                        keyword,
                        listOf(
                            SearchItem.Video(
                                video(bvid = "BV1", cid = 55L, title = "番剧 合集", upName = "UP", viewCount = 10L),
                            ),
                        ),
                    ),
                )
            }
        }

        val result = repo.matchDanmaku("番剧", "第99集")
        val candidates = assertIs<AppResult.Success<List<DanmakuCandidate>>>(result).value
        assertEquals(listOf("番剧 第99集", "番剧"), danmakuPort.searchCalls)
        assertEquals(listOf(55L), candidates.map { it.cid })
    }

    @Test
    fun matchDanmaku_blankSubjectReturnsEmptyWithoutSearch() = runTest {
        val result = repository().matchDanmaku("   ", "第3集")
        assertEquals(AppResult.Success(emptyList<DanmakuCandidate>()), result)
        assertTrue(danmakuPort.searchCalls.isEmpty())
    }

    @Test
    fun matchDanmaku_searchAndCidFailuresPassThrough() = runTest {
        val repo = repository()
        danmakuPort.searchHandler = { AppResult.Failure(AppError.Timeout) }
        assertEquals(AppResult.Failure(AppError.Timeout), repo.matchDanmaku("番剧", "第3集"))

        danmakuPort.searchHandler = { keyword ->
            AppResult.Success(
                searchResult(
                    keyword,
                    listOf(
                        SearchItem.Video(video(bvid = "BV1", cid = 0L, title = "番剧 第3集", viewCount = 1L)),
                    ),
                ),
            )
        }
        danmakuPort.cidHandler = { AppResult.Failure(AppError.NetworkUnavailable) }
        assertEquals(
            AppResult.Failure(AppError.NetworkUnavailable),
            repo.matchDanmaku("番剧", "第3集"),
        )
    }

    @Test
    fun matchDanmaku_emptyResultReturnsEmptyList() = runTest {
        val repo = repository()
        val result = repo.matchDanmaku("番剧", "第3集")
        assertEquals(AppResult.Success(emptyList<DanmakuCandidate>()), result)
        assertEquals(listOf("番剧 第3集", "番剧"), danmakuPort.searchCalls)
    }

    @Test
    fun matchDanmaku_resolvesFiveCidsConcurrentlyAndKeepsRankedOrder() = runTest {
        val repo = repository()
        val bvids = (1..5).map { "BV$it" }
        danmakuPort.searchHandler = { keyword ->
            AppResult.Success(
                searchResult(
                    keyword = keyword,
                    items = bvids.mapIndexed { index, bvid ->
                        SearchItem.Video(
                            video(
                                bvid = bvid,
                                cid = 0L,
                                title = "番剧 第3集",
                                upName = "UP-$bvid",
                                viewCount = (5 - index) * 1_000L,
                            ),
                        )
                    },
                ),
            )
        }
        val gates = bvids.associateWith { CompletableDeferred<Long>() }
        val started = Collections.synchronizedList(ArrayList<String>())
        val allStarted = CompletableDeferred<Unit>()
        danmakuPort.cidHandler = { bvid ->
            started += bvid
            if (started.size == bvids.size) allStarted.complete(Unit)
            AppResult.Success(gates.getValue(bvid).await())
        }

        val lookup = async { repo.matchDanmaku("番剧", "第3集") }
        withTimeout(1_000L) { allStarted.await() }
        for (bvid in bvids.reversed()) {
            gates.getValue(bvid).complete(bvid.removePrefix("BV").toLong() + 100L)
        }

        val result = lookup.await()
        val candidates = assertIs<AppResult.Success<List<DanmakuCandidate>>>(result).value
        assertEquals(bvids, candidates.map { it.bvid })
        assertEquals(listOf(101L, 102L, 103L, 104L, 105L), candidates.map { it.cid })
        assertEquals(bvids.toSet(), started.toSet())
        assertEquals(bvids.size, danmakuPort.cidCalls.size)
        assertEquals(bvids.toSet(), danmakuPort.cidCalls.toSet())
    }

    @Test
    fun matchDanmaku_firstFailureInRankedOrderCancelsRemainingLookups() = runTest {
        val repo = repository()
        val bvids = (1..5).map { "BV$it" }
        danmakuPort.searchHandler = { keyword ->
            AppResult.Success(
                searchResult(
                    keyword = keyword,
                    items = bvids.mapIndexed { index, bvid ->
                        SearchItem.Video(
                            video(
                                bvid = bvid,
                                cid = 0L,
                                title = "番剧 第3集",
                                viewCount = (5 - index) * 1_000L,
                            ),
                        )
                    },
                ),
            )
        }
        val gates = bvids.associateWith { CompletableDeferred<AppResult<Long>>() }
        val started = Collections.synchronizedList(ArrayList<String>())
        val cancelled = Collections.synchronizedList(ArrayList<String>())
        val allStarted = CompletableDeferred<Unit>()
        danmakuPort.cidHandler = { bvid ->
            started += bvid
            if (started.size == bvids.size) allStarted.complete(Unit)
            try {
                gates.getValue(bvid).await()
            } catch (cancelledException: CancellationException) {
                cancelled += bvid
                throw cancelledException
            }
        }

        val lookup = async { repo.matchDanmaku("番剧", "第3集") }
        withTimeout(1_000L) { allStarted.await() }
        gates.getValue("BV1").complete(AppResult.Success(101L))
        gates.getValue("BV3").complete(AppResult.Failure(AppError.Timeout))
        gates.getValue("BV2").complete(AppResult.Failure(AppError.NetworkUnavailable))

        assertEquals(AppResult.Failure(AppError.NetworkUnavailable), lookup.await())
        assertEquals(listOf("BV4", "BV5"), cancelled)
        assertEquals(bvids.toSet(), started.toSet())
        assertEquals(bvids.size, danmakuPort.cidCalls.size)
        assertEquals(bvids.toSet(), danmakuPort.cidCalls.toSet())
    }

    @Test
    fun matchDanmaku_failureCancelsEarlierPendingLookups() = runTest {
        val repo = repository()
        val bvids = (1..5).map { "BV$it" }
        danmakuPort.searchHandler = { keyword ->
            AppResult.Success(
                searchResult(
                    keyword = keyword,
                    items = bvids.mapIndexed { index, bvid ->
                        SearchItem.Video(
                            video(
                                bvid = bvid,
                                cid = 0L,
                                title = "番剧 第3集",
                                viewCount = (5 - index) * 1_000L,
                            ),
                        )
                    },
                ),
            )
        }
        val gates = bvids.associateWith { CompletableDeferred<AppResult<Long>>() }
        val cancelled = Collections.synchronizedList(ArrayList<String>())
        val allStarted = CompletableDeferred<Unit>()
        danmakuPort.cidHandler = { bvid ->
            if (bvid == "BV5") allStarted.complete(Unit)
            try {
                gates.getValue(bvid).await()
            } catch (cancelledException: CancellationException) {
                cancelled += bvid
                throw cancelledException
            }
        }

        val lookup = async { repo.matchDanmaku("番剧", "第3集") }
        withTimeout(1_000L) { allStarted.await() }
        gates.getValue("BV3").complete(AppResult.Failure(AppError.Timeout))

        assertEquals(AppResult.Failure(AppError.Timeout), withTimeout(1_000L) { lookup.await() })
        assertEquals(setOf("BV1", "BV2", "BV4", "BV5"), cancelled.toSet())
        assertEquals(5, danmakuPort.cidCalls.size)
    }

    // endregion

    @Test
    fun loadDanmakuSegment_passesThroughToPort() = runTest {
        val segment = DanmakuSegment(cid = 77L, segmentIndex = 2, items = emptyList(), fetchedAtMs = 123L)
        danmakuPort.segmentHandler = { _, _ -> AppResult.Success(segment) }

        val result = repository().loadDanmakuSegment(77L, 2)
        assertEquals(AppResult.Success(segment), result)
        assertEquals(listOf(77L to 2), danmakuPort.segmentCalls)

        danmakuPort.segmentHandler = { _, _ -> AppResult.Failure(AppError.Parse("danmaku", "bad")) }
        assertEquals(
            AppResult.Failure(AppError.Parse("danmaku", "bad")),
            repository().loadDanmakuSegment(77L, 3),
        )
    }

    private companion object {
        const val RULE_JSON =
            """{"name":"测试规则","version":"1.2","author":"作者甲","baseURL":"https://example.com/",""" +
                """"searchURL":"https://example.com/search?q=%s","searchList":"//div[@class='item']",""" +
                """"searchName":"//a/text()","searchResult":"//a/@href","chapterResult":"//li"}"""

        const val RULE_JSON_V2 =
            """{"name":"测试规则","version":"2.0","author":"作者乙","baseURL":"https://example.com/",""" +
                """"searchURL":"https://example.com/v2?q=%s","searchList":"//ul","searchName":"//li/a",""" +
                """"searchResult":"//li/a/@href","chapterResult":"//p"}"""
    }
}
