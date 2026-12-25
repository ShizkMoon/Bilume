package app.bilume.feature.search

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.PagingState
import app.bilume.core.model.SearchItem
import app.bilume.core.model.SearchType
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var fake: FakeSearchDataSource
    private lateinit var viewModel: SearchViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        fake = FakeSearchDataSource()
        viewModel = SearchViewModel(fake)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `history is read from flow and suggestions debounce cancels previous input`() = runTest(dispatcher) {
        fake.historyFlow.value = listOf("kotlin 协程", "compose", "kmp")
        advanceUntilIdle()
        assertEquals(listOf("kotlin 协程", "compose", "kmp"), viewModel.uiState.value.history)

        viewModel.onQueryChange("k")
        advanceTimeBy(200)
        viewModel.onQueryChange("ko")
        advanceTimeBy(200)
        runCurrent()
        assertTrue(viewModel.uiState.value.suggestions.isEmpty())

        advanceTimeBy(100)
        runCurrent()
        assertEquals(listOf("kotlin 协程"), viewModel.uiState.value.suggestions)
        assertEquals(0, fake.created.size)
    }

    @Test
    fun `blank query does not request and clearing input restores history`() = runTest(dispatcher) {
        fake.historyFlow.value = listOf("kotlin")
        advanceUntilIdle()

        viewModel.onQueryChange("   ")
        viewModel.onSearch()
        advanceUntilIdle()
        assertTrue(fake.created.isEmpty())
        assertTrue(fake.addHistoryCalls.isEmpty())
        assertTrue(fake.suggestionCalls.isEmpty())

        viewModel.onQueryChange("kotlin")
        viewModel.onSearch()
        advanceUntilIdle()
        assertEquals(1, fake.created.size)
        fake.created[0].pager.emit(
            PagingState(items = listOf(sampleVideoItem("BV1")), initialized = true, end = true),
        )
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.showingResults)
        assertEquals(1, viewModel.uiState.value.results.size)

        viewModel.onClearQuery()
        val state = viewModel.uiState.value
        assertEquals("", state.query)
        assertEquals("", state.submittedQuery)
        assertTrue(state.results.isEmpty())
        assertTrue(state.showHistory)
        assertEquals(listOf("kotlin"), state.history)
        assertTrue(fake.created[0].scope.coroutineContext[Job]?.isCancelled == true)
    }

    @Test
    fun `submit starts all pager and records trimmed history`() = runTest(dispatcher) {
        viewModel.onQueryChange("  kotlin  ")
        viewModel.onSearch()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("kotlin", state.query)
        assertEquals("kotlin", state.submittedQuery)
        assertTrue(state.showingResults)
        assertTrue(state.isInitialLoading)
        assertEquals(listOf("kotlin"), fake.addHistoryCalls)
        assertEquals(1, fake.created.size)
        val created = fake.created[0]
        assertEquals("kotlin", created.keyword)
        assertEquals(SearchType.All, created.type)
        assertEquals(1, created.pager.refreshCalls)
    }

    @Test
    fun `pagination results deduplicate and ignore unknown items`() = runTest(dispatcher) {
        viewModel.onQueryChange("kotlin")
        viewModel.onSearch()
        advanceUntilIdle()
        val pager = fake.created[0].pager

        pager.emit(
            PagingState(
                items = listOf(
                    sampleVideoItem("BV1", "<em class=\"keyword\">Kotlin</em> 教程"),
                    sampleVideoItem("BV1", "重复"),
                    SearchItem.Unknown(rawType = "live", title = "直播"),
                    sampleUserItem(42L),
                    sampleUserItem(42L, "重复用户"),
                ),
                initialized = true,
                refreshing = false,
                end = false,
            ),
        )
        advanceUntilIdle()

        val firstPage = viewModel.uiState.value
        assertEquals(listOf("video:BV1", "user:42"), firstPage.results.map { it.key })
        val video = firstPage.results.first() as SearchResultItem.Video
        assertEquals("Kotlin 教程", video.card.title)

        pager.emit(
            pager.state.value.copy(
                items = listOf(
                    sampleVideoItem("BV1"),
                    sampleVideoItem("BV2"),
                    sampleUserItem(42L),
                    sampleUserItem(43L),
                ),
                loadingMore = false,
                initialized = true,
            ),
        )
        advanceUntilIdle()
        assertEquals(
            listOf("video:BV1", "video:BV2", "user:42", "user:43"),
            viewModel.uiState.value.results.map { it.key },
        )

        viewModel.onListScrolled(3)
        assertEquals(3, pager.lastVisibleIndex)
    }

    @Test
    fun `history delete opens confirmation and confirm clears history`() = runTest(dispatcher) {
        fake.historyFlow.value = listOf("kotlin", "compose")
        advanceUntilIdle()

        viewModel.onDeleteHistory("compose")
        advanceUntilIdle()
        assertEquals(listOf("compose"), fake.deleteHistoryCalls)
        assertEquals(listOf("kotlin"), viewModel.uiState.value.history)

        viewModel.onRequestClearHistory()
        assertTrue(viewModel.uiState.value.showClearHistoryDialog)
        viewModel.onDismissClearHistory()
        assertFalse(viewModel.uiState.value.showClearHistoryDialog)
        assertEquals(0, fake.clearHistoryCalls)

        viewModel.onRequestClearHistory()
        viewModel.onConfirmClearHistory()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.showClearHistoryDialog)
        assertEquals(1, fake.clearHistoryCalls)
        assertTrue(viewModel.uiState.value.history.isEmpty())
    }

    @Test
    fun `clicking history submits immediately and writes history`() = runTest(dispatcher) {
        fake.historyFlow.value = listOf("compose")
        advanceUntilIdle()

        viewModel.onHistoryClick("compose")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("compose", state.query)
        assertEquals("compose", state.submittedQuery)
        assertTrue("compose" in fake.addHistoryCalls)
        assertEquals(1, fake.created.size)
        assertEquals("compose", fake.created[0].keyword)
    }

    @Test
    fun `empty result marks state empty after initialization`() = runTest(dispatcher) {
        viewModel.onQueryChange("nothing")
        viewModel.onSearch()
        advanceUntilIdle()
        val pager = fake.created[0].pager

        pager.emit(PagingState(initialized = true, refreshing = false, end = true))
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.isEmpty)
        assertFalse(state.isInitialLoading)
        assertNull(state.initialError)
    }

    @Test
    fun `refresh failure exposes retry and recovers without losing keyword`() = runTest(dispatcher) {
        viewModel.onQueryChange("kotlin")
        viewModel.onSearch()
        advanceUntilIdle()
        val pager = fake.created[0].pager

        pager.emit(
            PagingState(
                initialized = true,
                refreshing = false,
                refreshError = AppError.NetworkUnavailable,
            ),
        )
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertEquals(AppError.NetworkUnavailable, failed.initialError)
        assertEquals("kotlin", failed.query)

        viewModel.onRetry()
        assertEquals(1, pager.retryCalls)

        pager.emit(
            PagingState(
                items = listOf(sampleVideoItem("BV1")),
                initialized = true,
                refreshing = false,
                end = true,
            ),
        )
        advanceUntilIdle()
        val recovered = viewModel.uiState.value
        assertNull(recovered.refreshError)
        assertEquals(1, recovered.results.size)
    }

    @Test
    fun `load more failure exposes retry without dropping existing results`() = runTest(dispatcher) {
        viewModel.onQueryChange("kotlin")
        viewModel.onSearch()
        advanceUntilIdle()
        val pager = fake.created[0].pager
        pager.emit(
            PagingState(
                items = listOf(sampleVideoItem("BV1")),
                initialized = true,
                refreshing = false,
            ),
        )
        advanceUntilIdle()

        pager.emit(
            pager.state.value.copy(
                loadingMore = false,
                loadMoreError = AppError.Timeout,
            ),
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(AppError.Timeout, state.loadMoreError)
        assertEquals(1, state.results.size)
        viewModel.onRetryLoadMore()
        assertEquals(1, pager.retryLoadMoreCalls)
    }

    @Test
    fun `tab switch creates pager lazily and reuses it when returning`() = runTest(dispatcher) {
        viewModel.onQueryChange("kotlin")
        viewModel.onSearch()
        advanceUntilIdle()
        val allPager = fake.created[0].pager
        allPager.emit(
            PagingState(
                items = listOf(sampleVideoItem("BV1")),
                initialized = true,
                end = true,
            ),
        )
        advanceUntilIdle()

        viewModel.onTabSelected(SearchTab.Video)
        advanceUntilIdle()
        assertEquals(2, fake.created.size)
        val videoPager = fake.created[1].pager
        assertEquals(SearchType.Video, fake.created[1].type)
        assertEquals(1, videoPager.refreshCalls)
        assertEquals(SearchTab.Video, viewModel.uiState.value.selectedTab)

        videoPager.emit(
            PagingState(
                items = listOf(sampleVideoItem("BV2")),
                initialized = true,
                end = true,
            ),
        )
        advanceUntilIdle()
        assertEquals(listOf("video:BV2"), viewModel.uiState.value.results.map { it.key })

        viewModel.onTabSelected(SearchTab.User)
        advanceUntilIdle()
        assertEquals(3, fake.created.size)
        assertEquals(SearchType.User, fake.created[2].type)
        val userPager = fake.created[2].pager
        userPager.emit(
            PagingState(
                items = listOf(sampleUserItem(7L)),
                initialized = true,
                end = true,
            ),
        )
        advanceUntilIdle()
        assertEquals(listOf("user:7"), viewModel.uiState.value.results.map { it.key })

        viewModel.onTabSelected(SearchTab.Video)
        advanceUntilIdle()
        assertEquals(3, fake.created.size)
        assertEquals(1, videoPager.refreshCalls)
        assertEquals(listOf("video:BV2"), viewModel.uiState.value.results.map { it.key })
    }

    @Test
    fun `new keyword cancels old pager scope and resets to all tab`() = runTest(dispatcher) {
        viewModel.onQueryChange("kotlin")
        viewModel.onSearch()
        advanceUntilIdle()
        val oldScope = fake.created[0].scope
        viewModel.onTabSelected(SearchTab.Video)
        advanceUntilIdle()

        viewModel.onQueryChange("compose")
        viewModel.onSearch()
        advanceUntilIdle()

        assertTrue(oldScope.coroutineContext[Job]?.isCancelled == true)
        assertEquals(SearchTab.All, viewModel.uiState.value.selectedTab)
        assertEquals(3, fake.created.size)
        assertEquals("compose", fake.created.last().keyword)
        assertEquals(listOf("kotlin", "compose"), fake.addHistoryCalls)
    }

    @Test
    fun `initial query starts search automatically`() = runTest(dispatcher) {
        val initialViewModel = SearchViewModel(fake, initialQuery = "  kotlin  ")
        advanceUntilIdle()

        val state = initialViewModel.uiState.value
        assertEquals("kotlin", state.query)
        assertEquals("kotlin", state.submittedQuery)
        assertEquals(1, fake.created.size)
        assertEquals("kotlin", fake.created[0].keyword)
        assertEquals(1, fake.created[0].pager.refreshCalls)
        assertNotNull(fake.created[0].pager)
    }

    @Test
    fun `editing submitted query hides results until next submit`() = runTest(dispatcher) {
        fake.historyFlow.value = listOf("kotlin 协程", "compose")
        advanceUntilIdle()
        viewModel.onQueryChange("kotlin")
        viewModel.onSearch()
        advanceUntilIdle()
        fake.created[0].pager.emit(
            PagingState(
                items = listOf(sampleVideoItem("BV1")),
                initialized = true,
                end = true,
            ),
        )
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.showingResults)

        viewModel.onQueryChange("kotlin 协")
        advanceUntilIdle()
        val editing = viewModel.uiState.value
        assertFalse(editing.showingResults)
        assertTrue(editing.showSuggestions)
        assertEquals(listOf("kotlin 协程"), editing.suggestions)
        assertEquals(1, fake.created.size)
    }

    @Test
    fun `suggestion request waits for full debounce and trims keyword`() = runTest(dispatcher) {
        fake.historyFlow.value = listOf("洛天依 历史")
        fake.suggestionsHandler = { AppResult.Success(listOf("洛天依 远程")) }
        advanceUntilIdle()

        viewModel.onQueryChange("  洛天依  ")
        advanceTimeBy(SearchViewModel.DEBOUNCE_MS - 1)
        runCurrent()
        assertTrue(fake.suggestionCalls.isEmpty())
        assertTrue(viewModel.uiState.value.suggestions.isEmpty())

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("洛天依"), fake.suggestionCalls)
        assertEquals(
            listOf("洛天依 远程", "洛天依 历史"),
            viewModel.uiState.value.suggestions,
        )
        assertTrue(fake.addHistoryCalls.isEmpty())
    }

    @Test
    fun `debounced suggestion request cancels old request and applies latest`() = runTest(dispatcher) {
        val firstStarted = CompletableDeferred<Unit>()
        val firstCancelled = CompletableDeferred<Unit>()
        val firstGate = CompletableDeferred<Unit>()
        fake.suggestionsHandler = { query ->
            if (query == "k") {
                firstStarted.complete(Unit)
                try {
                    firstGate.await()
                    AppResult.Success(listOf("k 旧远程"))
                } catch (cancellation: CancellationException) {
                    firstCancelled.complete(Unit)
                    throw cancellation
                }
            } else {
                AppResult.Success(listOf("ko 新远程"))
            }
        }

        viewModel.onQueryChange("k")
        advanceTimeBy(SearchViewModel.DEBOUNCE_MS)
        runCurrent()
        assertTrue(firstStarted.isCompleted)
        assertEquals(listOf("k"), fake.suggestionCalls)

        viewModel.onQueryChange("ko")
        runCurrent()
        assertTrue(firstCancelled.isCompleted)

        advanceTimeBy(SearchViewModel.DEBOUNCE_MS - 1)
        runCurrent()
        assertEquals(listOf("k"), fake.suggestionCalls)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("k", "ko"), fake.suggestionCalls)
        assertEquals(listOf("ko 新远程"), viewModel.uiState.value.suggestions)
    }

    @Test
    fun `remote and local suggestions merge remote first case insensitive and capped`() = runTest(dispatcher) {
        fake.historyFlow.value = listOf(
            "Kotlin 教程",
            "kotlin 入门",
            "kotlin 协程",
            "kotlin 高级",
            "compose 教程",
        )
        fake.suggestionsHandler = {
            AppResult.Success(
                listOf(
                    "kotlin 教程",
                    "Kotlin 远程一",
                    "KOTLIN 远程一",
                    "  kotlin 远程二  ",
                    "",
                    "   ",
                    "kotlin 三",
                    "kotlin 四",
                    "kotlin 五",
                    "kotlin 六",
                    "kotlin 七",
                ),
            )
        }
        advanceUntilIdle()

        viewModel.onQueryChange("KOTLIN")
        advanceUntilIdle()

        assertEquals(
            listOf(
                "kotlin 教程",
                "Kotlin 远程一",
                "kotlin 远程二",
                "kotlin 三",
                "kotlin 四",
                "kotlin 五",
                "kotlin 六",
                "kotlin 七",
            ),
            viewModel.uiState.value.suggestions,
        )
    }

    @Test
    fun `remote failure or empty silently keeps local suggestions`() = runTest(dispatcher) {
        fake.historyFlow.value = listOf("kotlin 协程", "kotlin 入门")
        advanceUntilIdle()

        fake.suggestionsHandler = { AppResult.Failure(AppError.NetworkUnavailable) }
        viewModel.onQueryChange("kotlin")
        advanceUntilIdle()
        assertEquals(listOf("kotlin 协程", "kotlin 入门"), viewModel.uiState.value.suggestions)

        fake.suggestionsHandler = { AppResult.Success(emptyList()) }
        viewModel.onQueryChange("kotlin")
        advanceUntilIdle()
        assertEquals(listOf("kotlin 协程", "kotlin 入门"), viewModel.uiState.value.suggestions)
        assertEquals(listOf("kotlin", "kotlin"), fake.suggestionCalls)
        assertTrue(fake.addHistoryCalls.isEmpty())
    }

    @Test
    fun `stale suggestion response is discarded after query changes`() = runTest(dispatcher) {
        val oldStarted = CompletableDeferred<Unit>()
        val oldGate = CompletableDeferred<Unit>()
        fake.suggestionsHandler = { query ->
            if (query == "k") {
                oldStarted.complete(Unit)
                try {
                    oldGate.await()
                    AppResult.Success(listOf("k 过期远程"))
                } catch (_: CancellationException) {
                    AppResult.Success(listOf("k 过期远程"))
                }
            } else {
                AppResult.Success(listOf("ko 新远程"))
            }
        }

        viewModel.onQueryChange("k")
        advanceTimeBy(SearchViewModel.DEBOUNCE_MS)
        runCurrent()
        assertTrue(oldStarted.isCompleted)

        viewModel.onQueryChange("ko")
        runCurrent()
        assertTrue(viewModel.uiState.value.suggestions.isEmpty())

        advanceTimeBy(SearchViewModel.DEBOUNCE_MS)
        runCurrent()
        assertEquals(listOf("ko 新远程"), viewModel.uiState.value.suggestions)
    }

    @Test
    fun `history flow update does not overwrite remote suggestions`() = runTest(dispatcher) {
        fake.historyFlow.value = listOf("kotlin 协程", "kotlin 入门")
        fake.suggestionsHandler = { AppResult.Success(listOf("kotlin 远程")) }
        advanceUntilIdle()

        viewModel.onQueryChange("kotlin")
        advanceUntilIdle()
        assertEquals(
            listOf("kotlin 远程", "kotlin 协程", "kotlin 入门"),
            viewModel.uiState.value.suggestions,
        )

        fake.historyFlow.value = listOf("kotlin 新历史", "kotlin 协程")
        advanceUntilIdle()
        assertEquals(listOf("kotlin 新历史", "kotlin 协程"), viewModel.uiState.value.history)
        assertEquals(
            listOf("kotlin 远程", "kotlin 新历史", "kotlin 协程"),
            viewModel.uiState.value.suggestions,
        )
    }
}
