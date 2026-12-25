package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimePlaySource
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.RuleChapter
import app.bilume.core.model.RuleChapterRoad
import app.bilume.core.model.RuleSearchItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class UnifiedAnimeDetailViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var bangumi: FakeBangumiEndpoint
    private lateinit var bili: FakeBiliAnimeEndpoint
    private lateinit var emby: FakeEmbyEndpoint
    private lateinit var ruleEngine: FakeAnimeRuleEngine
    private lateinit var settings: FakeAnimeSourceSettingsRepository
    private lateinit var repository: AnimeRepository

    private val bangumiSubject = testAnimeSubject(
        id = 100,
        nameCn = "葬送的芙莉莲",
        name = "Sousou no Frieren",
        summary = "勇者小队旅途",
        airDate = "2023-09-29",
    )
    private val bangumiEpisode = testAnimeEpisode(
        id = 101,
        subjectId = 100,
        sort = 1.0,
        title = "第1话 启程",
    ).copy(bvid = "BV1bgm", cid = 9001L)
    private val biliSubject = testAnimeSubject(
        id = 21,
        nameCn = "葬送的芙莉莲",
        name = "葬送的芙莉莲",
        airDate = "2023-09-29",
    ).copy(source = AnimeSource.BILIBILI)
    private val biliEpisode = testAnimeEpisode(
        id = 201,
        subjectId = 21,
        sort = 1.0,
        title = "第1话",
    ).copy(bvid = "BV1bili", cid = 5001L)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        bangumi = FakeBangumiEndpoint()
        bili = FakeBiliAnimeEndpoint()
        emby = FakeEmbyEndpoint()
        ruleEngine = FakeAnimeRuleEngine()
        settings = FakeAnimeSourceSettingsRepository()
        repository = testAnimeRepository(
            dispatcher = dispatcher,
            endpoint = bangumi,
            biliEndpoint = bili,
            ruleEngine = ruleEngine,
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

    private fun stubBangumi(
        subject: AnimeSubject = bangumiSubject,
        episodes: List<AnimeEpisode> = listOf(bangumiEpisode),
    ) {
        bangumi.searchHandler = { _, _ -> AppResult.Success(listOf(subject)) }
        bangumi.detailHandler = { id ->
            if (id == subject.id) {
                AppResult.Success(AnimeSubjectDetail(subject = subject, episodes = episodes))
            } else {
                AppResult.Failure(AppError.Unknown(null))
            }
        }
    }

    private fun stubBili(
        subject: AnimeSubject = biliSubject,
        episodes: List<AnimeEpisode> = listOf(biliEpisode),
    ) {
        bili.searchHandler = { _, _ -> AppResult.Success(listOf(subject)) }
        bili.detailHandler = { id ->
            if (id == subject.id) {
                AppResult.Success(AnimeSubjectDetail(subject = subject, episodes = episodes))
            } else {
                AppResult.Failure(AppError.Unknown(null))
            }
        }
    }

    private fun stubEmby(
        seriesId: String = "s1",
        name: String = "葬送的芙莉莲",
        episodes: List<Any> = listOf(
            EmbyFixture.episode(
                id = "ep1",
                name = "第1集",
                seriesId = seriesId,
                episodeNumber = 1,
                container = "m3u8",
            ),
        ),
    ) {
        emby.searchSeriesHandler = { _, _, _, _, _, _ ->
            AppResult.Success(
                EmbyFixture.seriesPage(
                    listOf(EmbyFixture.series(id = seriesId, name = name)),
                ),
            )
        }
        emby.seriesDetailHandler = { _, _, _, id ->
            AppResult.Success(EmbyFixture.series(id = id, name = name))
        }
        emby.episodesHandler = { _, _, _, _ -> AppResult.Success(episodes) }
    }

    private fun repositoryWithRules(vararg rules: app.bilume.core.data.anime.AnimeRule): AnimeRepository =
        testAnimeRepository(
            dispatcher = dispatcher,
            endpoint = bangumi,
            biliEndpoint = bili,
            ruleEngine = ruleEngine,
            settingsRepository = settings,
            embyEndpoint = emby.asEndpoint(),
            database = testAnimeDatabase(rules.toList()),
        )

    @Test
    fun `resolves three sources by title and keeps Bangumi as display primary`() = runTest(dispatcher) {
        configureEmby()
        stubBangumi()
        stubBili()
        stubEmby()

        val viewModel = UnifiedAnimeDetailViewModel(repository, title = "葬送的芙莉莲")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertIs<UnifiedAnimeDetailPhase.Content>(state.phase)
        assertEquals(bangumiSubject.id, state.bgmDetail?.subject?.id)
        assertEquals(biliSubject.id, state.biliDetail?.subject?.id)
        assertEquals("s1", state.embyDetail?.subject?.externalId)
        assertEquals(bangumiSubject.id, state.primarySubject?.id)
        assertEquals(listOf(bangumiEpisode), state.bgmDetail?.episodes)
        assertEquals(listOf(biliEpisode), state.episodes)
        assertTrue(state.canFollow)
        assertFalse(state.isFollowed)
        assertEquals(
            listOf(AnimePlaySource.BILIBILI, AnimePlaySource.EMBY),
            state.playSourceOptions.filter { it.available }.map { it.source },
        )
        assertEquals(AnimePlaySource.BILIBILI, state.selectedSource)
        assertEquals("尚未导入可用的 Kazumi 规则", state.playSourceOptions.first().reason)
        assertEquals(1, bangumi.searchCalls.size)
        assertEquals(1, bili.searchCalls.size)
        assertEquals(1, emby.searchSeriesCalls.size)
    }

    @Test
    fun `enabled Kazumi rule wins default selection and rule flow returns play request`() = runTest(dispatcher) {
        configureEmby()
        stubBangumi()
        stubBili()
        stubEmby()
        ruleEngine.searchHandler = { _, keyword ->
            AppResult.Success(listOf(RuleSearchItem(title = keyword, url = "https://detail/1")))
        }
        ruleEngine.chaptersHandler = { _, _ ->
            AppResult.Success(
                listOf(
                    RuleChapterRoad(
                        name = "线路A",
                        chapters = listOf(RuleChapter(title = "第1话", url = "https://page/1")),
                    ),
                ),
            )
        }
        val rule = testAnimeRule()
        val vmRepository = repositoryWithRules(rule)
        val viewModel = UnifiedAnimeDetailViewModel(vmRepository, title = "葬送的芙莉莲")
        advanceUntilIdle()

        val loaded = viewModel.uiState.value
        assertIs<UnifiedAnimeDetailPhase.Content>(loaded.phase)
        assertTrue(loaded.playSourceOptions.first().available)
        assertEquals(AnimePlaySource.KAZUMI, loaded.selectedSource)
        assertEquals(listOf(bangumiEpisode), loaded.episodes)

        viewModel.onEpisodeClick(bangumiEpisode)
        val sheet = assertNotNull(viewModel.uiState.value.sourceSheet)
        val pickRule = assertIs<SourceSheetStep.PickRule>(sheet.step)
        assertEquals(rule.id, pickRule.rules.single().id)
        assertEquals(rule.name, pickRule.rules.single().name)
        assertTrue(pickRule.rules.single().enabled)

        viewModel.selectRule(rule)
        val loading = assertIs<SourceSheetStep.Loading>(viewModel.uiState.value.sourceSheet?.step)
        assertEquals(rule, loading.rule)
        advanceUntilIdle()

        val options = assertIs<SourceSheetStep.Options>(viewModel.uiState.value.sourceSheet?.step)
        assertEquals("葬送的芙莉莲", options.matchedTitle)
        assertEquals(1, options.options.size)

        val request = assertNotNull(viewModel.selectOption(options.options.first()))
        assertEquals(bangumiSubject.id, request.subjectId)
        assertEquals("葬送的芙莉莲", request.subjectTitle)
        assertEquals("第1话", request.episodeLabel)
        assertEquals(1.0, request.episodeSort)
        assertEquals(rule.id, request.ruleId)
        assertEquals(rule.name, request.ruleName)
        assertEquals("葬送的芙莉莲", request.matchedTitle)
        assertEquals("https://page/1", request.pageUrl)
        assertNull(viewModel.uiState.value.sourceSheet)
        advanceUntilIdle()
    }

    @Test
    fun `only Bilibili available selects Bilibili and explains unavailable Emby`() = runTest(dispatcher) {
        stubBili()

        val viewModel = UnifiedAnimeDetailViewModel(repository, title = "葬送的芙莉莲")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertIs<UnifiedAnimeDetailPhase.Content>(state.phase)
        assertIs<UnifiedSourceDetailState.Ready>(state.biliState)
        assertIs<UnifiedSourceDetailState.NotFound>(state.bgmState)
        assertIs<UnifiedSourceDetailState.NotFound>(state.embyState)
        assertFalse(state.embyConfigured)
        assertFalse(state.canFollow)
        assertEquals(AnimePlaySource.BILIBILI, state.selectedSource)
        val options = state.playSourceOptions.associateBy { it.source }
        assertEquals(listOf(AnimePlaySource.KAZUMI, AnimePlaySource.BILIBILI, AnimePlaySource.EMBY), state.playSourceOptions.map { it.source })
        assertFalse(options.getValue(AnimePlaySource.KAZUMI).available)
        assertTrue(options.getValue(AnimePlaySource.BILIBILI).available)
        assertFalse(options.getValue(AnimePlaySource.EMBY).available)
        assertEquals("尚未配置 Emby 源", options.getValue(AnimePlaySource.EMBY).reason)
        assertEquals(0, emby.searchSeriesCalls.size)
    }

    @Test
    fun `Bilibili episode click emits bvid and cid then missing play id reports message`() = runTest(dispatcher) {
        val brokenEpisode = testAnimeEpisode(
            id = 202,
            subjectId = 21,
            sort = 2.0,
            title = "第2话",
        )
        stubBili(episodes = listOf(biliEpisode, brokenEpisode))
        val viewModel = UnifiedAnimeDetailViewModel(repository, title = "葬送的芙莉莲")
        advanceUntilIdle()
        assertEquals(AnimePlaySource.BILIBILI, viewModel.uiState.value.selectedSource)

        val effect = async { viewModel.effects.first() }
        viewModel.onEpisodeClick(biliEpisode)
        val play = assertIs<UnifiedAnimeDetailEffect.PlayBilibili>(effect.await())
        assertEquals("BV1bili", play.bvid)
        assertEquals(5001L, play.cid)

        viewModel.onEpisodeClick(brokenEpisode)
        assertEquals("该剧集暂不支持 B站 播放", viewModel.uiState.value.message)
        viewModel.clearMessage()
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `Emby episode click forwards container and emits play target`() = runTest(dispatcher) {
        configureEmby()
        stubEmby(
            seriesId = "s1",
            episodes = listOf(
                EmbyFixture.episode(
                    id = "ep-hls",
                    name = "第1集",
                    seriesId = "s1",
                    episodeNumber = 1,
                    container = "m3u8",
                ),
            ),
        )
        val viewModel = UnifiedAnimeDetailViewModel(repository, title = "葬送的芙莉莲")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertIs<UnifiedAnimeDetailPhase.Content>(state.phase)
        assertEquals(AnimePlaySource.EMBY, state.selectedSource)
        val episode = assertNotNull(state.embyDetail?.episodes?.single())
        assertEquals("m3u8", episode.container)

        val effect = async { viewModel.effects.first() }
        viewModel.onEpisodeClick(episode)
        advanceUntilIdle()

        val play = assertIs<UnifiedAnimeDetailEffect.PlayEmby>(effect.await())
        assertEquals("ep-hls", play.target.episodeExternalId)
        assertEquals("m3u8", play.target.container)
        assertEquals("s1", play.target.seriesId)
        assertEquals("葬送的芙莉莲", play.target.subjectTitle)
        assertNull(viewModel.uiState.value.playingEpisodeId)
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `all source failures aggregate reasons and retry recovers with Bilibili`() = runTest(dispatcher) {
        bangumi.searchHandler = { _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        bili.searchHandler = { _, _ -> AppResult.Failure(AppError.Timeout) }

        val viewModel = UnifiedAnimeDetailViewModel(repository, title = "葬送的芙莉莲")
        advanceUntilIdle()

        val error = assertIs<UnifiedAnimeDetailPhase.Error>(viewModel.uiState.value.phase)
        assertTrue(error.message.contains("Bangumi："))
        assertTrue(error.message.contains("B站："))
        assertTrue(error.message.contains("Emby：尚未配置 Emby 源"))

        stubBili()
        viewModel.retryDetail()
        assertIs<UnifiedAnimeDetailPhase.Loading>(viewModel.uiState.value.phase)
        advanceUntilIdle()

        val recovered = viewModel.uiState.value
        assertIs<UnifiedAnimeDetailPhase.Content>(recovered.phase)
        assertEquals(biliSubject.id, recovered.primarySubject?.id)
    }

    @Test
    fun `toggle follow uses Bangumi subject and updates followed state`() = runTest(dispatcher) {
        stubBangumi()
        val viewModel = UnifiedAnimeDetailViewModel(repositoryWithRules(), title = "葬送的芙莉莲")
        advanceUntilIdle()
        val initial = viewModel.uiState.value
        assertTrue(initial.canFollow)
        assertFalse(initial.isFollowed)

        viewModel.toggleFollow()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isFollowed)
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `explicit source selected before rules arrive is preserved`() = runTest(dispatcher) {
        configureEmby()
        stubBangumi()
        stubBili()
        stubEmby()
        val rule = testAnimeRule()

        val viewModel = UnifiedAnimeDetailViewModel(repositoryWithRules(rule), title = "葬送的芙莉莲")
        viewModel.selectSource(AnimePlaySource.EMBY)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.enabledRules.isNotEmpty())
        assertEquals(AnimePlaySource.EMBY, state.selectedSource)
        assertTrue(state.userSelectedSource)

        viewModel.selectSource(AnimePlaySource.BILIBILI)
        advanceUntilIdle()
        assertEquals(AnimePlaySource.BILIBILI, viewModel.uiState.value.selectedSource)

        viewModel.retryDetail()
        advanceUntilIdle()
        assertEquals(AnimePlaySource.BILIBILI, viewModel.uiState.value.selectedSource)
        assertTrue(viewModel.uiState.value.userSelectedSource)
    }

    @Test
    fun `emby config change while page is open reloads emby detail and keeps explicit source`() =
        runTest(dispatcher) {
            configureEmby()
            stubBangumi()
            stubBili()
            stubEmby(seriesId = "s1")
            val viewModel = UnifiedAnimeDetailViewModel(repository, title = "葬送的芙莉莲")
            advanceUntilIdle()
            assertEquals("s1", viewModel.uiState.value.embyDetail?.subject?.externalId)
            assertEquals(1, emby.searchSeriesCalls.size)

            viewModel.selectSource(AnimePlaySource.BILIBILI)
            advanceUntilIdle()
            stubEmby(seriesId = "s2")
            settings.setEmbyConfig(
                EmbyConfig(
                    baseUrl = "http://emby.local:8096",
                    apiKey = "emby-key",
                    userId = "user-2",
                    userName = "客厅",
                    serverName = "家庭影院",
                ),
            )
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals("s2", state.embyDetail?.subject?.externalId)
            assertEquals(2, emby.searchSeriesCalls.size)
            assertEquals(AnimePlaySource.BILIBILI, state.selectedSource)
            assertTrue(state.userSelectedSource)
        }

    @Test
    fun `explicit emby selection falls back when emby becomes unavailable`() = runTest(dispatcher) {
        configureEmby()
        stubBangumi()
        stubBili()
        stubEmby()
        val rule = testAnimeRule()
        val viewModel = UnifiedAnimeDetailViewModel(repositoryWithRules(rule), title = "葬送的芙莉莲")
        advanceUntilIdle()
        assertEquals(AnimePlaySource.KAZUMI, viewModel.uiState.value.selectedSource)

        viewModel.selectSource(AnimePlaySource.EMBY)
        advanceUntilIdle()
        assertEquals(AnimePlaySource.EMBY, viewModel.uiState.value.selectedSource)
        assertTrue(viewModel.uiState.value.userSelectedSource)

        settings.setEmbyConfig(null)
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertFalse(state.embyConfigured)
        assertEquals(AnimePlaySource.KAZUMI, state.selectedSource)
        assertFalse(state.userSelectedSource)
    }
}
