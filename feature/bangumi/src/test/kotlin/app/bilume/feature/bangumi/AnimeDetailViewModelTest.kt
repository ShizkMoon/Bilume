package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.RuleChapter
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class AnimeDetailViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var endpoint: FakeBangumiEndpoint
    private lateinit var ruleEngine: FakeAnimeRuleEngine
    private lateinit var repository: AnimeRepository

    private val subject = testAnimeSubject(
        id = 100,
        nameCn = "中文名",
        name = "English Name",
        tags = listOf("热血", "奇幻"),
    )
    private val episodeOne = testAnimeEpisode(
        id = 11,
        subjectId = 100,
        sort = 1.0,
        title = "第1话 开始",
    )
    private val episodeHalf = testAnimeEpisode(
        id = 12,
        subjectId = 100,
        sort = 1.5,
        titleCn = "第1.5话",
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        endpoint = FakeBangumiEndpoint()
        ruleEngine = FakeAnimeRuleEngine()
        repository = testAnimeRepository(dispatcher, endpoint = endpoint, ruleEngine = ruleEngine)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun stubDetail(
        episodes: List<AnimeEpisode> = listOf(episodeOne, episodeHalf),
    ) {
        endpoint.detailHandler = {
            AppResult.Success(AnimeSubjectDetail(subject = subject, episodes = episodes))
        }
    }

    private fun stubRuleSearch(
        chapterTitle: String = "第1话",
        pageUrl: String = "https://page/1",
    ) {
        ruleEngine.searchHandler = { _, keyword ->
            AppResult.Success(listOf(RuleSearchItem(title = keyword, url = "https://detail/1")))
        }
        ruleEngine.chaptersHandler = { _, _ ->
            AppResult.Success(
                listOf(
                    RuleChapterRoad(
                        name = "线路A",
                        chapters = listOf(RuleChapter(title = chapterTitle, url = pageUrl)),
                    ),
                ),
            )
        }
    }

    @Test
    fun `detail loads successfully`() = runTest(dispatcher) {
        stubDetail()
        val viewModel = AnimeDetailViewModel(repository, 100L)

        advanceUntilIdle()

        val phase = assertIs<AnimeDetailPhase.Success>(viewModel.uiState.value.detailPhase)
        assertEquals(100L, phase.detail.subject.id)
        assertEquals(2, phase.detail.episodes.size)
        assertEquals(100L, endpoint.lastDetailId)
        assertFalse(viewModel.uiState.value.isFollowed)
        assertNull(viewModel.uiState.value.sourceSheet)
    }

    @Test
    fun `detail failure shows friendly error and retry recovers`() = runTest(dispatcher) {
        endpoint.detailHandler = { AppResult.Failure(AppError.NetworkUnavailable) }
        val viewModel = AnimeDetailViewModel(repository, 100L)

        advanceUntilIdle()
        val error = assertIs<AnimeDetailPhase.Error>(viewModel.uiState.value.detailPhase)
        assertEquals("网络不可用，检查网络连接后重试", error.message)

        stubDetail()
        viewModel.retryDetail()
        assertEquals(AnimeDetailPhase.Loading, viewModel.uiState.value.detailPhase)
        advanceUntilIdle()

        assertIs<AnimeDetailPhase.Success>(viewModel.uiState.value.detailPhase)
        assertEquals(2, endpoint.detailCalls)
    }

    @Test
    fun `episode labels keep integer decimal and fallback forms`() {
        assertEquals("第12话", animeEpisodeLabel(testAnimeEpisode(1, sort = 12.0)))
        assertEquals("第1.5话", animeEpisodeLabel(testAnimeEpisode(2, sort = 1.5)))
        assertEquals(
            "特别篇",
            animeEpisodeLabel(testAnimeEpisode(3, sort = 0.0, titleCn = "特别篇")),
        )
        assertEquals(
            "第0话",
            animeEpisodeLabel(testAnimeEpisode(4, sort = 0.0)),
        )
        assertEquals("SP", animeEpisodeBadge(testAnimeEpisode(5, sort = 0.0)))
        assertEquals("12", animeEpisodeBadge(testAnimeEpisode(6, sort = 12.0)))
        assertEquals("1.5", animeEpisodeBadge(testAnimeEpisode(7, sort = 1.5)))
        assertEquals(
            "开始",
            animeEpisodeDisplayTitle(testAnimeEpisode(8, sort = 1.0, title = "第1话 开始")),
        )
    }

    @Test
    fun `clicking episode without rules opens pick rule without querying engine`() = runTest(dispatcher) {
        stubDetail()
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()

        viewModel.onEpisodeClick(episodeOne)

        val sheet = assertNotNull(viewModel.uiState.value.sourceSheet)
        assertEquals(episodeOne, sheet.episode)
        assertEquals("第1话", sheet.episodeLabel)
        val step = assertIs<SourceSheetStep.PickRule>(sheet.step)
        assertTrue(step.rules.isEmpty())
        assertTrue(ruleEngine.searchCalls.isEmpty())
        assertTrue(ruleEngine.chapterCalls.isEmpty())
    }

    @Test
    fun `toggle follow failure reports message and dismiss clears it`() = runTest(dispatcher) {
        stubDetail()
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()

        viewModel.toggleFollow()
        advanceUntilIdle()

        val message = assertNotNull(viewModel.uiState.value.message)
        assertEquals("请求失败，请稍后重试", message)
        assertFalse(message.contains("Exception"))
        assertFalse(viewModel.uiState.value.isFollowed)

        viewModel.onDismissMessage()
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `select rule transitions loading then options with matched title`() = runTest(dispatcher) {
        stubDetail()
        stubRuleSearch(chapterTitle = "第1话", pageUrl = "https://page/1")
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()
        val rule = testAnimeRule()

        viewModel.onEpisodeClick(episodeOne)
        viewModel.selectRule(rule)

        val loading = assertIs<SourceSheetStep.Loading>(viewModel.uiState.value.sourceSheet!!.step)
        assertEquals(rule, loading.rule)

        advanceUntilIdle()

        val options = assertIs<SourceSheetStep.Options>(viewModel.uiState.value.sourceSheet!!.step)
        assertEquals(rule, options.rule)
        assertEquals("中文名", options.matchedTitle)
        assertEquals(1, options.options.size)
        val option = options.options.first()
        assertEquals("第1话", option.chapterTitle)
        assertEquals("线路A", option.roadName)
        assertEquals("https://page/1", option.pageUrl)
        assertEquals(listOf(rule.rawJson to "中文名"), ruleEngine.searchCalls)
    }

    @Test
    fun `select rule with no results enters empty`() = runTest(dispatcher) {
        stubDetail()
        ruleEngine.searchHandler = { _, _ -> AppResult.Success(emptyList()) }
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()

        viewModel.onEpisodeClick(episodeOne)
        viewModel.selectRule(testAnimeRule())
        advanceUntilIdle()

        val empty = assertIs<SourceSheetStep.Empty>(viewModel.uiState.value.sourceSheet!!.step)
        assertEquals("rule-1", empty.rule.id)
    }

    @Test
    fun `select rule failure maps to friendly error and retry succeeds`() = runTest(dispatcher) {
        stubDetail()
        ruleEngine.searchHandler = { _, _ -> AppResult.Failure(AppError.Timeout) }
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()

        viewModel.onEpisodeClick(episodeOne)
        viewModel.selectRule(testAnimeRule())
        advanceUntilIdle()

        val error = assertIs<SourceSheetStep.Error>(viewModel.uiState.value.sourceSheet!!.step)
        assertEquals("请求超时，检查网络后重试", error.message)
        // 首个标题搜索失败后会继续尝试原名，因此首轮失败共发出两次搜索。
        assertEquals(2, ruleEngine.searchCalls.size)

        stubRuleSearch()
        viewModel.retryRule()
        assertEquals(
            SourceSheetStep.Loading::class,
            viewModel.uiState.value.sourceSheet!!.step::class,
        )
        advanceUntilIdle()

        assertIs<SourceSheetStep.Options>(viewModel.uiState.value.sourceSheet!!.step)
        assertEquals(3, ruleEngine.searchCalls.size)
    }

    @Test
    fun `select option returns play request closes sheet and records progress`() = runTest(dispatcher) {
        stubDetail()
        stubRuleSearch(chapterTitle = "第1话", pageUrl = "https://page/1")
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()
        val rule = testAnimeRule()
        viewModel.onEpisodeClick(episodeOne)
        viewModel.selectRule(rule)
        advanceUntilIdle()
        val options = assertIs<SourceSheetStep.Options>(viewModel.uiState.value.sourceSheet!!.step)

        val request = assertNotNull(viewModel.selectOption(options.options.first()))

        assertEquals(100L, request.subjectId)
        assertEquals("中文名", request.subjectTitle)
        assertEquals("第1话", request.episodeLabel)
        assertEquals(1.0, request.episodeSort)
        assertEquals(rule.id, request.ruleId)
        assertEquals(rule.name, request.ruleName)
        assertEquals("中文名", request.matchedTitle)
        assertEquals("第1话", request.chapterTitle)
        assertEquals("https://page/1", request.pageUrl)
        assertNull(viewModel.uiState.value.sourceSheet)
        advanceUntilIdle()
    }

    @Test
    fun `select option is ignored outside options step`() = runTest(dispatcher) {
        stubDetail()
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()

        val request = viewModel.selectOption(
            app.bilume.core.data.anime.RulePlayOption(
                ruleId = "rule-1",
                ruleName = "测试规则",
                matchedTitle = "中文名",
                roadName = "线路A",
                chapterTitle = "第1话",
                pageUrl = "https://page/1",
            ),
        )

        assertNull(request)
        assertNull(viewModel.uiState.value.sourceSheet)
    }

    @Test
    fun `back to rules returns to rule picker`() = runTest(dispatcher) {
        stubDetail()
        stubRuleSearch()
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()
        viewModel.onEpisodeClick(episodeOne)
        viewModel.selectRule(testAnimeRule())
        advanceUntilIdle()
        assertIs<SourceSheetStep.Options>(viewModel.uiState.value.sourceSheet!!.step)

        viewModel.backToRules()

        val step = assertIs<SourceSheetStep.PickRule>(viewModel.uiState.value.sourceSheet!!.step)
        assertTrue(step.rules.isEmpty())
        assertEquals(episodeOne, viewModel.uiState.value.sourceSheet!!.episode)
    }

    @Test
    fun `switching rules keeps the newer result`() = runTest(dispatcher) {
        stubDetail()
        val ruleA = testAnimeRule(id = "a", name = "规则A")
        val ruleB = testAnimeRule(id = "b", name = "规则B")
        val slow = CompletableDeferred<AppResult<List<RuleSearchItem>>>()
        ruleEngine.searchHandler = { ruleJson, keyword ->
            if (ruleJson == ruleA.rawJson) {
                withContext(NonCancellable) { slow.await() }
            } else {
                AppResult.Success(listOf(RuleSearchItem(title = keyword, url = "https://b/detail")))
            }
        }
        ruleEngine.chaptersHandler = { _, _ ->
            AppResult.Success(
                listOf(
                    RuleChapterRoad(
                        name = "线路B",
                        chapters = listOf(RuleChapter(title = "第1话", url = "https://b/page")),
                    ),
                ),
            )
        }
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()
        viewModel.onEpisodeClick(episodeOne)

        viewModel.selectRule(ruleA)
        runCurrent()
        viewModel.selectRule(ruleB)
        advanceUntilIdle()

        val newer = assertIs<SourceSheetStep.Options>(viewModel.uiState.value.sourceSheet!!.step)
        assertEquals("b", newer.rule.id)

        slow.complete(AppResult.Success(listOf(RuleSearchItem(title = "A", url = "https://a/detail"))))
        advanceUntilIdle()

        val finalStep = assertIs<SourceSheetStep.Options>(viewModel.uiState.value.sourceSheet!!.step)
        assertEquals("b", finalStep.rule.id)
        assertEquals("https://b/page", finalStep.options.first().pageUrl)
    }

    @Test
    fun `dismissing sheet cancels pending rule lookup`() = runTest(dispatcher) {
        stubDetail()
        val slow = CompletableDeferred<AppResult<List<RuleSearchItem>>>()
        ruleEngine.searchHandler = { _, _ -> withContext(NonCancellable) { slow.await() } }
        val viewModel = AnimeDetailViewModel(repository, 100L)
        advanceUntilIdle()
        viewModel.onEpisodeClick(episodeOne)
        viewModel.selectRule(testAnimeRule())
        runCurrent()

        viewModel.dismissSheet()
        assertNull(viewModel.uiState.value.sourceSheet)

        slow.complete(AppResult.Success(emptyList()))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.sourceSheet)
    }
}
