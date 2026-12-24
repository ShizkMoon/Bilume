package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BiliAnimeDetailViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var biliEndpoint: FakeBiliAnimeEndpoint

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        biliEndpoint = FakeBiliAnimeEndpoint()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun repository() = testAnimeRepository(dispatcher, biliEndpoint = biliEndpoint)

    private fun detail(seasonId: Long) = AnimeSubjectDetail(
        subject = AnimeSubject(
            id = seasonId,
            name = "Frieren",
            nameCn = "葬送的芙莉莲",
            source = AnimeSource.BILIBILI,
        ),
        episodes = listOf(
            AnimeEpisode(
                id = 5001,
                subjectId = seasonId,
                sort = 1.0,
                title = "1",
                bvid = "BV1xx411c7mD",
                cid = 9001,
            ),
            AnimeEpisode(
                id = 5002,
                subjectId = seasonId,
                sort = 2.0,
                title = "2",
            ),
        ),
    )

    @Test
    fun `loads detail and exposes playable and disabled episodes`() = runTest(dispatcher) {
        val subjectDetail = detail(47836)
        biliEndpoint.detailHandler = { AppResult.Success(subjectDetail) }
        val viewModel = BiliAnimeDetailViewModel(repository(), seasonId = 47836)

        assertEquals(BiliAnimeDetailPhase.Loading, viewModel.uiState.value.detailPhase)
        advanceUntilIdle()

        val phase = assertIs<BiliAnimeDetailPhase.Success>(viewModel.uiState.value.detailPhase)
        assertEquals(subjectDetail, phase.detail)
        assertEquals(listOf(47836L), biliEndpoint.detailCalls)
        assertTrue(phase.detail.episodes[0].playable)
        assertTrue(!phase.detail.episodes[1].playable)
    }

    @Test
    fun `failure shows message and retry reloads detail`() = runTest(dispatcher) {
        var shouldFail = true
        biliEndpoint.detailHandler = { seasonId ->
            if (shouldFail) {
                AppResult.Failure(AppError.Http(503))
            } else {
                AppResult.Success(detail(seasonId))
            }
        }
        val viewModel = BiliAnimeDetailViewModel(repository(), seasonId = 77)

        advanceUntilIdle()
        val error = assertIs<BiliAnimeDetailPhase.Error>(viewModel.uiState.value.detailPhase)
        assertTrue(error.message.isNotBlank())

        shouldFail = false
        viewModel.retryDetail()
        runCurrent()
        assertIs<BiliAnimeDetailPhase.Success>(viewModel.uiState.value.detailPhase)
        assertEquals(listOf(77L, 77L), biliEndpoint.detailCalls)
    }
}
