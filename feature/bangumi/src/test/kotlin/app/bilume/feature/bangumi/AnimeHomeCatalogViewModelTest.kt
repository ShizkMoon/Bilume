package app.bilume.feature.bangumi

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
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
class AnimeHomeCatalogViewModelTest {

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

    private fun viewModel(today: Int = 3): AnimeHomeViewModel =
        AnimeHomeViewModel(repository, todayProvider = { today })

    @Test
    fun `initial load merges calendar and configured sources with Bangumi priority`() = runTest(dispatcher) {
        configureEmby()
        val sharedBgm = testAnimeSubject(id = 1, nameCn = "葬送的芙莉莲", summary = "Bangumi 简介")
        val sharedBili = testAnimeSubject(id = 21, nameCn = "葬送的芙莉莲").copy(source = AnimeSource.BILIBILI)
        val biliOnly = testAnimeSubject(id = 22, nameCn = "B站独占").copy(source = AnimeSource.BILIBILI)
        val embyOnly = testAnimeSubject(id = 31, nameCn = "Emby独占").copy(source = AnimeSource.EMBY, externalId = "s31")
        bangumi.calendarHandler = {
            AppResult.Success(
                listOf(AnimeCalendarDay(weekday = 3, label = "周三", subjects = listOf(sharedBgm))),
            )
        }
        bili.popularHandler = { page ->
            AppResult.Success(
                AnimeSubjectPage(
                    items = listOf(sharedBili, biliOnly),
                    page = page,
                    hasNext = true,
                ),
            )
        }
        emby.listSeriesHandler = { _, _, _, _, _ ->
            AppResult.Success(
                EmbyFixture.seriesPage(
                    listOf(
                        EmbyFixture.series(id = "s1", name = "葬送的芙莉莲"),
                        EmbyFixture.series(id = "s31", name = "Emby独占"),
                    ),
                    hasMore = false,
                ),
            )
        }

        val vm = viewModel()
        advanceUntilIdle()

        val state = vm.uiState.value
        val catalog = state.catalogPhase as AnimeCatalogPhase.Success
        assertNull(catalog.partialError)
        assertNull(catalog.loadMoreError)
        assertEquals(1, catalog.page)
        assertTrue(catalog.hasMore)
        assertEquals(listOf("bgm:1", "bili:22", "emby:s31"), catalog.items.map { it.key })
        val merged = catalog.items.first()
        assertEquals(AnimeSource.BANGUMI, merged.subject.source)
        assertEquals("Bangumi 简介", merged.subject.summary)
        assertEquals(1L, merged.bgmId)
        assertEquals(21L, merged.biliSeasonId)
        assertEquals("s1", merged.embySeriesId)
        assertEquals(
            listOf(AnimeSource.BANGUMI, AnimeSource.BILIBILI, AnimeSource.EMBY),
            merged.sources,
        )
        assertEquals(listOf(1), bili.popularCalls)
        assertEquals(listOf(20), emby.listSeriesCalls.map { it.limit })
        assertTrue(state.embyConfigured)
        val calendar = state.calendarPhase as AnimeCalendarPhase.Success
        assertEquals(3, calendar.todayWeekday)
        assertEquals(3, calendar.selectedWeekday)
        assertTrue(state.rulesCount == 0)
    }

    @Test
    fun `unconfigured Emby is skipped and only Bili pagination remains`() = runTest(dispatcher) {
        val biliItem = testAnimeSubject(id = 21, nameCn = "B站作品").copy(source = AnimeSource.BILIBILI)
        bili.popularHandler = { page ->
            AppResult.Success(AnimeSubjectPage(items = listOf(biliItem), page = page, hasNext = true))
        }

        val vm = viewModel()
        advanceUntilIdle()

        val catalog = vm.uiState.value.catalogPhase as AnimeCatalogPhase.Success
        assertEquals(listOf("bili:21"), catalog.items.map { it.key })
        assertTrue(catalog.hasMore)
        assertFalse(vm.uiState.value.embyConfigured)
        assertTrue(emby.listSeriesCalls.isEmpty())
        assertNotNull(bangumi.calendarCalls)
    }

    @Test
    fun `partial source failure keeps successful items and exposes retry hint`() = runTest(dispatcher) {
        configureEmby()
        val bgmItem = testAnimeSubject(id = 1, nameCn = "日历作品")
        bangumi.calendarHandler = {
            AppResult.Success(listOf(AnimeCalendarDay(weekday = 3, label = "周三", subjects = listOf(bgmItem))))
        }
        bili.popularHandler = { AppResult.Failure(AppError.Api(500, "B站挂了", ApiErrorKind.Server)) }
        emby.listSeriesHandler = { _, _, _, _, _ -> AppResult.Failure(AppError.Api(502, "Emby挂了", ApiErrorKind.Server)) }

        val vm = viewModel()
        advanceUntilIdle()

        val state = vm.uiState.value
        val catalog = state.catalogPhase as AnimeCatalogPhase.Success
        assertEquals(listOf("bgm:1"), catalog.items.map { it.key })
        val partial = catalog.partialError
        assertNotNull(partial)
        assertTrue(partial!!.contains("B站"))
        assertTrue(partial.contains("Emby"))
        assertFalse(catalog.hasMore)
        assertTrue(state.calendarPhase is AnimeCalendarPhase.Success)
    }

