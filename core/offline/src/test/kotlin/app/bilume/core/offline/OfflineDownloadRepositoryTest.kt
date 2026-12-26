package app.bilume.core.offline

import android.net.Uri
import androidx.media3.exoplayer.offline.Download
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.isSuccess
import app.bilume.core.data.playback.DecoderCapabilities
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.network.DashInfo
import app.bilume.core.network.DashMediaTrack
import app.bilume.core.network.DurlInfo
import app.bilume.core.network.PlayUrl
import app.bilume.core.network.SegmentBaseInfo
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineDownloadRepositoryTest {

    private val tempDir: File = Files.createTempDirectory("offline-repo").toFile()
    private val manifestDir = File(tempDir, "manifests")
    private val offlineDir = File(tempDir, "offline")
    private val store = DownloadRecordStore(File(tempDir, "downloads.json"))
    private val backend = FakeDownloadBackend()
    private val settings = FakeSettingsRepository()
    private var now = 1_000L
    private var freeBytes = 2L * 1024 * 1024 * 1024
    private lateinit var scope: CoroutineScope

    private fun repository(
        playUrl: AppResult<PlayUrl> = AppResult.Success(dashPlayUrl()),
        dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(),
        clockMs: () -> Long = { now },
    ): OfflineDownloadRepository {
        scope = CoroutineScope(dispatcher + SupervisorJob())
        return OfflineDownloadRepository(
            backend = backend,
            recordStore = store,
            manifestDir = manifestDir,
            offlineDir = offlineDir,
            settingsRepository = settings,
            playUrlResolver = { _, _, _ -> playUrl },
            scope = scope,
            dispatcher = dispatcher,
            clockMs = clockMs,
            availableBytes = { freeBytes },
            capabilitiesProvider = { DecoderCapabilities() },
        )
    }

    @After
    fun tearDown() {
        if (::scope.isInitialized) scope.cancel()
        tempDir.deleteRecursively()
    }

    @Test
    fun `enqueue dash writes manifest persists metadata and adds backend transfer`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        val outcome = repository.enqueue(downloadRequest())

        assertEquals(EnqueueOutcome.Enqueued, outcome)
        val request = backend.added.single()
        val expectedId = OfflineDownloadRepository.downloadId("BV1xx411c7mD", 1001L, 80)
        assertEquals(expectedId, request.id)
        assertEquals("application/dash+xml", request.mimeType)
        assertTrue(request.uri.startsWith("file://"))
        val manifest = File(Uri.parse(request.uri).path!!)
        assertTrue(manifest.exists())
        assertTrue(manifest.readText().contains("Representation"))
        val stored = store.read().single()
        assertEquals(manifest.absolutePath, stored.manifestPath)
        assertEquals("测试视频", stored.title)
        assertEquals(1, backend.initializeCount)
    }

    @Test
    fun `enqueue progressive uses durl url`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository(
            AppResult.Success(
                PlayUrl(
                    quality = 64,
                    timelengthMs = 60_000L,
                    durl = listOf(DurlInfo(url = "https://upos.example/video.mp4", lengthMs = 60_000L)),
                ),
            ),
        )

        assertEquals(EnqueueOutcome.Enqueued, repository.enqueue(downloadRequest(qn = 64)))
        val request = backend.added.single()
        assertEquals("https://upos.example/video.mp4", request.uri)
        assertEquals("video/mp4", request.mimeType)
        assertNull(store.read().single().manifestPath)
    }

    @Test
    fun `enqueue applies backend state immediately even when add event is lost`() =
        runTest(UnconfinedTestDispatcher()) {
            backend.emitEvents = false
            val repository = repository()

            assertEquals(EnqueueOutcome.Enqueued, repository.enqueue(downloadRequest()))

            val record = repository.state.value.records.single()
            assertEquals(backend.added.single().id, record.id)
            assertEquals(DownloadStatus.Queued, record.status)
            assertFalse(repository.state.value.loading)
        }

    @Test
    fun `enqueue keeps pending queued while backend index lags then applies confirmation event`() =
        runTest(UnconfinedTestDispatcher()) {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val repository = repository(dispatcher = dispatcher, clockMs = { now + testScheduler.currentTime })
            backend.deferAdd = true

            assertEquals(EnqueueOutcome.Enqueued, repository.enqueue(downloadRequest()))
            val id = backend.added.single().id
            val pending = repository.state.value.records.single()
            assertEquals(id, pending.id)
            assertEquals(DownloadStatus.Queued, pending.status)
            assertNull(pending.errorMessage)

            backend.confirmDeferredAdd(id, state = Download.STATE_DOWNLOADING)
            runCurrent()
            val confirmed = repository.state.value.records.single()
            assertEquals(DownloadStatus.Downloading, confirmed.status)
            assertNull(confirmed.errorMessage)

            advanceTimeBy(OfflineDownloadRepository.ADD_CONFIRM_TIMEOUT_MS + 1L)
            runCurrent()
            assertEquals(DownloadStatus.Downloading, repository.state.value.records.single().status)
            scope.cancel()
        }

    @Test
    fun `deferred add without confirmation fails only after grace timeout`() = runTest(UnconfinedTestDispatcher()) {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = repository(dispatcher = dispatcher, clockMs = { now + testScheduler.currentTime })
        backend.deferAdd = true

        assertEquals(EnqueueOutcome.Enqueued, repository.enqueue(downloadRequest()))
        assertEquals(DownloadStatus.Queued, repository.state.value.records.single().status)

        advanceTimeBy(OfflineDownloadRepository.ADD_CONFIRM_TIMEOUT_MS - 1L)
        runCurrent()
        assertEquals(DownloadStatus.Queued, repository.state.value.records.single().status)

        advanceTimeBy(2L)
        runCurrent()
        val failed = repository.state.value.records.single()
        assertEquals(DownloadStatus.Failed, failed.status)
        assertTrue(failed.errorMessage.orEmpty().contains("离线文件信息已失效"))
        scope.cancel()
    }

    @Test
    fun `deferred add snapshot failure at timeout fails record and retries reconciliation bounded`() =
        runTest(UnconfinedTestDispatcher()) {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val repository = repository(dispatcher = dispatcher, clockMs = { now + testScheduler.currentTime })
            backend.deferAdd = true

            assertEquals(EnqueueOutcome.Enqueued, repository.enqueue(downloadRequest()))
            assertEquals(DownloadStatus.Queued, repository.state.value.records.single().status)

            backend.snapshotFailuresRemaining = Int.MAX_VALUE
            val snapshotsBefore = backend.snapshotCount
            advanceTimeBy(OfflineDownloadRepository.ADD_CONFIRM_TIMEOUT_MS + 1L)
            runCurrent()

            val failed = repository.state.value.records.single()
            assertEquals(DownloadStatus.Failed, failed.status)
            assertTrue(failed.errorMessage.orEmpty().contains("离线文件信息已失效"))
            assertFalse(repository.state.value.loading)

            advanceUntilIdle()

            assertEquals(
                1 + OfflineDownloadRepository.ADD_CONFIRM_MAX_RETRIES,
                backend.snapshotCount - snapshotsBefore,
            )
            assertEquals(DownloadStatus.Failed, repository.state.value.records.single().status)
            scope.cancel()
        }

    @Test
    fun `deferred add confirmed as backend failure uses failure reason instead of missing metadata`() =
        runTest(UnconfinedTestDispatcher()) {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val repository = repository(dispatcher = dispatcher, clockMs = { now + testScheduler.currentTime })
            backend.deferAdd = true

            assertEquals(EnqueueOutcome.Enqueued, repository.enqueue(downloadRequest()))
            val id = backend.added.single().id
            assertEquals(DownloadStatus.Queued, repository.state.value.records.single().status)

            backend.confirmDeferredAdd(id, state = Download.STATE_FAILED, failureReason = 2)
            runCurrent()
            val failed = repository.state.value.records.single()
            assertEquals(DownloadStatus.Failed, failed.status)
            assertEquals("存储空间不足，请清理空间后重试", failed.errorMessage)
            scope.cancel()
        }

    @Test
    fun `download backend event is delivered to a delayed subscriber`() =
        runTest(UnconfinedTestDispatcher()) {
            val events = downloadBackendEventFlow()
            assertTrue(events.tryEmit(Unit))

            val received = mutableListOf<Unit>()
            val job = launch { events.collect { received += it } }
            runCurrent()

            assertEquals(1, received.size)
            job.cancel()
        }

    @Test
    fun `duplicate enqueue returns already exists without second backend add`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        assertEquals(EnqueueOutcome.Enqueued, repository.enqueue(downloadRequest()))
        assertEquals(EnqueueOutcome.AlreadyExists(backend.added.single().id), repository.enqueue(downloadRequest()))
        assertEquals(1, backend.added.size)
    }

    @Test
    fun `insufficient storage returns readable chinese message and does not add`() = runTest(UnconfinedTestDispatcher()) {
        freeBytes = 1024L
        val repository = repository()

        val outcome = repository.enqueue(downloadRequest())

        assertTrue(outcome is EnqueueOutcome.InsufficientStorage)
        assertTrue((outcome as EnqueueOutcome.InsufficientStorage).message.contains("存储空间不足"))
        assertTrue(backend.added.isEmpty())
        assertTrue(store.read().isEmpty())
    }

    @Test
    fun `play url failure surfaces readable failure`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository(AppResult.Failure(AppError.NetworkUnavailable))
        val outcome = repository.enqueue(downloadRequest())
        assertTrue(outcome is EnqueueOutcome.Failed)
        assertTrue((outcome as EnqueueOutcome.Failed).message.isNotBlank())
    }

    @Test
    fun `state mapping computes progress speed pause resume and completed`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()
        repository.enqueue(downloadRequest())
        val id = backend.added.single().id
        backend.setDownload(
            BackendDownload(
                id = id,
                state = Download.STATE_DOWNLOADING,
                stopReason = Download.STOP_REASON_NONE,
                failureReason = Download.FAILURE_REASON_NONE,
                downloadedBytes = 1_000_000L,
                contentLength = 4_000_000L,
                percent = 25f,
                updateTimeMs = now,
            ),
        )
        repository.refresh()
        var record = repository.state.value.records.single()
        assertEquals(DownloadStatus.Downloading, record.status)
        assertEquals(25, record.percent)
        assertEquals(4_000_000L, record.totalBytes)

        now += 1_000L
        backend.setDownload(
            backend.currentDownload(id)!!.copy(
                downloadedBytes = 2_000_000L,
                percent = 50f,
                updateTimeMs = now,
            ),
        )
        repository.refresh()
        record = repository.state.value.records.single()
        assertEquals(1_000_000L, record.speedBytesPerSec)

        assertTrue(repository.pause(id).isSuccess)
        assertEquals(DownloadStatus.Paused, repository.state.value.records.single().status)
        assertEquals(0L, repository.state.value.records.single().speedBytesPerSec)

        assertTrue(repository.resume(id).isSuccess)
        assertEquals(DownloadStatus.Queued, repository.state.value.records.single().status)

        backend.setDownload(backend.currentDownload(id)!!.copy(state = Download.STATE_COMPLETED, percent = 100f))
        repository.refresh()
        record = repository.state.value.records.single()
        assertEquals(DownloadStatus.Completed, record.status)
        assertEquals(100, record.percent)
    }

    @Test
    fun `failed download maps failure reason and retry re-adds backend request`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()
        repository.enqueue(downloadRequest())
        val id = backend.added.single().id
        backend.setDownload(
            BackendDownload(
                id = id,
                state = Download.STATE_FAILED,
                stopReason = Download.STOP_REASON_NONE,
                failureReason = 2,
                downloadedBytes = 0L,
                contentLength = 4_000_000L,
                percent = 0f,
                updateTimeMs = now,
            ),
        )
        repository.refresh()
        val failed = repository.state.value.records.single()
        assertEquals(DownloadStatus.Failed, failed.status)
        assertEquals("存储空间不足，请清理空间后重试", failed.errorMessage)

        assertTrue(repository.retry(id).isSuccess)
        assertEquals(2, backend.added.size)
        assertEquals(id, backend.added.last().id)
        assertTrue(backend.removedIds.contains(id))
    }

    @Test
    fun `orphan metadata after index loss becomes failed and retry recovers queue`() = runTest(UnconfinedTestDispatcher()) {
        store.upsert(
            DownloadMetadata(
                id = "BV1xx411c7mD_1001_64",
                bvid = "BV1xx411c7mD",
                cid = 1001L,
                qn = 64,
                title = "测试视频",
                coverUrl = "",
                upName = "",
                page = 1,
                pageTitle = "",
                durationMs = 60_000L,
                estimatedBytes = 1_000L,
                requestUri = "https://upos.example/video.mp4",
                mimeType = "video/mp4",
                manifestPath = null,
                createdAtMs = now,
            ),
        )
        val repository = repository()
        repository.refresh()

        val record = repository.state.value.records.single()
        assertEquals(DownloadStatus.Failed, record.status)
        assertTrue(record.errorMessage.orEmpty().contains("离线文件信息已失效"))

        assertTrue(repository.retry(record.id).isSuccess)
        assertEquals(1, backend.added.size)
        assertEquals(record.id, backend.added.single().id)
    }

    @Test
    fun `wifi only setting syncs backend requirements and waiting state`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()
        repository.refresh()
        assertEquals(true, backend.lastWifiOnly)

        settings.state.value = settings.state.value.copy(download = app.bilume.core.datastore.DownloadPreferences(wifiOnly = false))
        runCurrent()
        assertEquals(false, backend.lastWifiOnly)

        backend.waiting = true
        repository.refresh()
        assertTrue(repository.state.value.waitingForRequirements)
    }

    @Test
    fun `remove deletes metadata manifest and backend download`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()
        repository.enqueue(downloadRequest())
        val manifest = File(store.read().single().manifestPath!!)
        val id = backend.added.single().id

        assertTrue(repository.remove(id).isSuccess)

        assertTrue(store.read().isEmpty())
        assertFalse(manifest.exists())
        assertTrue(backend.currentDownload(id) == null)
        assertTrue(repository.state.value.records.isEmpty())
    }

    @Test
    fun `remove fails and keeps metadata manifest when record store write fails`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()
        repository.enqueue(downloadRequest())
        val stored = store.read().single()
        val manifest = File(stored.manifestPath!!)
        val blocker = File(tempDir, "downloads.json.tmp")
        assertTrue(blocker.mkdirs())

        val failed = repository.remove(stored.id)

        assertTrue(failed is AppResult.Failure)
        assertEquals(stored.id, store.read().single().id)
        assertTrue(manifest.exists())

        assertTrue(blocker.delete())
        assertTrue(repository.remove(stored.id).isSuccess)
        assertTrue(store.read().isEmpty())
        assertFalse(manifest.exists())
    }

    @Test
    fun `find completed requires dash manifest and prefers requested quality`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()
        repository.enqueue(downloadRequest(qn = 80))
        val id = backend.added.single().id
        backend.setDownload(
            backend.currentDownload(id)!!.copy(state = Download.STATE_COMPLETED, percent = 100f),
        )
        repository.refresh()

        val entry = repository.findCompleted("BV1xx411c7mD", 1001L, 80)
        assertNotNull(entry)
        assertEquals(id, entry!!.id)
        assertTrue(File(Uri.parse(entry.uri).path!!).exists())
        assertEquals(id, repository.findCompleted("BV1xx411c7mD", 1001L, 16)?.id)
        assertNull(repository.findCompleted("BV1xx411c7mD", 9999L, 80))

        File(store.read().single().manifestPath!!).delete()
        assertNull(repository.findCompleted("BV1xx411c7mD", 1001L, 80))
    }

    private fun downloadRequest(qn: Int = 80) = OfflineDownloadRequest(
        bvid = "BV1xx411c7mD",
        cid = 1001L,
        qn = qn,
        title = "测试视频",
        coverUrl = "https://i.example/cover.jpg",
        upName = "测试UP",
        page = 1,
        pageTitle = "第一P",
        durationMs = 120_000L,
    )

    private fun dashPlayUrl(): PlayUrl = PlayUrl(
        quality = 80,
        timelengthMs = 120_000L,
        dash = DashInfo(
            durationMs = 120_000L,
            video = listOf(
                DashMediaTrack(
                    id = 1,
                    baseUrl = "https://upos.example/video.m4s?sign=1",
                    backupUrls = listOf("https://backup.example/video.m4s?sign=2"),
                    bandwidth = 2_000_000L,
                    mimeType = "video/mp4",
                    codecs = "avc1.64001f",
                    width = 1920,
                    height = 1080,
                    frameRate = "30",
                    codecid = 7,
                    segmentBase = SegmentBaseInfo("0-999", "1000-1999"),
                ),
            ),
            audio = listOf(
                DashMediaTrack(
                    id = 2,
                    baseUrl = "https://upos.example/audio.m4s?sign=3",
                    bandwidth = 128_000L,
                    mimeType = "audio/mp4",
                    codecs = "mp4a.40.2",
                    codecid = 30280,
                    segmentBase = SegmentBaseInfo("0-999", "1000-1999"),
                ),
            ),
        ),
    )

    @Test
    fun `retry waits for removing download and keeps metadata when timeout`() = runTest(UnconfinedTestDispatcher()) {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = repository(dispatcher = dispatcher, clockMs = { now + testScheduler.currentTime })
        repository.enqueue(downloadRequest())
        val id = backend.added.single().id
        backend.removeKeepsRemoving = true

        var retryResult: AppResult<Unit>? = null
        val job = launch {
            retryResult = repository.retry(id)
        }
        advanceTimeBy(OfflineDownloadRepository.REMOVE_WAIT_MS + OfflineDownloadRepository.REMOVE_POLL_MS + 1L)
        job.join()

        assertTrue(retryResult is AppResult.Failure)
        assertEquals(1, backend.added.size)
        assertEquals(id, store.read().single().id)
        assertNotNull(backend.currentDownload(id))
        scope.cancel()
    }

    @Test
    fun `remove retries snapshot failure before confirming deletion`() = runTest(UnconfinedTestDispatcher()) {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = repository(dispatcher = dispatcher, clockMs = { now + testScheduler.currentTime })
        repository.enqueue(downloadRequest())
        val id = backend.added.single().id
        backend.snapshotFailuresRemaining = 1

        var removeResult: AppResult<Unit>? = null
        val job = launch {
            removeResult = repository.remove(id)
        }
        advanceTimeBy(OfflineDownloadRepository.REMOVE_POLL_MS + 1L)
        job.join()

        assertTrue(removeResult?.isSuccess == true)
        assertTrue(store.read().isEmpty())
        assertNull(backend.currentDownload(id))
        scope.cancel()
    }

    @Test
    fun `remove keeps metadata and manifest when snapshot failures exhaust timeout`() = runTest(UnconfinedTestDispatcher()) {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = repository(dispatcher = dispatcher, clockMs = { now + testScheduler.currentTime })
        repository.enqueue(downloadRequest())
        val stored = store.read().single()
        val manifest = File(stored.manifestPath!!)
        backend.removeKeepsRemoving = false
        backend.snapshotFailuresRemaining = Int.MAX_VALUE

        var removeResult: AppResult<Unit>? = null
        val job = launch {
            removeResult = repository.remove(stored.id)
        }
        advanceTimeBy(OfflineDownloadRepository.REMOVE_WAIT_MS + OfflineDownloadRepository.REMOVE_POLL_MS + 1L)
        job.join()

        assertTrue(removeResult is AppResult.Failure)
        assertEquals(stored.id, store.read().single().id)
        assertTrue(manifest.exists())
        scope.cancel()
    }

    @Test
    fun `construction delays backend initialization until first operation`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()

        assertEquals(0, backend.initializeCount)
        assertTrue(repository.state.value.loading)

        repository.refresh()

        assertEquals(1, backend.initializeCount)
        assertFalse(repository.state.value.loading)
        scope.cancel()
    }

    @Test
    fun `initialization failure exposes error and retries on next operation`() = runTest(UnconfinedTestDispatcher()) {
        val repository = repository()
        backend.initializeFailuresRemaining = 1

        repository.refresh()
        assertEquals(1, backend.initializeCount)
        assertNotNull(repository.state.value.loadError)
        assertTrue(repository.state.value.records.isEmpty())

        repository.refresh()
        assertEquals(2, backend.initializeCount)
        assertNull(repository.state.value.loadError)
        assertTrue(repository.state.value.records.isEmpty())
        scope.cancel()
    }

    @Test
    fun `idle repository suspends polling until a download becomes active`() = runTest(UnconfinedTestDispatcher()) {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = repository(dispatcher = dispatcher)

        repository.refresh()
        advanceUntilIdle()
        val idleSnapshots = backend.snapshotCount
        advanceTimeBy(10_000L)
        advanceUntilIdle()
        assertEquals(idleSnapshots, backend.snapshotCount)

        repository.enqueue(downloadRequest())
        val id = backend.added.single().id
        backend.setDownload(
            BackendDownload(
                id = id,
                state = Download.STATE_DOWNLOADING,
                stopReason = Download.STOP_REASON_NONE,
                failureReason = Download.FAILURE_REASON_NONE,
                downloadedBytes = 1_000L,
                contentLength = 4_000L,
                percent = 25f,
                updateTimeMs = now,
            ),
        )
        repository.refresh()
        val beforePoll = backend.snapshotCount
        advanceTimeBy(OfflineDownloadRepository.PROGRESS_TICK_MS + 1L)
        assertEquals(beforePoll + 1, backend.snapshotCount)

        backend.setDownload(backend.currentDownload(id)!!.copy(state = Download.STATE_COMPLETED, percent = 100f))
        advanceTimeBy(OfflineDownloadRepository.PROGRESS_TICK_MS)
        advanceUntilIdle()
        assertEquals(DownloadStatus.Completed, repository.state.value.records.single().status)
        scope.cancel()
    }
}

