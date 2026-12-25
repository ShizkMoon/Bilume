package app.bilume.feature.home

import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.PageResult
import app.bilume.core.data.feed.FeedTab
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.HomePreferences
import app.bilume.core.datastore.HomeTab
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var feedSource: FakeHomeFeedSource
    private lateinit var settings: FakeHomeSettingsRepository
    private lateinit var history: FakeHomeHistorySource

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        feedSource = FakeHomeFeedSource(dispatcher)
        settings = FakeHomeSettingsRepository()
        history = FakeHomeHistorySource()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        withSettings: Boolean = false,
        withHistory: Boolean = false,
    ): HomeViewModel = HomeViewModel(
        feedSource = feedSource,
        settingsRepository = if (withSettings) settings else null,
        historySource = if (withHistory) history else null,
        ioDispatcher = dispatcher,
    )

    @Test
    fun `initial load without snapshot shows skeleton then refreshed content`() = runTest(dispatcher) {
        feedSource.loadHandler = { _, key ->
            if (key == null) {
                PageResult(items = listOf(sampleVideo("BV1"), sampleVideo("BV2")), nextKey = "2")
            } else {
                PageResult(end = true)
            }
        }
        val viewModel = createViewModel()

        val initial = viewModel.uiState.value
        assertEquals(FeedTab.Recommend, initial.selectedTab)
        assertEquals(listOf(FeedTab.Recommend, FeedTab.Popular), initial.tabs)
        assertTrue(initial.feed(FeedTab.Recommend).loading)

        advanceUntilIdle()
        val feed = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertFalse(feed.loading)
        assertFalse(feed.refreshing)
        assertEquals(listOf("BV1", "BV2"), feed.items.map { it.id })
        assertEquals(1, feedSource.loadCount(FeedTab.Recommend))
        assertNull(feed.refreshError)
    }

    @Test
    fun `snapshot shows first and is replaced when refresh succeeds`() = runTest(dispatcher) {
        feedSource.snapshots[FeedTab.Recommend] = sampleSnapshot("BVsnap", nextKey = "2")
        val gate = CompletableDeferred<Unit>()
        feedSource.loadHandler = { _, _ ->
            gate.await()
            PageResult(items = listOf(sampleVideo("BVfresh")), end = true)
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        val fromSnapshot = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertFalse(fromSnapshot.loading)
        assertTrue(fromSnapshot.refreshing)
        assertEquals(listOf("BVsnap"), fromSnapshot.items.map { it.id })

        gate.complete(Unit)
        advanceUntilIdle()
        val refreshed = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertFalse(refreshed.refreshing)
        assertEquals(listOf("BVfresh"), refreshed.items.map { it.id })
    }

    @Test
    fun `refresh failure keeps snapshot and exposes inline retry state`() = runTest(dispatcher) {
        feedSource.snapshots[FeedTab.Recommend] = sampleSnapshot("BVsnap", nextKey = "2")
        feedSource.loadHandler = { _, _ -> throw AppException(AppError.NetworkUnavailable) }
        val viewModel = createViewModel()
        advanceUntilIdle()

        val feed = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertFalse(feed.loading)
        assertFalse(feed.refreshing)
        assertEquals(listOf("BVsnap"), feed.items.map { it.id })
        assertEquals(AppError.NetworkUnavailable, feed.refreshError)
        assertEquals(AppError.NetworkUnavailable, feed.inlineError)
        assertNull(feed.fullError)
        assertFalse(feed.isEmpty)

    }

    @Test
    fun `snapshot read failure falls back to network refresh`() = runTest(dispatcher) {
        feedSource.snapshotFailure = IllegalStateException("corrupt snapshot")
        feedSource.loadHandler = { _, _ ->
            PageResult(items = listOf(sampleVideo("BV1")), end = true)
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        val feed = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertEquals(listOf("BV1"), feed.items.map { it.id })
        assertNull(feed.refreshError)
    }

    @Test
    fun `refresh failure without data shows full page error and retry recovers`() = runTest(dispatcher) {
        var fail = true
        val retryGate = CompletableDeferred<Unit>()
        feedSource.loadHandler = { _, _ ->
            if (fail) throw AppException(AppError.NetworkUnavailable)
            retryGate.await()
            PageResult(items = listOf(sampleVideo("BV1")), end = true)
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        val errorState = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertFalse(errorState.loading)
        assertEquals(AppError.NetworkUnavailable, errorState.fullError)
        assertNull(errorState.inlineError)
        assertFalse(errorState.isEmpty)

        fail = false
        viewModel.onRetryRefresh(FeedTab.Recommend)
        runCurrent()
        val retrying = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertTrue(retrying.loading)
        assertNull(retrying.refreshError)

        retryGate.complete(Unit)
        advanceUntilIdle()
        val loaded = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertEquals(listOf("BV1"), loaded.items.map { it.id })
        assertNull(loaded.fullError)
        assertFalse(loaded.loading)
    }

    @Test
    fun `empty refresh result shows empty state`() = runTest(dispatcher) {
        feedSource.loadHandler = { _, _ -> PageResult(items = emptyList(), end = true) }
        val viewModel = createViewModel()
        advanceUntilIdle()

        val feed = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertFalse(feed.loading)
        assertTrue(feed.isEmpty)
        assertNull(feed.refreshError)
        assertTrue(feed.items.isEmpty())
    }

    @Test
    fun `load more merges only new bvids and stops at end`() = runTest(dispatcher) {
        feedSource.loadHandler = { _, key ->
            when (key) {
                null -> PageResult(items = listOf(sampleVideo("BV1"), sampleVideo("BV2")), nextKey = "p2")
                "p2" -> PageResult(
                    items = listOf(sampleVideo("BV2"), sampleVideo("BV3")),
                    nextKey = "p3",
                )
                else -> PageResult(items = listOf(sampleVideo("BV3"), sampleVideo("BV4")))
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onVisibleItemChanged(FeedTab.Recommend, 0)
        advanceUntilIdle()
        val secondPage = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertEquals(listOf("BV1", "BV2", "BV3"), secondPage.items.map { it.id })
        assertFalse(secondPage.end)
        assertEquals(1, feedSource.loadCount(FeedTab.Recommend, "p2"))

        viewModel.onVisibleItemChanged(FeedTab.Recommend, 2)
        advanceUntilIdle()
        val thirdPage = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertEquals(listOf("BV1", "BV2", "BV3", "BV4"), thirdPage.items.map { it.id })
        assertTrue(thirdPage.end)
        assertEquals(1, feedSource.loadCount(FeedTab.Recommend, "p3"))

        val loadsBefore = feedSource.loads.size
        viewModel.onVisibleItemChanged(FeedTab.Recommend, 3)
        advanceUntilIdle()
        assertEquals(loadsBefore, feedSource.loads.size)
    }

    @Test
    fun `concurrent load more requests are deduplicated while in flight`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        feedSource.loadHandler = { _, key ->
            if (key == null) {
                PageResult(items = listOf(sampleVideo("BV1")), nextKey = "p2")
            } else {
                gate.await()
                PageResult(items = listOf(sampleVideo("BV2")), end = true)
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onVisibleItemChanged(FeedTab.Recommend, 0)
        viewModel.onVisibleItemChanged(FeedTab.Recommend, 0)
        runCurrent()
        assertTrue(viewModel.uiState.value.feed(FeedTab.Recommend).loadingMore)
        assertEquals(1, feedSource.loadCount(FeedTab.Recommend, "p2"))

        gate.complete(Unit)
        advanceUntilIdle()
        val feed = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertFalse(feed.loadingMore)
        assertEquals(listOf("BV1", "BV2"), feed.items.map { it.id })
        assertEquals(1, feedSource.loadCount(FeedTab.Recommend, "p2"))
    }

    @Test
    fun `load more failure keeps items and retry recovers`() = runTest(dispatcher) {
        var failNextPage = true
        feedSource.loadHandler = { _, key ->
            when {
                key == null -> PageResult(items = listOf(sampleVideo("BV1")), nextKey = "p2")
                failNextPage -> {
                    failNextPage = false
                    throw AppException(AppError.Timeout)
                }
                else -> PageResult(items = listOf(sampleVideo("BV2")), end = true)
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onVisibleItemChanged(FeedTab.Recommend, 0)
        advanceUntilIdle()
        val failed = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertEquals(listOf("BV1"), failed.items.map { it.id })
        assertEquals(AppError.Timeout, failed.loadMoreError)
        assertNull(failed.refreshError)

        // 错误未清除时不自动预取
        viewModel.onVisibleItemChanged(FeedTab.Recommend, 0)
        advanceUntilIdle()
        assertEquals(1, feedSource.loadCount(FeedTab.Recommend, "p2"))

        viewModel.onRetryLoadMore(FeedTab.Recommend)
        advanceUntilIdle()
        val recovered = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertEquals(listOf("BV1", "BV2"), recovered.items.map { it.id })
        assertNull(recovered.loadMoreError)
        assertTrue(recovered.end)
    }

    @Test
    fun `pull to refresh keeps existing items visible while reloading`() = runTest(dispatcher) {
        var firstLoad = true
        val gate = CompletableDeferred<Unit>()
        feedSource.loadHandler = { _, _ ->
            if (firstLoad) {
                firstLoad = false
                PageResult(items = listOf(sampleVideo("BV1")), nextKey = "p2")
            } else {
                gate.await()
                PageResult(items = listOf(sampleVideo("BV2")), end = true)
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onRefresh(FeedTab.Recommend)
        runCurrent()
        val refreshing = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertTrue(refreshing.refreshing)
        assertFalse(refreshing.loading)
        assertEquals(listOf("BV1"), refreshing.items.map { it.id })

        gate.complete(Unit)
        advanceUntilIdle()
        val refreshed = viewModel.uiState.value.feed(FeedTab.Recommend)
        assertFalse(refreshed.refreshing)
        assertEquals(listOf("BV2"), refreshed.items.map { it.id })
    }

    @Test
    fun `repeated failure keeps refresh error state after retry`() = runTest(dispatcher) {
        feedSource.loadHandler = { _, _ -> throw AppException(AppError.Timeout) }
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(AppError.Timeout, viewModel.uiState.value.feed(FeedTab.Recommend).refreshError)

        viewModel.onRetryRefresh(FeedTab.Recommend)
        advanceUntilIdle()
        assertEquals(AppError.Timeout, viewModel.uiState.value.feed(FeedTab.Recommend).refreshError)
    }

    @Test
    fun `switching tabs keeps independent state and loads each tab once`() = runTest(dispatcher) {
        feedSource.loadHandler = { tab, _ ->
            when (tab) {
                FeedTab.Recommend -> PageResult(items = listOf(sampleVideo("BVrec")), nextKey = "r2")
                FeedTab.Popular -> PageResult(items = listOf(sampleVideo("BVpop")), end = true)
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertFalse(feedSource.pagers.getValue(FeedTab.Popular).state.value.initialized)
        assertEquals(0, feedSource.loadCount(FeedTab.Popular))

        viewModel.onTabSelected(FeedTab.Popular)
        advanceUntilIdle()
        assertEquals(FeedTab.Popular, viewModel.uiState.value.selectedTab)
        assertEquals(listOf("BVpop"), viewModel.uiState.value.feed(FeedTab.Popular).items.map { it.id })
        assertEquals(1, feedSource.loadCount(FeedTab.Popular))

        viewModel.onTabSelected(FeedTab.Recommend)
        advanceUntilIdle()
        assertEquals(listOf("BVrec"), viewModel.uiState.value.feed(FeedTab.Recommend).items.map { it.id })
        assertEquals(1, feedSource.loadCount(FeedTab.Recommend))
        assertEquals(1, feedSource.loadCount(FeedTab.Popular))

        viewModel.onTabSelected(FeedTab.Popular)
        advanceUntilIdle()
        assertEquals(1, feedSource.loadCount(FeedTab.Popular))
        assertEquals(listOf("BVpop"), viewModel.uiState.value.feed(FeedTab.Popular).items.map { it.id })
    }

    @Test
    fun `unselected tab pager is not collected until tab becomes active`() = runTest(dispatcher) {
        feedSource.loadHandler = { tab, _ ->
            when (tab) {
                FeedTab.Recommend -> PageResult(items = listOf(sampleVideo("BVrec")), end = true)
                FeedTab.Popular -> PageResult(items = listOf(sampleVideo("BVpop")), end = true)
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(setOf(FeedTab.Recommend), viewModel.uiState.value.feeds.keys)

        feedSource.pagers.getValue(FeedTab.Popular).refresh()
        advanceUntilIdle()
        assertEquals(1, feedSource.loadCount(FeedTab.Popular))
        assertEquals(setOf(FeedTab.Recommend), viewModel.uiState.value.feeds.keys)
        assertTrue(viewModel.uiState.value.feed(FeedTab.Popular).items.isEmpty())

        viewModel.onTabSelected(FeedTab.Popular)
        advanceUntilIdle()
        assertEquals(listOf("BVpop"), viewModel.uiState.value.feed(FeedTab.Popular).items.map { it.id })
        assertEquals(1, feedSource.loadCount(FeedTab.Popular))
    }

    @Test
    fun `switching tabs stops collecting previous pager and resumes with current state`() = runTest(dispatcher) {
        var recommendItems = listOf(sampleVideo("BVrec1"))
        feedSource.loadHandler = { tab, _ ->
            when (tab) {
                FeedTab.Recommend -> PageResult(items = recommendItems, end = true)
                FeedTab.Popular -> PageResult(items = listOf(sampleVideo("BVpop")), end = true)
            }
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(listOf("BVrec1"), viewModel.uiState.value.feed(FeedTab.Recommend).items.map { it.id })

        viewModel.onTabSelected(FeedTab.Popular)
        advanceUntilIdle()
        assertEquals(listOf("BVpop"), viewModel.uiState.value.feed(FeedTab.Popular).items.map { it.id })

        recommendItems = listOf(sampleVideo("BVrec2"))
        feedSource.pagers.getValue(FeedTab.Recommend).refresh()
        advanceUntilIdle()
        assertEquals(listOf("BVrec1"), viewModel.uiState.value.feed(FeedTab.Recommend).items.map { it.id })

        viewModel.onTabSelected(FeedTab.Recommend)
        advanceUntilIdle()
        assertEquals(listOf("BVrec2"), viewModel.uiState.value.feed(FeedTab.Recommend).items.map { it.id })
    }

    @Test
    fun `settings tab order selects first tab and updates tab list`() = runTest(dispatcher) {
        settings.publish(
            AppPreferences(
                home = HomePreferences(tabOrder = listOf(HomeTab.Popular, HomeTab.Recommend)),
            ),
        )
        feedSource.loadHandler = { tab, _ ->
            PageResult(items = listOf(sampleVideo("BV${tab.key}")), end = true)
        }
        val viewModel = createViewModel(withSettings = true)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf(FeedTab.Popular, FeedTab.Recommend), state.tabs)
        assertEquals(FeedTab.Popular, state.selectedTab)
        assertEquals(listOf("BVpopular"), state.feed(FeedTab.Popular).items.map { it.id })
        assertEquals(0, feedSource.loadCount(FeedTab.Recommend))
    }

    @Test
    fun `continue watching keeps partial progress items only and caps at limit`() = runTest(dispatcher) {
        val historyItems = listOf(
            sampleHistory("BVdone", progressMs = 100_000L, durationMs = 100_000L),
            sampleHistory("BVstart", progressMs = 3_000L, durationMs = 100_000L),
            sampleHistory("BVunknown", progressMs = 30_000L, durationMs = 0L),
            sampleHistory("", progressMs = 30_000L, durationMs = 100_000L),
            sampleHistory("BVkeep1", progressMs = 30_000L, durationMs = 100_000L),
            sampleHistory("BVkeep2", progressMs = 50_000L, durationMs = 100_000L),
        ) + (1..12).map { index ->
            sampleHistory("BVmore$index", progressMs = 10_000L, durationMs = 100_000L)
        }
        history.flow.value = historyItems
        feedSource.loadHandler = { _, _ -> PageResult(end = true) }
        val viewModel = createViewModel(withHistory = true)
        advanceUntilIdle()

        val items = viewModel.uiState.value.continueWatching
        assertEquals(HomeViewModel.CONTINUE_WATCHING_LIMIT, items.size)
        assertEquals("BVkeep1", items.first().bvid)
        assertEquals("BVkeep2", items[1].bvid)
        assertTrue(items.none { it.bvid == "BVdone" || it.bvid == "BVstart" })
        assertTrue(items.all { it.bvid.isNotBlank() })
        assertNotNull(items.first().progressFraction.takeIf { it in 0f..1f })
    }

    @Test
    fun `continue watching maps cover duration and progress from history`() = runTest(dispatcher) {
        history.flow.value = listOf(
            sampleHistory(
                "BVmap",
                progressMs = 30_000L,
                durationMs = 100_000L,
                title = "映射测试",
                coverUrl = "https://i0.hdslb.com/bfs/archive/map.jpg",
                upName = "映射 UP",
                cid = 42L,
            ),
        )
        feedSource.loadHandler = { _, _ -> PageResult(end = true) }
        val viewModel = createViewModel(withHistory = true)
        advanceUntilIdle()

        val item = viewModel.uiState.value.continueWatching.single()
        assertEquals("BVmap", item.bvid)
        assertEquals("映射测试", item.title)
        assertEquals("映射 UP", item.upName)
        assertEquals("https://i0.hdslb.com/bfs/archive/map.jpg", item.coverUrl)
        assertEquals(100_000L, item.durationMs)
        assertEquals(30_000L, item.progressMs)
        assertEquals(0.3f, item.progressFraction)
        assertEquals(42L, item.cid)
    }

    @Test
    fun `continue watching keeps blank cover url for placeholder fallback`() = runTest(dispatcher) {
        history.flow.value = listOf(
            sampleHistory("BVblank", progressMs = 20_000L, durationMs = 100_000L, coverUrl = ""),
        )
        feedSource.loadHandler = { _, _ -> PageResult(end = true) }
        val viewModel = createViewModel(withHistory = true)
        advanceUntilIdle()

        val item = viewModel.uiState.value.continueWatching.single()
        assertEquals("BVblank", item.bvid)
        assertEquals("", item.coverUrl)
        assertEquals(100_000L, item.durationMs)
    }

    @Test
    fun `unchanged continue watching mapping does not emit new ui state`() = runTest(dispatcher) {
        history.flow.value = listOf(
            sampleHistory("BVmap", progressMs = 30_000L, durationMs = 100_000L),
        )
        feedSource.loadHandler = { _, _ -> PageResult(end = true) }
        val viewModel = createViewModel(withHistory = true)
        advanceUntilIdle()
        val before = viewModel.uiState.value
        var emissions = 0
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.drop(1).collect { emissions += 1 }
        }
        runCurrent()

        history.flow.value = listOf(
            sampleHistory("BVmap", progressMs = 30_000L, durationMs = 100_000L)
                .copy(updatedAtSec = 1_700_000_100L),
        )
        advanceUntilIdle()

        assertEquals(0, emissions)
        assertSame(before, viewModel.uiState.value)
        job.cancel()
    }
}
