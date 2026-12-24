package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.model.AnimeSource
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
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class EmbyAnimeDetailViewModelTest {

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

    @Test
    fun `detail loads Emby subject and episodes then play click emits route target`() = runTest(dispatcher) {
        configureEmby()
        emby.seriesDetailHandler = { _, _, _, id ->
            AppResult.Success(
                EmbyFixture.series(
                    id = id,
                    name = "葬送的芙莉莲",
                    overview = "勇者旅程",
                    communityRating = 8.7,
                    genres = listOf("奇幻", "冒险"),
                ),
            )
        }
        emby.episodesHandler = { _, _, _, _ ->
            AppResult.Success(
                listOf(
                    EmbyFixture.episode(
                        id = "ep1",
                        name = "第1集",
                        seriesId = "s1",
                        episodeNumber = 1,
                        overview = "启程",
                        durationMs = 1_440_000L,
                    ),
                    EmbyFixture.episode(
                        id = "ep2",
                        name = "第2集",
                        seriesId = "s1",
                        episodeNumber = 2,
                    ),
                ),
            )
        }
        val viewModel = EmbyAnimeDetailViewModel(repository, seriesId = "s1")

        advanceUntilIdle()

        val phase = assertIs<EmbyAnimeDetailPhase.Success>(viewModel.uiState.value.detailPhase)
        val subject = phase.detail.subject
        assertEquals("s1", subject.externalId)
        assertEquals("葬送的芙莉莲", subject.name)
        assertEquals("勇者旅程", subject.summary)
        assertEquals(8.7, subject.rating)
        assertEquals(listOf("奇幻", "冒险"), subject.tags)
        assertEquals(AnimeSource.EMBY, subject.source)
        assertEquals(listOf("ep1", "ep2"), phase.detail.episodes.map { it.externalId })
        assertEquals(listOf(1.0, 2.0), phase.detail.episodes.map { it.sort })
        assertEquals("24:00", phase.detail.episodes.first().duration)
        assertEquals(listOf("s1"), emby.seriesDetailCalls.map { it.third })
        assertEquals(listOf("s1"), emby.episodesCalls.map { it.third })

        val effect = async { viewModel.effects.first() }
        viewModel.onEpisodeClick(phase.detail.episodes.first())
        advanceUntilIdle()

        val play = assertIs<EmbyDetailEffect.Play>(effect.await())
        assertEquals(subject.id, play.target.subjectId)
        assertEquals("葬送的芙莉莲", play.target.subjectTitle)
        assertEquals("第1话", play.target.episodeLabel)
        assertEquals(1.0, play.target.episodeSort)
        assertEquals("s1", play.target.seriesId)
        assertEquals("ep1", play.target.episodeExternalId)
        assertNull(viewModel.uiState.value.playingEpisodeId)
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `detail failure shows friendly copy and retry recovers`() = runTest(dispatcher) {
        configureEmby()
        var fail = true
        emby.seriesDetailHandler = { _, _, _, id ->
            if (fail) {
                AppResult.Failure(AppError.Timeout)
            } else {
                AppResult.Success(EmbyFixture.series(id = id, name = "恢复后的番剧"))
            }
        }
        val viewModel = EmbyAnimeDetailViewModel(repository, seriesId = "s1")
        advanceUntilIdle()

        val error = assertIs<EmbyAnimeDetailPhase.Error>(viewModel.uiState.value.detailPhase)
        assertEquals("请求超时，检查网络后重试", error.message)

        fail = false
        viewModel.retryDetail()
        advanceUntilIdle()
        val success = assertIs<EmbyAnimeDetailPhase.Success>(viewModel.uiState.value.detailPhase)
        assertEquals("恢复后的番剧", success.detail.subject.name)
        assertEquals(2, emby.seriesDetailCalls.size)
    }

    @Test
    fun `detail without Emby config reports error and does not call endpoint`() = runTest(dispatcher) {
        val viewModel = EmbyAnimeDetailViewModel(repository, seriesId = "s1")
        advanceUntilIdle()

        val error = assertIs<EmbyAnimeDetailPhase.Error>(viewModel.uiState.value.detailPhase)
        assertEquals("请求失败，请稍后重试", error.message)
        assertEquals(0, emby.seriesDetailCalls.size)
    }

    @Test
    fun `play click after config removal reports failure and emits no navigation`() = runTest(dispatcher) {
        configureEmby()
        emby.episodesHandler = { _, _, _, _ ->
            AppResult.Success(
                listOf(EmbyFixture.episode(id = "ep1", name = "第1集", seriesId = "s1", episodeNumber = 1)),
            )
        }
        val viewModel = EmbyAnimeDetailViewModel(repository, seriesId = "s1")
        advanceUntilIdle()
        val detail = assertIs<EmbyAnimeDetailPhase.Success>(viewModel.uiState.value.detailPhase)
        settings.setEmbyConfig(null)

        val effect = async { viewModel.effects.first() }
        viewModel.onEpisodeClick(detail.detail.episodes.single())
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNull(state.playingEpisodeId)
        assertEquals("请求失败，请稍后重试", state.message)
        assertFalse(effect.isCompleted)
        effect.cancel()
        viewModel.clearMessage()
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `unplayable episode click is ignored`() = runTest(dispatcher) {
        configureEmby()
        emby.episodesHandler = { _, _, _, _ ->
            AppResult.Success(
                listOf(EmbyFixture.episode(id = "", name = "无地址", seriesId = "s1", episodeNumber = 1)),
            )
        }
        val viewModel = EmbyAnimeDetailViewModel(repository, seriesId = "s1")
        advanceUntilIdle()
        val detail = assertIs<EmbyAnimeDetailPhase.Success>(viewModel.uiState.value.detailPhase)
        val episode = detail.detail.episodes.single()
        assertFalse(episode.playable)

        val effect = async { viewModel.effects.first() }
        viewModel.onEpisodeClick(episode)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.playingEpisodeId)
        assertNull(viewModel.uiState.value.message)
        assertFalse(effect.isCompleted)
        effect.cancel()
    }
}
