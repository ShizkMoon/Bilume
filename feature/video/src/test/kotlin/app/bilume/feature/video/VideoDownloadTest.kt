package app.bilume.feature.video

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.navigation.VideoRoute
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.ResolvedPlayback
import app.bilume.core.offline.DownloadRecord
import app.bilume.core.offline.DownloadStatus
import app.bilume.core.offline.DownloadUiState
import app.bilume.core.offline.EnqueueOutcome
import app.bilume.core.offline.OfflineDownloadRequest
import app.bilume.core.offline.OfflineDownloads
import app.bilume.core.offline.OfflinePlaybackEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VideoDownloadTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private class FakeOfflineDownloads : OfflineDownloads {
        val mutableState = MutableStateFlow(DownloadUiState())
        override val state: StateFlow<DownloadUiState> = mutableState
        val enqueued = mutableListOf<OfflineDownloadRequest>()
        var enqueueOutcome: EnqueueOutcome = EnqueueOutcome.Enqueued
        var pauseResult: AppResult<Unit> = AppResult.Success(Unit)
        val actions = mutableListOf<String>()
        var refreshCalls = 0

        override suspend fun enqueue(request: OfflineDownloadRequest): EnqueueOutcome {
            enqueued += request
            return enqueueOutcome
        }

        override suspend fun pause(id: String): AppResult<Unit> {
            actions += "pause:$id"
            return pauseResult
        }

        override suspend fun resume(id: String): AppResult<Unit> {
            actions += "resume:$id"
            return AppResult.Success(Unit)
        }

        override suspend fun retry(id: String): AppResult<Unit> {
            actions += "retry:$id"
            return AppResult.Success(Unit)
        }

        override suspend fun remove(id: String): AppResult<Unit> {
            actions += "remove:$id"
            return AppResult.Success(Unit)
        }

        override suspend fun refresh() {
            refreshCalls++
        }

        override suspend fun usageBytes(): Long = 0L

        override suspend fun availableBytes(): Long = 0L

        var completedEntry: OfflinePlaybackEntry? = null

        override suspend fun findCompleted(bvid: String, cid: Long, qn: Int): OfflinePlaybackEntry? = completedEntry
    }

    @Test
    fun `download page enqueues selected page and quality with video metadata`() = runTest(mainRule.dispatcher) {
        val downloads = FakeOfflineDownloads()
        val harness = VideoTestHarness(offlineDownloads = downloads)
        val viewModel = VideoViewModel(VideoRoute("BV1test00001", page = 1), harness.dependencies, mainRule.dispatcher)
        advanceUntilIdle()
        val page = testDetail().pages.last()

        viewModel.downloadPage(page, VideoQuality.P1080)

        advanceUntilIdle()
        val request = downloads.enqueued.single()
        assertEquals("BV1test00001", request.bvid)
        assertEquals(page.cid, request.cid)
        assertEquals(80, request.qn)
        assertEquals("测试视频", request.title)
        assertEquals(page.title, request.pageTitle)
        assertEquals(page.page, request.page)
        assertEquals(page.durationSec * 1000L, request.durationMs)
    }

    @Test
    fun `download page reports low space message and login gating`() = runTest(mainRule.dispatcher) {
        val downloads = FakeOfflineDownloads()
        downloads.enqueueOutcome = EnqueueOutcome.InsufficientStorage("存储空间不足：需要约 10 MB，当前可用 1 MB")
        val harness = VideoTestHarness(offlineDownloads = downloads, isLoggedIn = MutableStateFlow(false))
        val viewModel = VideoViewModel(VideoRoute("BV1test00001", page = 1), harness.dependencies, mainRule.dispatcher)
        advanceUntilIdle()
        val page = testDetail().pages.first()

        viewModel.downloadPage(page, VideoQuality.P1080Plus)
        advanceUntilIdle()
        assertTrue(downloads.enqueued.isEmpty())

        viewModel.downloadPage(page, VideoQuality.P720)
        advanceUntilIdle()
        assertEquals(64, downloads.enqueued.single().qn)
    }

    @Test
    fun `download actions delegate and surface errors`() = runTest(mainRule.dispatcher) {
        val downloads = FakeOfflineDownloads()
        downloads.pauseResult = AppResult.Failure(AppError.Unknown(IllegalStateException("下载任务不存在")))
        val harness = VideoTestHarness(offlineDownloads = downloads)
        val viewModel = VideoViewModel(VideoRoute("BV1test00001", page = 1), harness.dependencies, mainRule.dispatcher)
        advanceUntilIdle()

        viewModel.refreshDownloads()
        viewModel.pauseDownload("BV1_1001_80")
        viewModel.resumeDownload("BV1_1001_80")
        viewModel.retryDownload("BV1_1001_80")
        viewModel.removeDownload("BV1_1001_80")
        advanceUntilIdle()

        assertEquals(1, downloads.refreshCalls)
        assertEquals(
            listOf("pause:BV1_1001_80", "resume:BV1_1001_80", "retry:BV1_1001_80", "remove:BV1_1001_80"),
            downloads.actions,
        )
    }

    @Test
    fun `download state is exposed from offline downloads`() = runTest(mainRule.dispatcher) {
        val downloads = FakeOfflineDownloads()
        val record = DownloadRecord(
            id = "BV1_1001_80",
            bvid = "BV1test00001",
            cid = 1001L,
            qn = 80,
            title = "测试视频",
            coverUrl = "",
            upName = "测试UP",
            page = 1,
            pageTitle = "第一集",
            durationMs = 1_000L,
            estimatedBytes = 1_000L,
            downloadedBytes = 500L,
            totalBytes = 1_000L,
            status = DownloadStatus.Downloading,
            errorMessage = null,
            speedBytesPerSec = 100L,
            requestUri = "https://example.invalid/v.mp4",
            mimeType = "video/mp4",
            manifestPath = null,
            createdAtMs = 1L,
            updatedAtMs = 2L,
        )
        downloads.mutableState.value = DownloadUiState(records = listOf(record))
        val harness = VideoTestHarness(offlineDownloads = downloads)
        val viewModel = VideoViewModel(VideoRoute("BV1test00001", page = 1), harness.dependencies, mainRule.dispatcher)
        advanceUntilIdle()

        assertEquals(listOf(record), viewModel.downloadState.value.records)
        assertEquals(50, record.percent)
    }

    @Test
    fun `detail network failure falls back to completed offline download`() = runTest(mainRule.dispatcher) {
        val downloads = FakeOfflineDownloads()
        val record = DownloadRecord(
            id = "BV1test00001_1001_80",
            bvid = "BV1test00001",
            cid = 1001L,
            qn = 80,
            title = "测试视频",
            coverUrl = "",
            upName = "测试UP",
            page = 1,
            pageTitle = "第一集",
            durationMs = 600_000L,
            estimatedBytes = 1_000_000L,
            downloadedBytes = 1_000_000L,
            totalBytes = 1_000_000L,
            status = DownloadStatus.Completed,
            errorMessage = null,
            speedBytesPerSec = 0L,
            requestUri = "file:///offline/manifest.mpd",
            mimeType = "application/dash+xml",
            manifestPath = "/offline/manifest.mpd",
            createdAtMs = 1L,
            updatedAtMs = 2L,
        )
        downloads.mutableState.value = DownloadUiState(records = listOf(record))
        downloads.completedEntry = OfflinePlaybackEntry(
            id = record.id,
            uri = record.requestUri,
            mimeType = record.mimeType,
            durationMs = record.durationMs,
            manifestPath = record.manifestPath,
        )
        val harness = VideoTestHarness(offlineDownloads = downloads)
        harness.detailSource.handler = { _, _ ->
            AppResult.Failure(AppError.Unknown(IllegalStateException("网络不可用")))
        }
        harness.resolver.handler = { request ->
            AppResult.Success(
                ResolvedPlayback(
                    media = PlayableMedia.Offline(
                        downloadId = record.id,
                        uri = record.requestUri,
                        mimeType = record.mimeType,
                    ),
                    durationMs = record.durationMs,
                ),
            )
        }
        val viewModel = VideoViewModel(VideoRoute("BV1test00001", cid = 1001L), harness.dependencies, mainRule.dispatcher)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("测试视频", state.detail?.title)
        assertEquals(1001L, state.detail?.cid)
        assertEquals(null, state.detailError)
        assertEquals(1001L, harness.resolver.requests.single().cid)
        assertEquals(
            PlayableMedia.Offline(record.id, record.requestUri, record.mimeType),
            harness.engine.loaded.single().media,
        )
    }
}
