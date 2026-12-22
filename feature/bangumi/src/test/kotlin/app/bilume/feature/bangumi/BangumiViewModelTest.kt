package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.PgcSeason
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class BangumiViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var endpoint: FakePgcEndpoint

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        endpoint = FakePgcEndpoint()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(seasonIds: List<Long> = emptyList()): BangumiViewModel =
        BangumiViewModel(
            repository = testPgcRepository(endpoint, dispatcher),
            seasonIds = seasonIds,
        )

    @Test
    fun `unconfigured list enters gate state without fabricating data`() = runTest(dispatcher) {
        val viewModel = createViewModel()

        advanceUntilIdle()

        assertEquals(BangumiContent.GateUnavailable, viewModel.uiState.value.content)
        // seasonIds 为空时仓库在参数校验阶段直接返回 Unknown(IllegalArgumentException)，不触达端点。
        assertEquals(0, endpoint.seasonCalls)
        assertEquals(null, endpoint.lastSeasonId)
    }

    @Test
    fun `gate error from endpoint maps to gate then retry loads seasons`() = runTest(dispatcher) {
        val viewModel = createViewModel(listOf(1001L))

        advanceUntilIdle()

        assertEquals(BangumiContent.GateUnavailable, viewModel.uiState.value.content)
        assertEquals(1001L, endpoint.lastSeasonId)
        assertEquals(1, endpoint.seasonCalls)

        endpoint.seasonHandler = { _, _ ->
            AppResult.Success(
                PgcSeason(
                    seasonId = 1001L,
                    title = "测试番剧",
                    total = 12,
                    isFinish = true,
                ),
            )
        }
        viewModel.retry()

        assertEquals(BangumiContent.Loading, viewModel.uiState.value.content)
        assertFalse(viewModel.uiState.value.isRefreshing)

        advanceUntilIdle()

        val content = assertIs<BangumiContent.Seasons>(viewModel.uiState.value.content)
        assertEquals(
            listOf(
                BangumiItemUi(
                    seasonId = 1001L,
                    title = "测试番剧",
                    episodeLabel = "全 12 集",
                    statusLabel = "已完结",
                ),
            ),
            content.items,
        )
        assertEquals(2, endpoint.seasonCalls)
    }

    @Test
    fun `pending season request exposes loading until data arrives`() = runTest(dispatcher) {
        val deferred = CompletableDeferred<AppResult<PgcSeason>>()
        endpoint.seasonHandler = { _, _ -> deferred.await() }
        val viewModel = createViewModel(listOf(1L))

        runCurrent()

        assertEquals(BangumiContent.Loading, viewModel.uiState.value.content)

        deferred.complete(
            AppResult.Success(
                PgcSeason(
                    seasonId = 1L,
                    title = "加载中番剧",
                    total = 6,
                    isFinish = false,
                ),
            ),
        )
        advanceUntilIdle()

        val content = assertIs<BangumiContent.Seasons>(viewModel.uiState.value.content)
        assertEquals("加载中番剧", content.items.single().title)
        assertEquals("共 6 集", content.items.single().episodeLabel)
        assertEquals("连载中", content.items.single().statusLabel)
    }

    @Test
    fun `empty or titleless season becomes empty state`() = runTest(dispatcher) {
        endpoint.seasonHandler = { _, _ ->
            AppResult.Success(PgcSeason(seasonId = 0L, title = "   "))
        }
        val viewModel = createViewModel(listOf(7L))

        advanceUntilIdle()

        assertEquals(BangumiContent.Empty, viewModel.uiState.value.content)
    }

    @Test
    fun `non gate error maps through core ui and retry recovers`() = runTest(dispatcher) {
        endpoint.seasonHandler = { _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        val viewModel = createViewModel(listOf(9L))

        advanceUntilIdle()

        val error = assertIs<BangumiContent.Error>(viewModel.uiState.value.content)
        assertEquals("网络不可用", error.message.title)
        assertEquals("检查网络连接后重试", error.message.description)
        assertTrue(error.message.canRetry)

        endpoint.seasonHandler = { _, _ ->
            AppResult.Success(PgcSeason(seasonId = 9L, title = "恢复番剧", total = 3, isFinish = true))
        }
        viewModel.retry()
        advanceUntilIdle()

        val content = assertIs<BangumiContent.Seasons>(viewModel.uiState.value.content)
        assertEquals("恢复番剧", content.items.single().title)
    }

    @Test
    fun `refresh failure keeps loaded seasons and surfaces refresh error`() = runTest(dispatcher) {
        endpoint.seasonHandler = { _, _ ->
            AppResult.Success(PgcSeason(seasonId = 1L, title = "番剧一", total = 12, isFinish = true))
        }
        val viewModel = createViewModel(listOf(1L))
        advanceUntilIdle()
        val initial = assertIs<BangumiContent.Seasons>(viewModel.uiState.value.content)

        endpoint.seasonHandler = { _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        viewModel.refresh()

        assertTrue(viewModel.uiState.value.isRefreshing)
        assertEquals(initial, viewModel.uiState.value.content)

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isRefreshing)
        assertEquals(initial, state.content)
        assertEquals("网络不可用", state.refreshError?.title)
        assertEquals("检查网络连接后重试", state.refreshError?.description)
    }

    @Test
    fun `refresh gate error keeps loaded seasons with gate refresh message`() = runTest(dispatcher) {
        endpoint.seasonHandler = { _, _ ->
            AppResult.Success(PgcSeason(seasonId = 1L, title = "番剧一", total = 12, isFinish = true))
        }
        val viewModel = createViewModel(listOf(1L))
        advanceUntilIdle()
        val initial = assertIs<BangumiContent.Seasons>(viewModel.uiState.value.content)

        endpoint.seasonHandler = { _, _ -> AppResult.Failure(testPgcGateError) }
        viewModel.refresh()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(initial, state.content)
        assertEquals(PGC_GATE_TITLE, state.refreshError?.title)
        assertEquals(PGC_GATE_DESCRIPTION, state.refreshError?.description)
    }
}
