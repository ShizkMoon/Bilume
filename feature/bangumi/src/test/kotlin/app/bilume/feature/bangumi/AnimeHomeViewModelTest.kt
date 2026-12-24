package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.model.AnimeCalendarDay
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class AnimeHomeViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var endpoint: FakeBangumiEndpoint
    private lateinit var ruleEngine: FakeAnimeRuleEngine
    private lateinit var repository: AnimeRepository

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

    private fun createViewModel(today: Int = 3): AnimeHomeViewModel =
        AnimeHomeViewModel(repository, todayProvider = { today })

    private fun calendarDay(weekday: Int, vararg subjects: app.bilume.core.model.AnimeSubject) =
        AnimeCalendarDay(weekday = weekday, label = animeWeekdayLabel(weekday), subjects = subjects.toList())

    @Test
    fun `initial load populates calendar and selects today`() = runTest(dispatcher) {
        endpoint.calendarHandler = {
            AppResult.Success(
                listOf(
                    calendarDay(3, testAnimeSubject(1)),
                    calendarDay(5, testAnimeSubject(2)),
                ),
            )
        }
        val viewModel = createViewModel(today = 3)

        advanceUntilIdle()

        val phase = assertIs<AnimeCalendarPhase.Success>(viewModel.uiState.value.calendarPhase)
        assertEquals(3, phase.todayWeekday)
        assertEquals(3, phase.selectedWeekday)
        assertEquals(2, phase.days.size)
        assertEquals(AnimeHomeTab.DISCOVER, viewModel.uiState.value.selectedTab)
        assertEquals(AnimeSearchPhase.Idle, viewModel.uiState.value.searchPhase)
        assertTrue(viewModel.uiState.value.followed.isEmpty())
        assertEquals(0, viewModel.uiState.value.rulesCount)
    }

    @Test
    fun `calendar failure shows friendly error and retry recovers`() = runTest(dispatcher) {
        endpoint.calendarHandler = { AppResult.Failure(AppError.NetworkUnavailable) }
        val viewModel = createViewModel(today = 2)

        advanceUntilIdle()

        val error = assertIs<AnimeCalendarPhase.Error>(viewModel.uiState.value.calendarPhase)
        assertEquals("网络不可用，检查网络连接后重试", error.message)

        endpoint.calendarHandler = { AppResult.Success(listOf(calendarDay(2, testAnimeSubject(1)))) }
        viewModel.retryCalendar()
        assertEquals(AnimeCalendarPhase.Loading, viewModel.uiState.value.calendarPhase)
        advanceUntilIdle()

        val success = assertIs<AnimeCalendarPhase.Success>(viewModel.uiState.value.calendarPhase)
        assertEquals(2, success.selectedWeekday)
        assertEquals(2, endpoint.calendarCalls)
    }

    @Test
    fun `retry calendar keeps the selected weekday`() = runTest(dispatcher) {
        endpoint.calendarHandler = {
            AppResult.Success(listOf(calendarDay(1, testAnimeSubject(1))))
        }
        val viewModel = createViewModel(today = 1)
        advanceUntilIdle()

        viewModel.selectWeekday(6)
        viewModel.retryCalendar()
        advanceUntilIdle()

        val phase = assertIs<AnimeCalendarPhase.Success>(viewModel.uiState.value.calendarPhase)
        assertEquals(6, phase.selectedWeekday)
        assertEquals(1, phase.todayWeekday)
    }

    @Test
    fun `selecting weekday is ignored before calendar loads`() = runTest(dispatcher) {
        val viewModel = createViewModel(today = 3)

        viewModel.selectWeekday(5)

        assertEquals(AnimeCalendarPhase.Loading, viewModel.uiState.value.calendarPhase)
    }

    @Test
    fun `selecting tab switches section`() = runTest(dispatcher) {
        val viewModel = createViewModel()

        viewModel.selectTab(AnimeHomeTab.FOLLOW)
        assertEquals(AnimeHomeTab.FOLLOW, viewModel.uiState.value.selectedTab)

        viewModel.selectTab(AnimeHomeTab.SCHEDULE)
        assertEquals(AnimeHomeTab.SCHEDULE, viewModel.uiState.value.selectedTab)
    }

    @Test
    fun `search debounces 350ms before requesting`() = runTest(dispatcher) {
        val subjects = listOf(testAnimeSubject(1, nameCn = "进击的巨人"))
        endpoint.searchHandler = { _, _ -> AppResult.Success(subjects) }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("进击")
        assertEquals("进击", viewModel.uiState.value.query)
        assertEquals(AnimeSearchPhase.Loading, viewModel.uiState.value.searchPhase)

        advanceTimeBy(349)
        runCurrent()
        assertTrue(endpoint.searchCalls.isEmpty())

        advanceTimeBy(1)
        advanceUntilIdle()
        assertEquals(listOf("进击" to 20), endpoint.searchCalls)
        val phase = assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.searchPhase)
        assertEquals(subjects, phase.subjects)
    }

    @Test
    fun `typing again cancels the previous debounced search`() = runTest(dispatcher) {
        endpoint.searchHandler = { keyword, _ ->
            AppResult.Success(listOf(testAnimeSubject(1, nameCn = keyword)))
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("a")
        advanceTimeBy(200)
        viewModel.onQueryChange("ab")
        advanceTimeBy(200)
        runCurrent()
        assertTrue(endpoint.searchCalls.isEmpty())

        advanceTimeBy(150)
        advanceUntilIdle()
        assertEquals(listOf("ab" to 20), endpoint.searchCalls)
        val phase = assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.searchPhase)
        assertEquals("ab", phase.subjects.single().nameCn)
    }

    @Test
    fun `submit search bypasses debounce and cancels pending search`() = runTest(dispatcher) {
        endpoint.searchHandler = { _, _ -> AppResult.Success(listOf(testAnimeSubject(1))) }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("番剧")
        viewModel.submitSearch()
        advanceUntilIdle()

        assertEquals(1, endpoint.searchCalls.size)
        assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.searchPhase)
    }

    @Test
    fun `clear query immediately returns to idle and cancels pending search`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("番剧")
        viewModel.clearQuery()
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.value.query)
        assertEquals(AnimeSearchPhase.Idle, viewModel.uiState.value.searchPhase)
        assertTrue(endpoint.searchCalls.isEmpty())
    }

    @Test
    fun `blank query does not request and stays idle`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("   ")
        advanceUntilIdle()

        assertEquals(AnimeSearchPhase.Idle, viewModel.uiState.value.searchPhase)
        assertTrue(endpoint.searchCalls.isEmpty())
    }

    @Test
    fun `empty search result shows empty phase`() = runTest(dispatcher) {
        endpoint.searchHandler = { _, _ -> AppResult.Success(emptyList()) }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("不存在的番剧")
        advanceUntilIdle()

        assertEquals(AnimeSearchPhase.Empty, viewModel.uiState.value.searchPhase)
    }

    @Test
    fun `search failure maps to friendly message and retry succeeds`() = runTest(dispatcher) {
        endpoint.searchHandler = { _, _ ->
            AppResult.Failure(AppError.Unknown(IllegalStateException("boom")))
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("番剧")
        advanceUntilIdle()

        val error = assertIs<AnimeSearchPhase.Error>(viewModel.uiState.value.searchPhase)
        assertEquals("请求失败，请稍后重试", error.message)
        assertTrue(!error.message.contains("Exception"))
        assertTrue(!error.message.contains("boom"))

        endpoint.searchHandler = { _, _ -> AppResult.Success(listOf(testAnimeSubject(9))) }
        viewModel.retrySearch()
        advanceUntilIdle()

        val results = assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.searchPhase)
        assertEquals(9L, results.subjects.single().id)
        assertEquals(2, endpoint.searchCalls.size)
    }

    @Test
    fun `network failure search message is actionable`() = runTest(dispatcher) {
        endpoint.searchHandler = { _, _ -> AppResult.Failure(AppError.Timeout) }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onQueryChange("番剧")
        advanceUntilIdle()

        val error = assertIs<AnimeSearchPhase.Error>(viewModel.uiState.value.searchPhase)
        assertEquals("请求超时，检查网络后重试", error.message)
    }
}
