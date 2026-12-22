package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.PgcEpisode
import app.bilume.core.model.PgcSeason
import app.bilume.core.model.PgcSection
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class BangumiDetailViewModelTest {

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

    private fun createViewModel(
        seasonId: Long? = null,
        epId: Long? = null,
    ): BangumiDetailViewModel = BangumiDetailViewModel(
        repository = testPgcRepository(endpoint, dispatcher),
        seasonId = seasonId,
        epId = epId,
    )

    @Test
    fun `missing route ids show non retryable error without calling repository`() = runTest(dispatcher) {
        val viewModel = createViewModel()

        advanceUntilIdle()

        val error = assertIs<BangumiDetailContent.Error>(viewModel.uiState.value.content)
        assertEquals("无法打开番剧详情", error.message.title)
        assertEquals("请返回番剧页重新选择番剧", error.message.description)
        assertFalse(error.message.canRetry)
        assertEquals(0, endpoint.seasonCalls)

        viewModel.retry()
        advanceUntilIdle()

        assertIs<BangumiDetailContent.Error>(viewModel.uiState.value.content)
        assertEquals(0, endpoint.seasonCalls)
    }

    @Test
    fun `gate error maps to gate and retry loads detail with selected episode`() = runTest(dispatcher) {
        val viewModel = createViewModel(seasonId = 1001L, epId = 102L)

        advanceUntilIdle()

        assertEquals(BangumiDetailContent.GateUnavailable, viewModel.uiState.value.content)
        assertEquals(1001L, endpoint.lastSeasonId)
        assertEquals(102L, endpoint.lastEpId)

        endpoint.seasonHandler = { _, _ ->
            AppResult.Success(
                PgcSeason(
                    seasonId = 1001L,
                    title = "星海旅途",
                    rating = 8.5,
                    summary = "一段简介",
                    total = 12,
                    isFinish = true,
                    sections = listOf(
                        PgcSection(
                            type = 0,
                            title = "正片",
                            episodes = listOf(
                                PgcEpisode(epId = 101L, title = "第 1 话", badge = "大会员"),
                                PgcEpisode(epId = 102L, title = "第 2 话", badge = null),
                            ),
                        ),
                        PgcSection(
                            type = 1,
                            title = "PV",
                            episodes = listOf(PgcEpisode(epId = 201L, title = "正式 PV")),
                        ),
                    ),
                ),
            )
        }
        viewModel.retry()

        assertEquals(BangumiDetailContent.Loading, viewModel.uiState.value.content)

        advanceUntilIdle()

        val content = assertIs<BangumiDetailContent.Loaded>(viewModel.uiState.value.content)
        val detail = content.detail
        assertEquals("星海旅途", detail.title)
        assertEquals("评分 8.5", detail.ratingText)
        assertEquals("已完结", detail.statusLabel)
        assertEquals("全 12 集", detail.totalLabel)
        assertEquals("一段简介", detail.summary)
        assertEquals(listOf("正片", "PV"), detail.groups.map { it.title })
        assertTrue(detail.groups[0].episodes[0].selected.not())
        assertTrue(detail.groups[0].episodes[1].selected)
        assertEquals("大会员", detail.groups[0].episodes[0].badge)
        assertNull(detail.groups[0].episodes[1].badge)
        assertEquals(2, endpoint.seasonCalls)
    }

    @Test
    fun `non gate error maps to core ui message`() = runTest(dispatcher) {
        endpoint.seasonHandler = { _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        val viewModel = createViewModel(seasonId = 1001L)

        advanceUntilIdle()

        val error = assertIs<BangumiDetailContent.Error>(viewModel.uiState.value.content)
        assertEquals("网络不可用", error.message.title)
        assertEquals("检查网络连接后重试", error.message.description)
        assertTrue(error.message.canRetry)
    }

    @Test
    fun `empty season response becomes empty state`() = runTest(dispatcher) {
        endpoint.seasonHandler = { _, _ -> AppResult.Success(PgcSeason()) }
        val viewModel = createViewModel(epId = 101L)

        advanceUntilIdle()

        assertEquals(BangumiDetailContent.Empty, viewModel.uiState.value.content)
    }

    @Test
    fun `sections win over main episodes and bad episodes are filtered`() = runTest(dispatcher) {
        endpoint.seasonHandler = { _, _ ->
            AppResult.Success(
                PgcSeason(
                    seasonId = 1001L,
                    title = "分组优先",
                    episodes = listOf(PgcEpisode(epId = 900L, title = "主列表剧集")),
                    sections = listOf(
                        PgcSection(
                            type = 0,
                            title = "  ",
                            episodes = listOf(
                                PgcEpisode(epId = 0L, title = "无效剧集"),
                                PgcEpisode(epId = 101L, title = "  ", longTitle = "长标题"),
                                PgcEpisode(epId = 101L, title = "重复剧集"),
                            ),
                        ),
                    ),
                ),
            )
        }
        val viewModel = createViewModel(seasonId = 1001L)

        advanceUntilIdle()

        val detail = assertIs<BangumiDetailContent.Loaded>(viewModel.uiState.value.content).detail
        assertEquals(1, detail.groups.size)
        assertEquals("剧集", detail.groups.single().title)
        val episodes = detail.groups.single().episodes
        assertEquals(1, episodes.size)
        assertEquals(101L, episodes.single().epId)
        assertEquals("长标题", episodes.single().title)
    }

    @Test
    fun `main episodes are used when sections have no valid episodes`() {
        val detail = PgcSeason(
            seasonId = 1001L,
            title = "无分组番剧",
            episodes = listOf(
                PgcEpisode(epId = 11L, title = "第 1 话", badge = " 限免 "),
                PgcEpisode(epId = 12L, title = "", longTitle = "第 2 话", badge = "  "),
                PgcEpisode(epId = 13L, title = ""),
                PgcEpisode(epId = 0L, title = "无效"),
                PgcEpisode(epId = 11L, title = "重复"),
            ),
        ).toBangumiDetailUi(selectedEpId = 11L)

        assertEquals("正片", detail?.groups?.single()?.title)
        val episodes = detail?.groups?.single()?.episodes.orEmpty()
        assertEquals(listOf(11L, 12L, 13L), episodes.map { it.epId })
        assertEquals("第 1 话", episodes[0].title)
        assertEquals("限免", episodes[0].badge)
        assertTrue(episodes[0].selected)
        assertEquals("第 2 话", episodes[1].title)
        assertNull(episodes[1].badge)
        assertEquals("未命名剧集", episodes[2].title)
        assertFalse(episodes[1].selected)
    }
}