private class FakeDownloadBackend : DownloadBackend {
    private val mutableEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    override val events: Flow<Unit> = mutableEvents
    val added = mutableListOf<DownloadTransferRequest>()
    val removedIds = mutableListOf<String>()
    private val downloads = LinkedHashMap<String, BackendDownload>()
    var waiting: Boolean = false
    var lastWifiOnly: Boolean? = null
    var initializeCount: Int = 0
    var initializeFailuresRemaining: Int = 0
    var snapshotFailuresRemaining: Int = 0
    var removeKeepsRemoving: Boolean = false
    var snapshotCount: Int = 0
    var emitEvents: Boolean = true
    var deferAdd: Boolean = false

    override suspend fun initialize() {
        initializeCount++
        if (initializeFailuresRemaining > 0) {
            initializeFailuresRemaining--
            throw IllegalStateException("模拟初始化失败")
        }
    }

    override suspend fun snapshot(): BackendSnapshot {
        snapshotCount++
        if (snapshotFailuresRemaining > 0) {
            snapshotFailuresRemaining--
            throw IllegalStateException("模拟快照失败")
        }
        return BackendSnapshot(downloads.values.toList(), waiting)
    }

    override suspend fun add(request: DownloadTransferRequest) {
        added += request
        if (deferAdd) return
        downloads[request.id] = BackendDownload(
            id = request.id,
            state = Download.STATE_QUEUED,
            stopReason = Download.STOP_REASON_NONE,
            failureReason = Download.FAILURE_REASON_NONE,
            downloadedBytes = 0L,
            contentLength = 0L,
            percent = 0f,
            updateTimeMs = 0L,
        )
        emitEvent()
    }

