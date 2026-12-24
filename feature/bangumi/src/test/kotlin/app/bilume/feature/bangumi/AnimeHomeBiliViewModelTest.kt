package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AnimeHomeBiliViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var bangumiEndpoint: FakeBangumiEndpoint
    private lateinit var biliEndpoint: FakeBiliAnimeEndpoint
    private lateinit var viewModel: AnimeHomeViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        bangumiEndpoint = FakeBangumiEndpoint()
        biliEndpoint = FakeBiliAnimeEndpoint()
        val repository = testAnimeRepository(
            dispatcher,
            endpoint = bangumiEndpoint,
            biliEndpoint = biliEndpoint,
        )
        viewModel = AnimeHomeViewModel(repository, todayProvider = { 4 })
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun subject(id: Long, name: String = "番剧$id") = AnimeSubject(
        id = id,
        name = "Original $id",
        nameCn = name,
        source = AnimeSource.BILIBILI,
    )

    private fun page(
        items: List<AnimeSubject>,
        page: Int,
        hasNext: Boolean,
    ) = AnimeSubjectPage(items = items, page = page, hasNext = hasNext)

    private fun day(weekday: Int, label: String, vararg items: AnimeSubject) =
        AnimeCalendarDay(weekday = weekday, label = label, subjects = items.toList())

    @Test
    fun `switching to bilibili clears bangumi query and loads first popular page`() = runTest(dispatcher) {
        biliEndpoint.popularHandler = { page -> AppResult.Success(page(listOf(subject(1, "芙莉莲")), page, hasNext = true)) }
        viewModel.onQueryChange("旧搜索")
        viewModel.selectSource(AnimeHomeSource.BILIBILI)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(AnimeHomeSource.BILIBILI, state.source)
        assertEquals("", state.query)
        assertEquals(AnimeSearchPhase.Idle, state.searchPhase)
        assertEquals(AnimeSearchPhase.Idle, state.biliSearchPhase)
        val popular = assertIs<BiliPopularPhase.Success>(state.biliPopularPhase)
        assertEquals(listOf(1L), popular.items.map { it.id })
        assertEquals(1, popular.page)
        assertTrue(popular.hasNext)
        assertTrue(bangumiEndpoint.searchCalls.isEmpty())
        assertEquals(listOf(1), biliEndpoint.popularCalls)
    }

    @Test
    fun `popular failure shows error and retry reloads`() = runTest(dispatcher) {
        var shouldFail = true
        biliEndpoint.popularHandler = { page ->
            if (shouldFail) {
                AppResult.Failure(AppError.Http(503))
            } else {
                AppResult.Success(page(listOf(subject(2)), page, hasNext = false))
            }
        }

        viewModel.selectSource(AnimeHomeSource.BILIBILI)
        advanceUntilIdle()
        val error = assertIs<BiliPopularPhase.Error>(viewModel.uiState.value.biliPopularPhase)
        assertTrue(error.message.isNotBlank())

        shouldFail = false
        viewModel.retryBiliPopular()
        advanceUntilIdle()

        val success = assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.biliPopularPhase)
        assertEquals(listOf(2L), success.items.map { it.id })
        assertEquals(listOf(1, 1), biliEndpoint.popularCalls)
    }

    @Test
    fun `popular deduplicates pages keeps items on load more failure and stops at end`() = runTest(dispatcher) {
        biliEndpoint.popularHandler = { page ->
            when (page) {
                1 -> AppResult.Success(page(listOf(subject(1), subject(2)), 1, hasNext = true))
                2 -> AppResult.Success(page(listOf(subject(2), subject(3)), 2, hasNext = true))
                3 -> AppResult.Failure(AppError.Http(503))
                else -> AppResult.Success(page(listOf(subject(4)), page, hasNext = false))
            }
        }
        viewModel.selectSource(AnimeHomeSource.BILIBILI)
        advanceUntilIdle()

        viewModel.loadMoreBiliPopular()
        advanceUntilIdle()
        val second = assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.biliPopularPhase)
        assertEquals(listOf(1L, 2L, 3L), second.items.map { it.id })
        assertEquals(2, second.page)
        assertTrue(second.hasNext)
        assertNull(second.loadMoreError)

        viewModel.loadMoreBiliPopular()
        advanceUntilIdle()
        val failed = assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.biliPopularPhase)
        assertEquals(listOf(1L, 2L, 3L), failed.items.map { it.id })
        assertEquals(2, failed.page)
        assertTrue(failed.hasNext)
        assertTrue(!failed.loadingMore)
        assertTrue(failed.loadMoreError?.isNotBlank() == true)

        biliEndpoint.popularHandler = { page ->
            AppResult.Success(page(listOf(subject(4)), page, hasNext = false))
        }
        viewModel.loadMoreBiliPopular()
        advanceUntilIdle()
        val end = assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.biliPopularPhase)
        assertEquals(listOf(1L, 2L, 3L, 4L), end.items.map { it.id })
        assertEquals(3, end.page)
        assertTrue(!end.hasNext)
        assertNull(end.loadMoreError)

        viewModel.loadMoreBiliPopular()
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3, 3), biliEndpoint.popularCalls)
    }

    @Test
    fun `bilibili search debounces cancels old input and clear restores popular state`() = runTest(dispatcher) {
        biliEndpoint.popularHandler = { page -> AppResult.Success(page(listOf(subject(1)), page, hasNext = false)) }
        biliEndpoint.searchHandler = { keyword, _ -> AppResult.Success(listOf(subject(2, keyword))) }
        viewModel.selectSource(AnimeHomeSource.BILIBILI)
        advanceUntilIdle()

        viewModel.onQueryChange("芙")
        advanceTimeBy(100)
        runCurrent()
        viewModel.onQueryChange("芙莉莲")
        advanceTimeBy(349)
        runCurrent()
        assertTrue(biliEndpoint.searchCalls.isEmpty())
        assertEquals("芙莉莲", viewModel.uiState.value.query)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("芙莉莲" to 1), biliEndpoint.searchCalls)
        val results = assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.biliSearchPhase)
        assertEquals(listOf("芙莉莲"), results.subjects.map { it.nameCn })

        viewModel.clearQuery()
        runCurrent()
        assertEquals("", viewModel.uiState.value.query)
        assertEquals(AnimeSearchPhase.Idle, viewModel.uiState.value.biliSearchPhase)
        val popular = assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.biliPopularPhase)
        assertEquals(listOf(1L), popular.items.map { it.id })
    }

    @Test
    fun `bilibili search shows empty and error then retry recovers`() = runTest(dispatcher) {
        biliEndpoint.searchHandler = { _, _ -> AppResult.Success(emptyList()) }
        viewModel.selectSource(AnimeHomeSource.BILIBILI)
        advanceUntilIdle()

        viewModel.onQueryChange("不存在的番")
        viewModel.submitSearch()
        advanceUntilIdle()
        assertEquals(AnimeSearchPhase.Empty, viewModel.uiState.value.biliSearchPhase)

        biliEndpoint.searchHandler = { _, _ -> AppResult.Failure(AppError.Http(503)) }
        viewModel.onQueryChange("芙莉莲")
        viewModel.submitSearch()
        advanceUntilIdle()
        val error = assertIs<AnimeSearchPhase.Error>(viewModel.uiState.value.biliSearchPhase)
        assertTrue(error.message.isNotBlank())

        biliEndpoint.searchHandler = { keyword, _ -> AppResult.Success(listOf(subject(8, keyword))) }
        viewModel.retrySearch()
        advanceUntilIdle()
        val results = assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.biliSearchPhase)
        assertEquals(listOf("芙莉莲"), results.subjects.map { it.nameCn })
        assertEquals(listOf("不存在的番" to 1, "芙莉莲" to 1, "芙莉莲" to 1), biliEndpoint.searchCalls)
    }

    @Test
    fun `bilibili timeline selects content day clamps selection and retries after failure`() = runTest(dispatcher) {
        var shouldFail = true
        biliEndpoint.timelineHandler = {
            if (shouldFail) {
                AppResult.Failure(AppError.Http(503))
            } else {
                AppResult.Success(
                    listOf(
                        day(3, "12-17 周三"),
                        day(4, "12-18 周四", subject(10)),
                        day(5, "今天 12-19", subject(11)),
                    ),
                )
            }
        }
        viewModel.selectSource(AnimeHomeSource.BILIBILI)
        viewModel.selectBiliSection(BiliAnimeSection.TIMELINE)
        advanceUntilIdle()
        assertTrue(assertIs<BiliTimelinePhase.Error>(viewModel.uiState.value.biliTimelinePhase).message.isNotBlank())

        shouldFail = false
        viewModel.retryBiliTimeline()
        advanceUntilIdle()
        val phase = assertIs<BiliTimelinePhase.Success>(viewModel.uiState.value.biliTimelinePhase)
        assertEquals(3, phase.days.size)
        assertEquals(2, phase.selectedDayIndex)

        viewModel.selectBiliDay(99)
        assertEquals(2, assertIs<BiliTimelinePhase.Success>(viewModel.uiState.value.biliTimelinePhase).selectedDayIndex)
        viewModel.selectBiliDay(-3)
        assertEquals(0, assertIs<BiliTimelinePhase.Success>(viewModel.uiState.value.biliTimelinePhase).selectedDayIndex)
    }

    @Test
    fun `bilibili timeline without today selects first non empty day and handles empty days`() = runTest(dispatcher) {
        biliEndpoint.timelineHandler = {
            AppResult.Success(
                listOf(
                    day(3, "12-17 周三"),
                    day(4, "12-18 周四", subject(10)),
                    day(5, "12-19 周五"),
                ),
            )
        }
        viewModel.selectSource(AnimeHomeSource.BILIBILI)
        viewModel.selectBiliSection(BiliAnimeSection.TIMELINE)
        advanceUntilIdle()
        val phase = assertIs<BiliTimelinePhase.Success>(viewModel.uiState.value.biliTimelinePhase)
        assertEquals(1, phase.selectedDayIndex)

        biliEndpoint.timelineHandler = { AppResult.Success(emptyList()) }
        viewModel.retryBiliTimeline()
        advanceUntilIdle()
        val empty = assertIs<BiliTimelinePhase.Success>(viewModel.uiState.value.biliTimelinePhase)
        assertTrue(empty.days.isEmpty())
        assertEquals(0, empty.selectedDayIndex)
        viewModel.selectBiliDay(2)
        assertEquals(0, assertIs<BiliTimelinePhase.Success>(viewModel.uiState.value.biliTimelinePhase).selectedDayIndex)
    }
}
