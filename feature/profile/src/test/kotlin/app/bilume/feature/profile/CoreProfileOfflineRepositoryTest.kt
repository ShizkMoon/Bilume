package app.bilume.feature.profile

import app.bilume.core.common.AppResult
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoreProfileOfflineRepositoryTest {
    private class FakeOfflineDownloads : OfflineDownloads {
        val mutableState = MutableStateFlow(DownloadUiState(loading = true))
        override val state: StateFlow<DownloadUiState> = mutableState

        var refreshCalls: Int = 0
            private set
        var onRefresh: suspend () -> Unit = {}

        override suspend fun refresh() {
            refreshCalls += 1
            onRefresh()
        }

        override suspend fun enqueue(request: OfflineDownloadRequest): EnqueueOutcome = error("unused")

        override suspend fun pause(id: String): AppResult<Unit> = error("unused")

        override suspend fun resume(id: String): AppResult<Unit> = error("unused")

        override suspend fun retry(id: String): AppResult<Unit> = error("unused")

        override suspend fun remove(id: String): AppResult<Unit> = error("unused")

        override suspend fun usageBytes(): Long = error("unused")

        override suspend fun availableBytes(): Long = error("unused")

        override suspend fun findCompleted(bvid: String, cid: Long, qn: Int): OfflinePlaybackEntry? =
            error("unused")
    }

    private fun record(
        id: String,
        status: DownloadStatus,
        downloadedBytes: Long,
        speedBytesPerSec: Long = 0L,
    ): DownloadRecord = DownloadRecord(
        id = id,
        bvid = "BV1",
        cid = 1L,
        qn = 80,
        title = "标题 $id",
        coverUrl = "",
        upName = "UP",
        page = 1,
        pageTitle = "第一集",
        durationMs = 1_000L,
        estimatedBytes = 2_000L,
        downloadedBytes = downloadedBytes,
        totalBytes = 2_000L,
        status = status,
        errorMessage = null,
        speedBytesPerSec = speedBytesPerSec,
        requestUri = "https://example.invalid/$id.mp4",
        mimeType = "video/mp4",
        manifestPath = null,
        createdAtMs = 0L,
        updatedAtMs = 0L,
    )

    @Test
    fun `usage sums completed and unfinished records and suppresses duplicate emissions`() =
        runTest(UnconfinedTestDispatcher()) {
            val downloads = FakeOfflineDownloads()
            val repository = CoreProfileOfflineRepository(downloads)
            val emissions = mutableListOf<Long>()
            val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                repository.usedBytes.collect { emissions += it }
            }
            runCurrent()
            assertEquals(listOf(0L), emissions)

            val records = listOf(
                record("a", DownloadStatus.Completed, 1_000L),
                record("b", DownloadStatus.Completed, 1_000L),
                record("c", DownloadStatus.Downloading, 400L),
            )
            downloads.mutableState.value = DownloadUiState(records = records)
            runCurrent()
            assertEquals(listOf(0L, 2_400L), emissions)

            downloads.mutableState.value = DownloadUiState(
                records = records.map { it.copy(speedBytesPerSec = 99L) },
            )
            runCurrent()
            assertEquals(listOf(0L, 2_400L), emissions)

            downloads.mutableState.value = DownloadUiState(
                records = records.map {
                    if (it.id == "c") it.copy(downloadedBytes = 800L) else it
                },
            )
            runCurrent()
            assertEquals(listOf(0L, 2_400L, 2_800L), emissions)

            downloads.onRefresh = {
                downloads.mutableState.value = DownloadUiState(
                    records = listOf(record("a", DownloadStatus.Completed, 5_000L)),
                )
            }
            repository.refresh()
            runCurrent()

            assertEquals(1, downloads.refreshCalls)
            assertEquals(listOf(0L, 2_400L, 2_800L, 5_000L), emissions)
            collector.cancel()
        }
}