    fun confirmDeferredAdd(
        id: String,
        state: Int = Download.STATE_QUEUED,
        failureReason: Int = Download.FAILURE_REASON_NONE,
    ) {
        downloads[id] = BackendDownload(
            id = id,
            state = state,
            stopReason = Download.STOP_REASON_NONE,
            failureReason = failureReason,
            downloadedBytes = 0L,
            contentLength = 0L,
            percent = 0f,
            updateTimeMs = 0L,
        )
        emitEvent()
    }

    override suspend fun remove(id: String) {
        removedIds += id
        if (removeKeepsRemoving) {
            val current = downloads[id]
            if (current != null) {
                downloads[id] = current.copy(state = Download.STATE_REMOVING)
            }
        } else {
            downloads.remove(id)
        }
        emitEvent()
    }

    override suspend fun setStopReason(id: String, reason: Int) {
        val current = downloads[id] ?: return
        downloads[id] = if (reason == Download.STOP_REASON_NONE) {
            current.copy(state = Download.STATE_QUEUED, stopReason = reason)
        } else {
            current.copy(state = Download.STATE_STOPPED, stopReason = reason)
        }
        emitEvent()
    }

    override suspend fun resumeAll() {
        downloads.keys.forEach { id ->
            val current = downloads[id] ?: return@forEach
            if (current.state == Download.STATE_STOPPED) {
                downloads[id] = current.copy(state = Download.STATE_QUEUED, stopReason = Download.STOP_REASON_NONE)
            }
        }
        emitEvent()
    }

    override suspend fun setWifiOnly(wifiOnly: Boolean) {
        lastWifiOnly = wifiOnly
        emitEvent()
    }

    fun setDownload(download: BackendDownload) {
        downloads[download.id] = download
        emitEvent()
    }

    fun currentDownload(id: String): BackendDownload? = downloads[id]

    private fun emitEvent() {
        if (emitEvents) mutableEvents.tryEmit(Unit)
    }
}

private class FakeSettingsRepository : SettingsRepository {
    val state = MutableStateFlow(AppPreferences())
    private val clears = MutableSharedFlow<CacheClearTarget>(extraBufferCapacity = 4)
    override val preferences: Flow<AppPreferences> = state
    override val clearRequests: SharedFlow<CacheClearTarget> = clears

    override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        state.value = transform(state.value)
    }

    override suspend fun requestCacheClear(target: CacheClearTarget) = Unit
}
