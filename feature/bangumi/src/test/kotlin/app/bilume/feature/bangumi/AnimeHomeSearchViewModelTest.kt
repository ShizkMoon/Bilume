package app.bilume.feature.bangumi

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeSource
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnimeHomeSearchViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var bangumi: FakeBangumiEndpoint
    private lateinit var bili: FakeBiliAnimeEndpoint
    private lateinit var emby: FakeEmbyEndpoint
    private lateinit var settings: FakeAnimeSourceSettingsRepository
    private lateinit var repository: AnimeRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        bangumi = FakeBangumiEndpoint()
        bili = FakeBiliAnimeEndpoint()
        emby = FakeEmbyEndpoint()
        settings = FakeAnimeSourceSettingsRepository()
        repository = testAnimeRepository(
            dispatcher = dispatcher,
            endpoint = bangumi,
            biliEndpoint = bili,
            settingsRepository = settings,
            embyEndpoint = emby.asEndpoint(),
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun configureEmby() {
        settings.setEmbyConfig(
            EmbyConfig(
                baseUrl = "http://emby.local:8096",
                apiKey = "emby-key",
                userId = "user-1",
                userName = "客厅",
                serverName = "家庭影院",
            ),
        )
    }

    private fun viewModel(): AnimeHomeViewModel =
        AnimeHomeViewModel(repository, todayProvider = { 3 })

    @Test
    fun `search is debounced by 350ms and queries all three sources in parallel`() = runTest(dispatcher) {
        configureEmby()
        val bgm = testAnimeSubject(id = 1, nameCn = "葬送的芙莉莲", summary = "Bangumi 简介")
        val biliShared = testAnimeSubject(id = 21, nameCn = "葬送的芙莉莲").copy(source = AnimeSource.BILIBILI)
        val biliExtra = testAnimeSubject(id = 22, nameCn = "芙莉莲外传").copy(source = AnimeSource.BILIBILI)
        bangumi.searchHandler = { _, limit ->
            assertEquals(20, limit)
            AppResult.Success(listOf(bgm))
        }
        bili.searchHandler = { _, page ->
            assertEquals(1, page)
            AppResult.Success(listOf(biliShared, biliExtra))
        }
        emby.searchSeriesHandler = { _, _, _, query, _, _ ->
            assertEquals("芙莉莲", query)
            AppResult.Success(
                EmbyFixture.seriesPage(
                    listOf(
                        EmbyFixture.series(id = "s1", name = "葬送的芙莉莲"),
                        EmbyFixture.series(id = "s2", name = "Emby 搜索独占"),
                    ),
                ),
            )
        }
        val vm = viewModel()
        advanceUntilIdle()
        bangumi.searchCalls.clear()
        bili.searchCalls.clear()
        emby.searchSeriesCalls.clear()

        vm.onQueryChange("芙莉莲")

        assertEquals("芙莉莲", vm.uiState.value.query)
        assertTrue(vm.uiState.value.searchPhase is AnimeSearchPhase.Loading)
        advanceTimeBy(349)
        runCurrent()
        assertTrue(bangumi.searchCalls.isEmpty())
        assertTrue(bili.searchCalls.isEmpty())
        assertTrue(emby.searchSeriesCalls.isEmpty())

        advanceTimeBy(1)
        advanceUntilIdle()

        val results = vm.uiState.value.searchPhase as AnimeSearchPhase.Results
        assertNull(results.partialError)
        assertEquals(listOf("bgm:1", "bili:22"), results.items.map { it.key }.take(2))
        assertEquals(3, results.items.size)
        val merged = results.items.first()
        assertEquals(AnimeSource.BANGUMI, merged.subject.source)
        assertEquals("Bangumi 简介", merged.subject.summary)
        assertEquals(1L, merged.bgmId)
        assertEquals(21L, merged.biliSeasonId)
        assertEquals("s1", merged.embySeriesId)
        assertEquals(
            listOf(AnimeSource.BANGUMI, AnimeSource.BILIBILI, AnimeSource.EMBY),
            merged.sources,
        )
        assertTrue(results.items.any { it.key == "bili:22" })
        assertTrue(results.items.any { it.subject.name == "Emby 搜索独占" })
        assertEquals(listOf("芙莉莲" to 20), bangumi.searchCalls)
        assertEquals(listOf("芙莉莲" to 1), bili.searchCalls)
        assertEquals(listOf("芙莉莲"), emby.searchSeriesCalls.map { it.query })
    }

    @Test
    fun `rapid input restarts debounce and submitSearch skips remaining delay`() = runTest(dispatcher) {
        bangumi.searchHandler = { keyword, _ ->
            AppResult.Success(listOf(testAnimeSubject(id = 1, nameCn = "结果：$keyword")))
        }
        bili.searchHandler = { _, _ -> AppResult.Success(emptyList()) }
        val vm = viewModel()
        advanceUntilIdle()
        bangumi.searchCalls.clear()

        vm.onQueryChange("第一")
        advanceTimeBy(200)
        runCurrent()
        vm.onQueryChange("第二")
        advanceTimeBy(200)
        runCurrent()
        assertTrue(bangumi.searchCalls.isEmpty())

        advanceTimeBy(150)
        advanceUntilIdle()
        assertEquals(listOf("第二" to 20), bangumi.searchCalls)
        val results = vm.uiState.value.searchPhase as AnimeSearchPhase.Results
        assertEquals("结果：第二", results.items.single().subject.nameCn)

        bangumi.searchCalls.clear()
        vm.onQueryChange("第三")
        vm.submitSearch()
        advanceUntilIdle()
        assertEquals(listOf("第三" to 20), bangumi.searchCalls)
        val immediate = vm.uiState.value.searchPhase as AnimeSearchPhase.Results
        assertEquals("结果：第三", immediate.items.single().subject.nameCn)
        assertEquals("第三", vm.uiState.value.query)
    }

    @Test
    fun `search partial failure keeps successful source cards and reports reason`() = runTest(dispatcher) {
        configureEmby()
        bangumi.searchHandler = { _, _ -> AppResult.Failure(AppError.Api(500, "Bangumi挂了", ApiErrorKind.Server)) }
        bili.searchHandler = { _, _ ->
            AppResult.Success(listOf(testAnimeSubject(id = 21, nameCn = "B站结果").copy(source = AnimeSource.BILIBILI)))
        }
        emby.searchSeriesHandler = { _, _, _, _, _, _ -> AppResult.Failure(AppError.Api(502, "Emby挂了", ApiErrorKind.Server)) }
        val vm = viewModel()
        advanceUntilIdle()

        vm.onQueryChange("番剧")
        advanceUntilIdle()

        val results = vm.uiState.value.searchPhase as AnimeSearchPhase.Results
        assertEquals(listOf("bili:21"), results.items.map { it.key })
        val partial = results.partialError
        assertNotNull(partial)
        assertTrue(partial!!.contains("Bangumi"))
        assertTrue(partial.contains("Emby"))
        assertFalse(partial.contains("B站"))
    }

    @Test
    fun `search all sources failing yields error and retry recovers immediately`() = runTest(dispatcher) {
        configureEmby()
        bangumi.searchHandler = { _, _ -> AppResult.Failure(AppError.Api(500, "Bangumi挂了", ApiErrorKind.Server)) }
        bili.searchHandler = { _, _ -> AppResult.Failure(AppError.Api(500, "B站挂了", ApiErrorKind.Server)) }
        emby.searchSeriesHandler = { _, _, _, _, _, _ -> AppResult.Failure(AppError.Api(500, "Emby挂了", ApiErrorKind.Server)) }
        val vm = viewModel()
        advanceUntilIdle()

        vm.onQueryChange("番剧")
        advanceUntilIdle()

        val error = vm.uiState.value.searchPhase as AnimeSearchPhase.Error
        assertTrue(error.message.contains("番剧搜索失败"))
        assertTrue(error.message.contains("Bangumi"))
        assertTrue(error.message.contains("B站"))
        assertTrue(error.message.contains("Emby"))

        bangumi.searchHandler = { _, _ -> AppResult.Success(listOf(testAnimeSubject(id = 1, nameCn = "恢复"))) }
        bili.searchHandler = { _, _ -> AppResult.Success(emptyList()) }
        emby.searchSeriesHandler = { _, _, _, _, _, _ -> AppResult.Success(EmbyFixture.seriesPage(emptyList())) }

        vm.retrySearch()
        advanceUntilIdle()

        val recovered = vm.uiState.value.searchPhase as AnimeSearchPhase.Results
        assertEquals(listOf("bgm:1"), recovered.items.map { it.key })
        assertNull(recovered.partialError)
    }

    @Test
    fun `search empty results maps to empty and unconfigured Emby is skipped`() = runTest(dispatcher) {
        bangumi.searchHandler = { _, _ -> AppResult.Success(emptyList()) }
        bili.searchHandler = { _, _ -> AppResult.Success(emptyList()) }
        val vm = viewModel()
        advanceUntilIdle()
        emby.searchSeriesCalls.clear()

        vm.onQueryChange("不存在")
        advanceUntilIdle()

        val empty = vm.uiState.value.searchPhase as AnimeSearchPhase.Empty
        assertNull(empty.partialError)
        assertTrue(emby.searchSeriesCalls.isEmpty())
    }

    @Test
    fun `clearQuery cancels pending debounce and returns to idle`() = runTest(dispatcher) {
        bangumi.searchHandler = { _, _ -> AppResult.Success(listOf(testAnimeSubject(id = 1, nameCn = "结果"))) }
        bili.searchHandler = { _, _ -> AppResult.Success(emptyList()) }
        val vm = viewModel()
        advanceUntilIdle()
        bangumi.searchCalls.clear()

        vm.onQueryChange("待取消")
        advanceTimeBy(100)
        runCurrent()
        vm.clearQuery()
        advanceUntilIdle()

        assertEquals("", vm.uiState.value.query)
        assertTrue(vm.uiState.value.searchPhase is AnimeSearchPhase.Idle)
        assertTrue(bangumi.searchCalls.isEmpty())

        vm.onQueryChange("   ")
        advanceUntilIdle()
        assertEquals("   ", vm.uiState.value.query)
        assertTrue(vm.uiState.value.searchPhase is AnimeSearchPhase.Idle)
        assertTrue(bili.searchCalls.isEmpty())
    }

    @Test
    fun `calendar weekday selection updates and retry preserves selection`() = runTest(dispatcher) {
        var calendarCalls = 0
        bangumi.calendarHandler = {
            calendarCalls++
            AppResult.Success(
                listOf(
                    AnimeCalendarDay(
                        weekday = 3,
                        label = "周三",
                        subjects = listOf(testAnimeSubject(id = 1, nameCn = "周三番剧")),
                    ),
                    AnimeCalendarDay(
                        weekday = 1,
                        label = "周一",
                        subjects = listOf(testAnimeSubject(id = 2, nameCn = "周一番剧")),
                    ),
                ),
            )
        }
        val vm = viewModel()
        advanceUntilIdle()

        val initial = vm.uiState.value.calendarPhase as AnimeCalendarPhase.Success
        assertEquals(3, initial.todayWeekday)
        assertEquals(3, initial.selectedWeekday)
        val catalog = vm.uiState.value.catalogPhase as AnimeCatalogPhase.Success
        assertTrue(catalog.items.first().key == "bgm:1")

        vm.selectWeekday(1)
        assertEquals(1, (vm.uiState.value.calendarPhase as AnimeCalendarPhase.Success).selectedWeekday)

        vm.retryCalendar()
        advanceUntilIdle()
        val retried = vm.uiState.value.calendarPhase as AnimeCalendarPhase.Success
        assertEquals(3, retried.todayWeekday)
        assertEquals(1, retried.selectedWeekday)
        assertEquals(2, calendarCalls)
    }

    @Test
    fun `selecting tab keeps active calendar state and stops search`() = runTest(dispatcher) {
        bangumi.searchHandler = { _, _ ->
            AppResult.Success(listOf(testAnimeSubject(id = 1, nameCn = "结果")))
        }
        val vm = viewModel()
        advanceUntilIdle()

        vm.onQueryChange("搜索")
        vm.selectTab(AnimeHomeTab.FOLLOW)
        assertEquals(AnimeHomeTab.FOLLOW, vm.uiState.value.selectedTab)
        vm.selectTab(AnimeHomeTab.DISCOVER)
        advanceUntilIdle()

        assertEquals(AnimeHomeTab.DISCOVER, vm.uiState.value.selectedTab)
        assertTrue(vm.uiState.value.searchPhase is AnimeSearchPhase.Results)
    }
}
