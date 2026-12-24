package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.datastore.EmbyConfig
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AnimeHomeEmbyViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var settings: FakeAnimeSourceSettingsRepository
    private lateinit var emby: FakeEmbyEndpoint
    private lateinit var repository: AnimeRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        settings = FakeAnimeSourceSettingsRepository()
        emby = FakeEmbyEndpoint()
        repository = testAnimeRepository(
            dispatcher = dispatcher,
            settingsRepository = settings,
            embyEndpoint = emby.asEndpoint(),
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun configureEmby(baseUrl: String = "http://emby.local:8096") {
        settings.setEmbyConfig(
            EmbyConfig(
                baseUrl = baseUrl,
                apiKey = "emby-key",
                userId = "user-1",
                userName = "客厅",
                serverName = "家庭影院",
            ),
        )
    }

    private fun createViewModel(): AnimeHomeViewModel =
        AnimeHomeViewModel(repository, todayProvider = { 3 })

    private fun series(id: String, name: String = "番剧$id"): Any = EmbyFixture.series(id = id, name = name)

    @Test
    fun `selecting emby without config does not request and stays idle`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(AnimeHomeSource.EMBY, state.source)
        assertFalse(state.embyConfigured)
        assertEquals(BiliPopularPhase.Idle, state.embyPopularPhase)
        assertTrue(emby.listSeriesCalls.isEmpty())
    }

    @Test
    fun `selecting configured emby loads first popular page with credentials`() = runTest(dispatcher) {
        configureEmby()
        emby.listSeriesHandler = { _, _, _, startIndex, _ ->
            assertEquals(0, startIndex)
            AppResult.Success(
                EmbyFixture.seriesPage(
                    items = listOf(series("s1", "剧集一"), series("s2", "剧集二")),
                    total = 4,
                    hasMore = true,
                ),
            )
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.embyConfigured)
        assertEquals("", state.query)
        val phase = assertIs<BiliPopularPhase.Success>(state.embyPopularPhase)
        assertEquals(listOf("s1", "s2"), phase.items.map { it.externalId })
        assertEquals(listOf("剧集一", "剧集二"), phase.items.map { it.name })
        assertEquals(1, phase.page)
        assertTrue(phase.hasNext)
        val call = emby.listSeriesCalls.single()
        assertEquals("http://emby.local:8096", call.baseUrl)
        assertEquals("emby-key", call.apiKey)
        assertEquals("user-1", call.userId)
        assertEquals(0, call.startIndex)
        assertEquals(20, call.limit)
    }

    @Test
    fun `emby popular load more deduplicates pages and stops when exhausted`() = runTest(dispatcher) {
        configureEmby()
        emby.listSeriesHandler = { _, _, _, startIndex, _ ->
            when (startIndex) {
                0 -> AppResult.Success(
                    EmbyFixture.seriesPage(listOf(series("s1"), series("s2")), total = 3, hasMore = true),
                )

                else -> AppResult.Success(
                    EmbyFixture.seriesPage(listOf(series("s2"), series("s3")), total = 3, hasMore = false),
                )
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()

        viewModel.loadMoreEmbyPopular()
        advanceUntilIdle()

        val phase = assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.embyPopularPhase)
        assertEquals(listOf("s1", "s2", "s3"), phase.items.map { it.externalId })
        assertEquals(2, phase.page)
        assertFalse(phase.hasNext)
        assertEquals(listOf(0, 20), emby.listSeriesCalls.map { it.startIndex })
    }

    @Test
    fun `emby popular load more failure keeps items and retry recovers`() = runTest(dispatcher) {
        configureEmby()
        var failSecond = true
        emby.listSeriesHandler = { _, _, _, startIndex, _ ->
            if (startIndex == 0) {
                AppResult.Success(
                    EmbyFixture.seriesPage(listOf(series("s1"), series("s2")), total = 3, hasMore = true),
                )
            } else if (failSecond) {
                AppResult.Failure(AppError.Timeout)
            } else {
                AppResult.Success(
                    EmbyFixture.seriesPage(listOf(series("s3")), total = 3, hasMore = false),
                )
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()

        viewModel.loadMoreEmbyPopular()
        advanceUntilIdle()
        val failed = assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.embyPopularPhase)
        assertEquals(listOf("s1", "s2"), failed.items.map { it.externalId })
        assertEquals(1, failed.page)
        assertTrue(failed.hasNext)
        assertFalse(failed.loadingMore)
        assertEquals("请求超时，检查网络后重试", failed.loadMoreError)

        failSecond = false
        viewModel.loadMoreEmbyPopular()
        advanceUntilIdle()
        val recovered = assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.embyPopularPhase)
        assertEquals(listOf("s1", "s2", "s3"), recovered.items.map { it.externalId })
        assertEquals(2, recovered.page)
        assertFalse(recovered.hasNext)
        assertNull(recovered.loadMoreError)
    }

    @Test
    fun `emby popular error shows friendly copy and retry recovers`() = runTest(dispatcher) {
        configureEmby()
        var shouldFail = true
        emby.listSeriesHandler = { _, _, _, _, _ ->
            if (shouldFail) {
                AppResult.Failure(AppError.Http(503))
            } else {
                AppResult.Success(EmbyFixture.seriesPage(listOf(series("s1")), total = 1, hasMore = false))
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()

        val error = assertIs<BiliPopularPhase.Error>(viewModel.uiState.value.embyPopularPhase)
        assertTrue(error.message.isNotBlank())
        assertFalse(error.message.contains("Exception"))

        shouldFail = false
        viewModel.retryEmbyPopular()
        advanceUntilIdle()
        val success = assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.embyPopularPhase)
        assertEquals(listOf("s1"), success.items.map { it.externalId })
        assertEquals(2, emby.listSeriesCalls.size)
    }

    @Test
    fun `enabling emby while selected triggers popular load through observations`() = runTest(dispatcher) {
        emby.listSeriesHandler = { _, _, _, _, _ ->
            AppResult.Success(EmbyFixture.seriesPage(listOf(series("s1")), total = 1, hasMore = false))
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()
        assertTrue(emby.listSeriesCalls.isEmpty())

        configureEmby()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.embyConfigured)
        val phase = assertIs<BiliPopularPhase.Success>(state.embyPopularPhase)
        assertEquals(listOf("s1"), phase.items.map { it.externalId })
        assertEquals(1, emby.listSeriesCalls.size)
    }

    @Test
    fun `removing emby config while selected resets emby phases`() = runTest(dispatcher) {
        configureEmby()
        emby.listSeriesHandler = { _, _, _, _, _ ->
            AppResult.Success(EmbyFixture.seriesPage(listOf(series("s1")), total = 1, hasMore = false))
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()
        assertIs<BiliPopularPhase.Success>(viewModel.uiState.value.embyPopularPhase)

        settings.setEmbyConfig(null)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.embyConfigured)
        assertEquals(BiliPopularPhase.Idle, state.embyPopularPhase)
        assertEquals(AnimeSearchPhase.Idle, state.embySearchPhase)
    }

    @Test
    fun `emby search debounces paginates and clear resets`() = runTest(dispatcher) {
        configureEmby()
        val firstPage = (1..20).map { series("s$it", "番剧$it") }
        val secondPage = (21..23).map { series("s$it", "番剧$it") }
        emby.searchSeriesHandler = { _, _, _, query, startIndex, _ ->
            when (startIndex) {
                0 -> AppResult.Success(EmbyFixture.seriesPage(firstPage, total = 23, hasMore = true))
                else -> AppResult.Success(EmbyFixture.seriesPage(secondPage, total = 23, hasMore = false))
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()

        viewModel.onQueryChange("偶")
        assertEquals("偶", viewModel.uiState.value.query)
        assertEquals(AnimeSearchPhase.Loading, viewModel.uiState.value.embySearchPhase)
        advanceTimeBy(349)
        runCurrent()
        assertTrue(emby.searchSeriesCalls.isEmpty())

        advanceTimeBy(1)
        advanceUntilIdle()
        val first = assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.embySearchPhase)
        assertEquals(20, first.subjects.size)
        assertEquals(1, first.page)
        assertTrue(first.hasMore)
        val firstCall = emby.searchSeriesCalls.single()
        assertEquals("偶", firstCall.query)
        assertEquals(0, firstCall.startIndex)
        assertEquals(20, firstCall.limit)

        viewModel.loadMoreEmbySearch()
        advanceUntilIdle()
        val loaded = assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.embySearchPhase)
        assertEquals((1..23).map { "s$it" }, loaded.subjects.map { it.externalId })
        assertEquals(2, loaded.page)
        assertFalse(loaded.hasMore)
        assertEquals(listOf(0, 20), emby.searchSeriesCalls.map { it.startIndex })

        viewModel.clearQuery()
        val cleared = viewModel.uiState.value
        assertEquals("", cleared.query)
        assertEquals(AnimeSearchPhase.Idle, cleared.embySearchPhase)
    }

    @Test
    fun `emby search failure reports copy and retry uses current query`() = runTest(dispatcher) {
        configureEmby()
        var fail = true
        emby.searchSeriesHandler = { _, _, _, _, _, _ ->
            if (fail) {
                AppResult.Failure(AppError.Timeout)
            } else {
                AppResult.Success(EmbyFixture.seriesPage(listOf(series("s1")), total = 1, hasMore = false))
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()

        viewModel.onQueryChange("剧")
        advanceUntilIdle()
        val error = assertIs<AnimeSearchPhase.Error>(viewModel.uiState.value.embySearchPhase)
        assertEquals("请求超时，检查网络后重试", error.message)

        fail = false
        viewModel.retrySearch()
        advanceUntilIdle()
        val results = assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.embySearchPhase)
        assertEquals(listOf("s1"), results.subjects.map { it.externalId })
        assertFalse(results.hasMore)
        assertEquals(2, emby.searchSeriesCalls.size)
    }

    @Test
    fun `emby search load more failure keeps loaded pages`() = runTest(dispatcher) {
        configureEmby()
        val firstPage = (1..20).map { series("s$it", "番剧$it") }
        emby.searchSeriesHandler = { _, _, _, _, startIndex, _ ->
            if (startIndex == 0) {
                AppResult.Success(EmbyFixture.seriesPage(firstPage, total = 40, hasMore = true))
            } else {
                AppResult.Failure(AppError.Http(500))
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()
        viewModel.onQueryChange("剧")
        advanceUntilIdle()

        viewModel.loadMoreEmbySearch()
        advanceUntilIdle()

        val phase = assertIs<AnimeSearchPhase.Results>(viewModel.uiState.value.embySearchPhase)
        assertEquals(20, phase.subjects.size)
        assertEquals(1, phase.page)
        assertTrue(phase.hasMore)
        assertFalse(phase.loadingMore)
        assertTrue(!phase.loadMoreError.isNullOrBlank())
    }

    @Test
    fun `switching source cancels pending emby search and clears query`() = runTest(dispatcher) {
        configureEmby()
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.selectSource(AnimeHomeSource.EMBY)
        advanceUntilIdle()

        viewModel.onQueryChange("剧")
        viewModel.selectSource(AnimeHomeSource.BILIBILI)
        advanceTimeBy(400)
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.value.query)
        assertTrue(emby.searchSeriesCalls.isEmpty())
    }
}
