package app.bilume.core.data.anime

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.data.support.TestDispatcherProvider
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.AnimeSubjectPage
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import app.bilume.core.model.SearchResult
import app.bilume.core.model.SearchType
import app.bilume.core.data.danmaku.DanmakuSegment
import app.bilume.core.network.anime.AnimeRuleFetcher
import app.bilume.core.network.anime.BangumiEndpoint
import app.bilume.core.network.anime.BiliAnimeEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertIs

private class RecordingBiliEndpoint : BiliAnimeEndpoint {
    val popularPages = mutableListOf<Int>()
    val searchCalls = mutableListOf<Pair<String, Int>>()
    val detailCalls = mutableListOf<Long>()
    var popularCalls = 0
    var timelineCalls = 0
    var popularHandler: suspend (Int) -> AppResult<AnimeSubjectPage> =
        { AppResult.Success(AnimeSubjectPage(emptyList())) }
    var timelineHandler: suspend () -> AppResult<List<AnimeCalendarDay>> =
        { AppResult.Success(emptyList()) }
    var searchHandler: suspend (String, Int) -> AppResult<List<AnimeSubject>> =
        { _, _ -> AppResult.Success(emptyList()) }
    var detailHandler: suspend (Long) -> AppResult<AnimeSubjectDetail> =
        { AppResult.Failure(AppError.Unknown(null)) }

    override suspend fun popular(page: Int): AppResult<AnimeSubjectPage> {
        popularCalls++
        popularPages += page
        return popularHandler(page)
    }

    override suspend fun timeline(): AppResult<List<AnimeCalendarDay>> {
        timelineCalls++
        return timelineHandler()
    }

    override suspend fun search(keyword: String, page: Int): AppResult<List<AnimeSubject>> {
        searchCalls += keyword to page
        return searchHandler(keyword, page)
    }

    override suspend fun detail(seasonId: Long): AppResult<AnimeSubjectDetail> {
        detailCalls += seasonId
        return detailHandler(seasonId)
    }
}

private class UnusedBangumiEndpoint : BangumiEndpoint {
    override suspend fun searchSubjects(keyword: String, limit: Int): AppResult<List<AnimeSubject>> =
        error("不应调用 Bangumi 接口")

    override suspend fun calendar(): AppResult<List<AnimeCalendarDay>> = error("不应调用 Bangumi 接口")

    override suspend fun subjectDetail(subjectId: Long): AppResult<AnimeSubjectDetail> =
        error("不应调用 Bangumi 接口")
}

private class UnusedRuleEngine : AnimeRuleEngine {
    override suspend fun search(ruleJson: String, keyword: String): AppResult<List<RuleSearchItem>> =
        error("不应调用规则引擎")

    override suspend fun chapters(ruleJson: String, detailUrl: String): AppResult<List<RuleChapterRoad>> =
        error("不应调用规则引擎")
}

private class UnusedRuleFetcher : AnimeRuleFetcher {
    override suspend fun fetch(url: String): AppResult<String> = error("不应拉取规则")
}

private class UnusedDanmakuPort : AnimeDanmakuPort {
    override suspend fun searchVideos(keyword: String): AppResult<SearchResult> =
        AppResult.Success(SearchResult(keyword = keyword, type = SearchType.Video))

    override suspend fun videoCid(bvid: String): AppResult<Long> = AppResult.Success(0L)

    override suspend fun loadSegment(cid: Long, segmentIndex: Int): AppResult<DanmakuSegment> =
        AppResult.Success(DanmakuSegment(cid, segmentIndex, emptyList(), 0L))
}

class AnimeRepositoryBiliTest {