    @Test
    fun `calendar failure still shows catalog from remaining sources`() = runTest(dispatcher) {
        val biliItem = testAnimeSubject(id = 21, nameCn = "B站作品").copy(source = AnimeSource.BILIBILI)
        bangumi.calendarHandler = { AppResult.Failure(AppError.Api(500, "日历失败", ApiErrorKind.Server)) }
        bili.popularHandler = { page ->
            AppResult.Success(AnimeSubjectPage(items = listOf(biliItem), page = page, hasNext = false))
        }

        val vm = viewModel()
        advanceUntilIdle()

        val state = vm.uiState.value
        val catalog = state.catalogPhase as AnimeCatalogPhase.Success
        assertEquals(listOf("bili:21"), catalog.items.map { it.key })
        assertTrue(catalog.partialError!!.contains("Bangumi"))
        val calendarError = state.calendarPhase as AnimeCalendarPhase.Error
        assertTrue(calendarError.message.isNotBlank())
        assertTrue(emby.listSeriesCalls.isEmpty())
    }

    @Test
    fun `all discover sources failing yields full page error`() = runTest(dispatcher) {
        configureEmby()
        bangumi.calendarHandler = { AppResult.Failure(AppError.Api(500, "日历失败", ApiErrorKind.Server)) }
        bili.popularHandler = { AppResult.Failure(AppError.Api(500, "B站失败", ApiErrorKind.Server)) }
        emby.listSeriesHandler = { _, _, _, _, _ -> AppResult.Failure(AppError.Api(500, "Emby失败", ApiErrorKind.Server)) }

        val vm = viewModel()
        advanceUntilIdle()

        val state = vm.uiState.value
        val error = state.catalogPhase as AnimeCatalogPhase.Error
        assertTrue(error.message.contains("番剧目录加载失败"))
        assertTrue(error.message.contains("Bangumi"))
        assertTrue(error.message.contains("B站"))
        assertTrue(error.message.contains("Emby"))
        assertTrue(state.calendarPhase is AnimeCalendarPhase.Error)
    }

    @Test
    fun `load more requests Bili and Emby in parallel and appends new cards`() = runTest(dispatcher) {
        configureEmby()
        val a = testAnimeSubject(id = 21, nameCn = "第一页B站").copy(source = AnimeSource.BILIBILI)
        val b = testAnimeSubject(id = 22, nameCn = "第二页B站").copy(source = AnimeSource.BILIBILI)
        val c = testAnimeSubject(id = 31, nameCn = "第一页Emby").copy(source = AnimeSource.EMBY, externalId = "s31")
        val d = testAnimeSubject(id = 32, nameCn = "第二页Emby").copy(source = AnimeSource.EMBY, externalId = "s32")
        bili.popularHandler = { page ->
            if (page == 1) {
                AppResult.Success(AnimeSubjectPage(items = listOf(a), page = 1, hasNext = true))
            } else {
                AppResult.Success(AnimeSubjectPage(items = listOf(b), page = page, hasNext = false))
            }
        }
        var embyPage = 0
        emby.listSeriesHandler = { _, _, _, start, _ ->
            embyPage++
            val items = if (embyPage == 1) {
                listOf(EmbyFixture.series(id = "s31", name = "第一页Emby"))
            } else {
                listOf(EmbyFixture.series(id = "s32", name = "第二页Emby"))
            }
            AppResult.Success(EmbyFixture.seriesPage(items, hasMore = embyPage < 2))
        }

        val vm = viewModel()
        advanceUntilIdle()
        val initial = vm.uiState.value.catalogPhase as AnimeCatalogPhase.Success
        assertTrue(initial.hasMore)
        assertEquals(2, initial.items.size)

        vm.loadMoreCatalog()
        advanceUntilIdle()

        val loaded = vm.uiState.value.catalogPhase as AnimeCatalogPhase.Success
        assertEquals(2, loaded.page)
        assertFalse(loaded.hasMore)
        assertFalse(loaded.loadingMore)
        assertNull(loaded.loadMoreError)
        assertEquals(listOf("bili:21", "emby:s31", "bili:22", "emby:s32"), loaded.items.map { it.key })
        assertEquals(listOf(1, 2), bili.popularCalls)
        assertEquals(2, emby.listSeriesCalls.size)
        assertEquals(listOf(0, 20), emby.listSeriesCalls.map { it.startIndex })
        assertFalse(loaded.items.any { it.key == "emby:null" || it.key.contains("null") })
    }

    @Test
    fun `load more single source failure keeps old items and reports partial error`() = runTest(dispatcher) {
        configureEmby()
        val a = testAnimeSubject(id = 21, nameCn = "第一页B站").copy(source = AnimeSource.BILIBILI)
        val b = testAnimeSubject(id = 22, nameCn = "第二页B站").copy(source = AnimeSource.BILIBILI)
        val c = testAnimeSubject(id = 31, nameCn = "第一页Emby").copy(source = AnimeSource.EMBY, externalId = "s31")
        bili.popularHandler = { page ->
            if (page == 1) {
                AppResult.Success(AnimeSubjectPage(items = listOf(a), page = 1, hasNext = true))
            } else {
                AppResult.Success(AnimeSubjectPage(items = listOf(b), page = page, hasNext = true))
            }
        }
        var call = 0
        emby.listSeriesHandler = { _, _, _, _, _ ->
            call++
            if (call == 1) {
                AppResult.Success(EmbyFixture.seriesPage(listOf(EmbyFixture.series(id = "s31", name = "第一页Emby"))))
            } else {
                AppResult.Failure(AppError.Api(500, "Emby翻页失败", ApiErrorKind.Server))
            }
        }

        val vm = viewModel()
        advanceUntilIdle()
        vm.loadMoreCatalog()
        advanceUntilIdle()

        val loaded = vm.uiState.value.catalogPhase as AnimeCatalogPhase.Success
        assertEquals(listOf("bili:21", "emby:s31", "bili:22"), loaded.items.map { it.key })
        assertEquals(2, loaded.page)
        assertTrue(loaded.hasMore)
        assertFalse(loaded.loadingMore)
        val error = loaded.loadMoreError
        assertNotNull(error)
        assertTrue(error!!.contains("部分来源加载失败"))
        assertTrue(error.contains("Emby"))
    }

    @Test
    fun `load more all sources failing keeps current list and allows retry`() = runTest(dispatcher) {
        configureEmby()
        val a = testAnimeSubject(id = 21, nameCn = "第一页B站").copy(source = AnimeSource.BILIBILI)
        bili.popularHandler = { page ->
            if (page == 1) {
                AppResult.Success(AnimeSubjectPage(items = listOf(a), page = 1, hasNext = true))
            } else {
                AppResult.Failure(AppError.Api(500, "B站翻页失败", ApiErrorKind.Server))
            }
        }
        emby.listSeriesHandler = { _, _, _, _, _ ->
            AppResult.Success(EmbyFixture.seriesPage(emptyList(), hasMore = true))
        }

        val vm = viewModel()
        advanceUntilIdle()
        val before = vm.uiState.value.catalogPhase as AnimeCatalogPhase.Success

        vm.loadMoreCatalog()
        advanceUntilIdle()

        val after = vm.uiState.value.catalogPhase as AnimeCatalogPhase.Success
        assertEquals(before.items, after.items)
        assertEquals(before.page, after.page)
        assertTrue(after.hasMore)
        assertFalse(after.loadingMore)
        val error = after.loadMoreError
        assertNotNull(error)
        assertTrue(error!!.contains("加载更多失败"))
    }

    @Test
    fun `load more stops when new pages are empty`() = runTest(dispatcher) {
        configureEmby()
        val a = testAnimeSubject(id = 21, nameCn = "第一页B站").copy(source = AnimeSource.BILIBILI)
        bili.popularHandler = { page ->
            if (page == 1) {
                AppResult.Success(AnimeSubjectPage(items = listOf(a), page = 1, hasNext = true))
            } else {
                AppResult.Success(AnimeSubjectPage(items = emptyList(), page = page, hasNext = true))
            }
        }
        emby.listSeriesHandler = { _, _, _, _, _ ->
            AppResult.Success(EmbyFixture.seriesPage(emptyList(), hasMore = true))
        }

        val vm = viewModel()
        advanceUntilIdle()
        vm.loadMoreCatalog()
        advanceUntilIdle()

        val after = vm.uiState.value.catalogPhase as AnimeCatalogPhase.Success
        assertEquals(listOf("bili:21"), after.items.map { it.key })
        assertFalse(after.hasMore)
        assertFalse(after.loadingMore)
        assertNull(after.loadMoreError)
    }

    @Test
    fun `load more without Emby config only calls Bili`() = runTest(dispatcher) {
        val a = testAnimeSubject(id = 21, nameCn = "第一页B站").copy(source = AnimeSource.BILIBILI)
        val b = testAnimeSubject(id = 22, nameCn = "第二页B站").copy(source = AnimeSource.BILIBILI)
        bili.popularHandler = { page ->
            if (page == 1) {
                AppResult.Success(AnimeSubjectPage(items = listOf(a), page = 1, hasNext = true))
            } else {
                AppResult.Success(AnimeSubjectPage(items = listOf(b), page = page, hasNext = false))
            }
        }

        val vm = viewModel()
        advanceUntilIdle()
        vm.loadMoreCatalog()
        advanceUntilIdle()

        val loaded = vm.uiState.value.catalogPhase as AnimeCatalogPhase.Success
        assertEquals(listOf("bili:21", "bili:22"), loaded.items.map { it.key })
        assertEquals(2, loaded.page)
        assertFalse(loaded.hasMore)
        assertTrue(emby.listSeriesCalls.isEmpty())
    }
}