    private fun repository(
        endpoint: BiliAnimeEndpoint?,
        dispatcher: DispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher()),
    ): AnimeRepository = AnimeRepository(
        bangumiEndpoint = UnusedBangumiEndpoint(),
        ruleEngine = UnusedRuleEngine(),
        ruleFetcher = UnusedRuleFetcher(),
        danmaku = UnusedDanmakuPort(),
        database = null,
        dispatchers = dispatcher,
        biliAnimeEndpoint = endpoint,
    )

    private fun biliSubject(id: Long) = AnimeSubject(
        id = id,
        name = "Subject $id",
        nameCn = "条目 $id",
        source = AnimeSource.BILIBILI,
    )

    @Test
    fun `popular delegates page and preserves pagination`() = runTest {
        val endpoint = RecordingBiliEndpoint()
        val page = AnimeSubjectPage(
            items = listOf(biliSubject(1), biliSubject(2)),
            page = 3,
            hasNext = true,
        )
        endpoint.popularHandler = { AppResult.Success(page) }
        val repository = repository(endpoint)

        val result = repository.biliPopular(page = 3)

        assertEquals(page, assertIs<AppResult.Success<AnimeSubjectPage>>(result).value)
        assertEquals(listOf(3), endpoint.popularPages)
    }

    @Test
    fun `popular clamps invalid page and failure is passed through`() = runTest {
        val endpoint = RecordingBiliEndpoint()
        val error = AppError.Http(503)
        endpoint.popularHandler = { AppResult.Failure(error) }
        val repository = repository(endpoint)

        val failed = repository.biliPopular(page = 0)

        assertSame(error, assertIs<AppResult.Failure>(failed).error)
        assertEquals(listOf(1), endpoint.popularPages)
    }

    @Test
    fun `timeline delegates and maps empty days unchanged`() = runTest {
        val endpoint = RecordingBiliEndpoint()
        val days = listOf(
            AnimeCalendarDay(weekday = 4, label = "今天 12-18", subjects = listOf(biliSubject(10))),
            AnimeCalendarDay(weekday = 5, label = "12-19 周五", subjects = emptyList()),
        )
        endpoint.timelineHandler = { AppResult.Success(days) }
        val repository = repository(endpoint)

        val result = repository.biliTimeline()

        assertEquals(days, assertIs<AppResult.Success<List<AnimeCalendarDay>>>(result).value)
        assertEquals(1, endpoint.timelineCalls)
    }

    @Test
    fun `search trims keyword skips blank input and delegates page`() = runTest {
        val endpoint = RecordingBiliEndpoint()
        val subjects = listOf(biliSubject(7))
        endpoint.searchHandler = { _, _ -> AppResult.Success(subjects) }
        val repository = repository(endpoint)

        val blank = repository.biliSearch("   ", page = 2)
        assertTrue(assertIs<AppResult.Success<List<AnimeSubject>>>(blank).value.isEmpty())
        assertTrue(endpoint.searchCalls.isEmpty())

        val result = repository.biliSearch(" 芙莉莲 ", page = 2)
        assertEquals(subjects, assertIs<AppResult.Success<List<AnimeSubject>>>(result).value)
        assertEquals(listOf("芙莉莲" to 2), endpoint.searchCalls)
    }

    @Test
    fun `search failure is passed through`() = runTest {
        val endpoint = RecordingBiliEndpoint()
        val error = AppError.Http(503)
        endpoint.searchHandler = { _, _ -> AppResult.Failure(error) }
        val repository = repository(endpoint)

        val result = repository.biliSearch("芙莉莲")

        assertSame(error, assertIs<AppResult.Failure>(result).error)
    }

    @Test
    fun `detail rejects invalid id and delegates valid id`() = runTest {
        val endpoint = RecordingBiliEndpoint()
        val detail = AnimeSubjectDetail(
            subject = biliSubject(47836),
            episodes = listOf(
                AnimeEpisode(
                    id = 5001,
                    subjectId = 47836,
                    sort = 1.0,
                    title = "1",
                    bvid = "BV1xx411c7mD",
                    cid = 9001,
                ),
            ),
        )
        endpoint.detailHandler = { AppResult.Success(detail) }
        val repository = repository(endpoint)

        val invalid = repository.biliSubjectDetail(0)
        assertIs<AppResult.Failure>(invalid)
        assertTrue(endpoint.detailCalls.isEmpty())

        val result = repository.biliSubjectDetail(47836)
        assertEquals(detail, assertIs<AppResult.Success<AnimeSubjectDetail>>(result).value)
        assertEquals(listOf(47836L), endpoint.detailCalls)
    }

    @Test
    fun `cancellation is not swallowed`() = runTest {
        val endpoint = RecordingBiliEndpoint()
        val cancellation = CancellationException("取消请求")
        endpoint.searchHandler = { _, _ -> throw cancellation }
        val repository = repository(endpoint)

        val thrown = try {
            repository.biliSearch("芙莉莲")
            null
        } catch (error: CancellationException) {
            error
        }

        assertSame(cancellation, thrown)
    }

    @Test
    fun `missing endpoint returns explicit failure`() = runTest {
        val repository = repository(null)

        val popular = repository.biliPopular()
        val timeline = repository.biliTimeline()
        val search = repository.biliSearch("芙莉莲")
        val detail = repository.biliSubjectDetail(1)

        listOf(popular, timeline, search, detail).forEach { result ->
            assertIs<AppResult.Failure>(result)
        }
    }
}
