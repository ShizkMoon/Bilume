package app.bilume.core.player

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.MediaErrorKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackControllerTest {

    @Test
    fun `load resolves media reads stored progress and propagates subtitles and marks`() = runTest {
        val engine = FakePlayerEngine()
        val media = PlayableMedia.Progressive("https://cdn.example.com/v.m4s", "https://cdn.example.com/a.m4s")
        val subtitles = listOf(SubtitleTrack(1, "zh-CN", "中文", "https://cdn.example.com/s.json"))
        val marks = listOf(TimelineMark(1_000L, 2_000L, TimelineMarkKind.Sponsor, "s", TimelineMarkSource.SponsorBlock))
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(media, 100_000L, subtitles, marks)))
        val history = FakeHistory(stored = 42_000L)
        val controller = newController(engine, resolver, history, clock = { 0L })

        controller.load("BV1xx", 1001L, qn = 80, title = "title")
        advanceUntilIdle()

        assertEquals(PlaybackRequest("BV1xx", 1001L, 80), resolver.requests.single())
        assertEquals(1, engine.loadCount)
        assertEquals(media, engine.loadedMedia)
        assertEquals(42_000L, engine.loadedStart)
        assertTrue(engine.loadedPlayWhenReady)
        assertEquals(PlaybackQueueItem("BV1xx", 1001L, 80, "title"), controller.currentItem.value)
        assertEquals(subtitles, controller.subtitles.value)
        assertEquals(marks, controller.timelineMarks.value)
        assertEquals(PlayerState.Preparing, controller.state.value)

        engine.becomeReady(100_000L, playWhenReady = true)
        advanceUntilIdle()
        assertEquals(PlayerState.Ready(100_000L, true, true, false, 1f), controller.state.value)
        assertTrue(controller.isPlaying.value)
    }

    @Test
    fun `supplements arrive after engine load without blocking first frame`() = runTest {
        val engine = FakePlayerEngine()
        val media = PlayableMedia.Progressive("https://cdn.example.com/v.m4s", audioUrl = null)
        val subtitles = listOf(SubtitleTrack(2, "zh-CN", "中文", "https://cdn.example.com/s.json"))
        val marks = listOf(TimelineMark(3_000L, 4_000L, TimelineMarkKind.Chapter, "章节", TimelineMarkSource.ViewPoints))
        val supplements = MutableSharedFlow<PlaybackSupplement>(extraBufferCapacity = 4)
        val resolver = object : PlaybackMediaResolver {
            override suspend fun resolve(request: PlaybackRequest): AppResult<ResolvedPlayback> =
                AppResult.Success(ResolvedPlayback(media = media, durationMs = 100_000L))

            override fun supplements(request: PlaybackRequest) = supplements
        }
        val controller = newController(engine, resolver, FakeHistory(), clock = { 0L })

        controller.load("BV1slow", 1L)
        advanceUntilIdle()

        assertEquals(1, engine.loadCount)
        assertEquals(media, engine.loadedMedia)
        assertTrue(controller.subtitles.value.isEmpty())
        assertTrue(controller.timelineMarks.value.isEmpty())

        supplements.emit(PlaybackSupplement(subtitles = subtitles, timelineMarks = marks))
        advanceUntilIdle()

        assertEquals(subtitles, controller.subtitles.value)
        assertEquals(marks, controller.timelineMarks.value)
        assertEquals(1, engine.loadCount)
    }

    @Test
    fun `supplement failure is ignored and playback stays loaded`() = runTest {
        val engine = FakePlayerEngine()
        val media = PlayableMedia.Progressive("https://cdn.example.com/v.m4s", audioUrl = null)
        val resolver = object : PlaybackMediaResolver {
            override suspend fun resolve(request: PlaybackRequest): AppResult<ResolvedPlayback> =
                AppResult.Success(ResolvedPlayback(media = media, durationMs = 100_000L))

            override fun supplements(request: PlaybackRequest) = flow<PlaybackSupplement> {
                throw IllegalStateException("playerV2 failed")
            }
        }
        val controller = newController(engine, resolver, FakeHistory(), clock = { 0L })

        controller.load("BV1fail", 1L)
        advanceUntilIdle()

        assertEquals(1, engine.loadCount)
        assertEquals(media, engine.loadedMedia)
        assertEquals(PlayerState.Preparing, controller.state.value)
    }

    @Test
    fun `resolver failure and unavailable media surface error without loading engine`() = runTest {
        val engine = FakePlayerEngine()
        val history = FakeHistory()
        val timeoutResolver = FakeResolver(AppResult.Failure(AppError.Timeout))
        val controller = newController(engine, timeoutResolver, history, clock = { 0L })

        controller.load("BV1", 1L)
        advanceUntilIdle()

        assertEquals(PlayerState.Error(AppError.Timeout), controller.state.value)
        assertEquals(0, engine.loadCount)
        assertNull(controller.currentItem.value)

        val unavailable = PlayableMedia.Unavailable(AppError.Media(403, MediaErrorKind.Region))
        val unavailableResolver = FakeResolver(AppResult.Success(ResolvedPlayback(unavailable)))
        val controller2 = newController(engine, unavailableResolver, history, clock = { 0L })
        controller2.load("BV2", 2L)
        advanceUntilIdle()

        assertEquals(PlayerState.Error(AppError.Media(403, MediaErrorKind.Region)), controller2.state.value)
        assertEquals(0, engine.loadCount)
    }

    @Test
    fun `progress heartbeat is throttled to fifteen seconds and flushed immediately on pause`() = runTest {
        var now = 1_000L
        val engine = FakePlayerEngine()
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(PlayableMedia.Progressive("https://v", null), 100_000L)))
        val history = FakeHistory()
        val controller = newController(engine, resolver, history, clock = { now })

        controller.load("BV1", 10L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(100_000L, playWhenReady = true)
        advanceUntilIdle()

        now = 11_000L
        engine.emitPosition(10_000L)
        advanceUntilIdle()
        assertTrue(history.reports.isEmpty())

        now = 16_000L
        engine.emitPosition(15_000L)
        advanceUntilIdle()
        assertEquals(listOf(Triple("BV1", 15_000L, 100_000L)), history.reports)

        now = 17_000L
        engine.emitPosition(16_000L)
        advanceUntilIdle()
        assertEquals(1, history.reports.size)

        controller.pause()
        advanceUntilIdle()
        assertEquals(2, history.reports.size)
        assertEquals(Triple("BV1", 16_000L, 100_000L), history.reports.last())
        assertFalse(engine.isPlaying.value)
    }

    @Test
    fun `in memory resume cache is preferred over history store on reload`() = runTest {
        var now = 1_000L
        val engine = FakePlayerEngine()
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(PlayableMedia.Progressive("https://v", null), 100_000L)))
        val history = FakeHistory(stored = 42_000L)
        val controller = newController(engine, resolver, history, clock = { now })
        val item = PlaybackQueueItem("BV1", 10L)

        controller.load(item)
        advanceUntilIdle()
        engine.becomeReady(100_000L, playWhenReady = true)
        advanceUntilIdle()
        assertEquals(1, history.loadCalls)

        now = 30_000L
        engine.emitPosition(28_000L)
        controller.pause()
        advanceUntilIdle()
        assertEquals(42_000L, engine.loadedStart)

        controller.load(item)
        advanceUntilIdle()
        assertEquals(2, engine.loadCount)
        assertEquals(28_000L, engine.loadedStart)
        assertEquals(1, history.loadCalls)
    }

    @Test
    fun `progress report retries at most twice and then gives up`() = runTest {
        var now = 1_000L
        val engine = FakePlayerEngine()
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(PlayableMedia.Progressive("https://v", null), 60_000L)))
        val flakyHistory = FakeHistory(failuresBeforeSuccess = 2)
        val controller = newController(engine, resolver, flakyHistory, clock = { now })

        controller.load("BV1", 1L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(60_000L, playWhenReady = true)
        advanceUntilIdle()
        now = 20_000L
        engine.emitPosition(20_000L)
        advanceUntilIdle()

        assertEquals(3, flakyHistory.attempts)
        assertEquals(1, flakyHistory.reports.size)

        val brokenHistory = FakeHistory(failuresBeforeSuccess = 99)
        val controller2 = newController(engine, resolver, brokenHistory, clock = { now })
        controller2.load("BV2", 2L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(60_000L, playWhenReady = true)
        advanceUntilIdle()
        now = 50_000L
        engine.emitPosition(50_000L)
        advanceUntilIdle()

        assertEquals(3, brokenHistory.attempts)
        assertTrue(brokenHistory.reports.isEmpty())
    }

    @Test
    fun `decode error auto falls back to progressive once then surfaces error`() = runTest {
        val engine = FakePlayerEngine()
        val fallback = PlayableMedia.Progressive("https://fallback/v", "https://fallback/a")
        val dash = PlayableMedia.Dash("<MPD/>", "cache-key", fallback = fallback)
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(dash, 50_000L)))
        val history = FakeHistory()
        val controller = newController(engine, resolver, history, clock = { 0L })

        controller.load("BV1", 1L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(50_000L, playWhenReady = true)
        advanceUntilIdle()
        engine.emitPosition(12_000L)

        engine.fail(AppError.Media(1, MediaErrorKind.Decode))
        advanceUntilIdle()

        assertEquals(2, engine.loadCount)
        assertEquals(fallback, engine.loadedMedia)
        assertEquals(12_000L, engine.loadedStart)
        assertEquals(PlayerState.Preparing, controller.state.value)

        engine.fail(AppError.Media(2, MediaErrorKind.Decode))
        advanceUntilIdle()

        assertEquals(PlayerState.Error(AppError.Media(2, MediaErrorKind.Decode)), controller.state.value)
        assertEquals(2, engine.loadCount)
        assertEquals(1, resolver.calls)
    }

    @Test
    fun `manifest parse error falls back to progressive when available`() = runTest {
        val engine = FakePlayerEngine()
        val fallback = PlayableMedia.Progressive("https://fallback/v", null)
        val dash = PlayableMedia.Dash("<MPD/>", "key", fallback = fallback)
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(dash, 30_000L)))
        val history = FakeHistory()
        val controller = newController(engine, resolver, history, clock = { 0L })

        controller.load("BV1", 1L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(30_000L, playWhenReady = true)
        advanceUntilIdle()

        engine.fail(AppError.Parse("dash", "malformed"))
        advanceUntilIdle()

        assertEquals(fallback, engine.loadedMedia)
        assertEquals(2, engine.loadCount)
    }

    @Test
    fun `expired signature resolves again once then surfaces error`() = runTest {
        val engine = FakePlayerEngine()
        val media = PlayableMedia.Progressive("https://v", null)
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(media, 30_000L)))
        val history = FakeHistory()
        val controller = newController(engine, resolver, history, clock = { 0L })

        controller.load("BV1", 1L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(30_000L, playWhenReady = true)
        advanceUntilIdle()

        engine.fail(AppError.Media(1, MediaErrorKind.Expired))
        advanceUntilIdle()
        assertEquals(2, resolver.calls)
        assertEquals(2, engine.loadCount)
        assertEquals(PlayerState.Preparing, controller.state.value)

        engine.fail(AppError.Media(2, MediaErrorKind.Expired))
        advanceUntilIdle()
        assertEquals(2, resolver.calls)
        assertEquals(PlayerState.Error(AppError.Media(2, MediaErrorKind.Expired)), controller.state.value)
    }

    @Test
    fun `network error is user action without automatic retry`() = runTest {
        val engine = FakePlayerEngine()
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(PlayableMedia.Progressive("https://v", null), 30_000L)))
        val history = FakeHistory()
        val controller = newController(engine, resolver, history, clock = { 0L })

        controller.load("BV1", 1L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(30_000L, playWhenReady = true)
        advanceUntilIdle()

        engine.fail(AppError.Media(1, MediaErrorKind.Network))
        advanceUntilIdle()

        assertEquals(PlayerState.Error(AppError.Media(1, MediaErrorKind.Network)), controller.state.value)
        assertEquals(1, engine.loadCount)
        assertEquals(1, resolver.calls)
    }

    @Test
    fun `user retry reloads current item and resets one shot auto retry budget`() = runTest {
        val engine = FakePlayerEngine()
        val media = PlayableMedia.Progressive("https://v", null)
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(media, 30_000L)))
        val history = FakeHistory()
        val controller = newController(engine, resolver, history, clock = { 0L })

        controller.load("BV1", 1L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(30_000L, playWhenReady = true)
        advanceUntilIdle()
        engine.emitPosition(8_000L)
        engine.fail(AppError.Timeout)
        advanceUntilIdle()
        assertEquals(PlayerState.Error(AppError.Timeout), controller.state.value)
        assertEquals(1, engine.loadCount)

        controller.retry()
        advanceUntilIdle()

        assertEquals(2, resolver.calls)
        assertEquals(2, engine.loadCount)
        assertEquals(8_000L, engine.loadedStart)
    }

    @Test
    fun `release flushes progress and ignores later engine states`() = runTest {
        var now = 1_000L
        val engine = FakePlayerEngine()
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(PlayableMedia.Progressive("https://v", null), 100_000L)))
        val history = FakeHistory()
        val controller = newController(engine, resolver, history, clock = { now })

        controller.load("BV1", 7L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(100_000L, playWhenReady = true)
        advanceUntilIdle()
        now = 5_000L
        engine.emitPosition(4_000L)

        controller.release()
        advanceUntilIdle()

        assertEquals(Triple("BV1", 4_000L, 100_000L), history.reports.last())
        assertEquals(1, engine.releaseCount)
        assertEquals(PlayerState.Released, controller.state.value)

        engine.becomeReady(100_000L, playWhenReady = true)
        advanceUntilIdle()
        assertEquals(PlayerState.Released, controller.state.value)
    }

    @Test
    fun `seek clamps speed and volume delegate to engine`() = runTest {
        val engine = FakePlayerEngine()
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(PlayableMedia.Progressive("https://v", null), 100_000L)))
        val history = FakeHistory()
        val controller = newController(engine, resolver, history, clock = { 0L })

        controller.load("BV1", 1L, startPositionMs = 0L)
        advanceUntilIdle()
        engine.becomeReady(100_000L, playWhenReady = true)
        advanceUntilIdle()

        controller.seekTo(120_000L)
        assertEquals(100_000L, engine.currentPosition)
        controller.seekTo(-50L)
        assertEquals(0L, engine.currentPosition)

        controller.setSpeed(2f)
        assertEquals(2f, engine.speed)
        controller.setSpeed(0f)
        controller.setSpeed(Float.NaN)
        assertEquals(2f, engine.speed)

        controller.setVolume(1.5f)
        assertEquals(1f, engine.volume)
        controller.setVolume(-0.5f)
        assertEquals(0f, engine.volume)
    }

    @Test
    fun `queue source and cdn selector are exposed to callers`() = runTest {
        val engine = FakePlayerEngine()
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(PlayableMedia.Progressive("https://v", null), 30_000L)))
        val history = FakeHistory()
        val queue = FakeQueue()
        val item = PlaybackQueueItem("BV1", 1L)
        val next = PlaybackQueueItem("BV2", 2L)
        queue.items = listOf(item, next)
        queue.next = next
        val controller = newController(engine, resolver, history, clock = { 0L }, queue = queue)

        controller.load(item)
        advanceUntilIdle()

        assertEquals(next, controller.nextInQueue())
        assertEquals(listOf(item, next), controller.currentQueue())

        val candidates = listOf(
            CdnCandidate("https://b.example.com/v", "b.example.com", CdnOrigin.Backup, 1),
            CdnCandidate("https://a.example.com/v", "a.example.com", CdnOrigin.Primary, 0),
        )
        val ordered = controller.orderCdnCandidates(
            candidates,
            emptyList(),
            CdnSelectionContext(enabled = false, network = NetworkClass.Wifi, nowMs = 0L),
        )
        assertEquals(listOf("a.example.com", "b.example.com"), ordered.map { it.host })
    }

    @Test
    fun `initial state is idle and playing state mirrors engine`() = runTest {
        val engine = FakePlayerEngine()
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(PlayableMedia.Progressive("https://v", null), 30_000L)))
        val controller = newController(engine, resolver, FakeHistory(), clock = { 0L })

        advanceUntilIdle()
        assertEquals(PlayerState.Idle, controller.state.value)
        assertFalse(controller.isPlaying.value)

        controller.load("BV1", 1L, playWhenReady = false)
        advanceUntilIdle()
        engine.becomeReady(30_000L, playWhenReady = false)
        advanceUntilIdle()
        assertEquals(PlayerState.Ready(30_000L, false, false, false, 1f), controller.state.value)

        controller.play()
        advanceUntilIdle()
        assertTrue(controller.isPlaying.value)
        assertTrue((controller.state.value as PlayerState.Ready).isPlaying)
    }

    @Test
    fun `adoptExisting reuses an active session without resolving or loading`() = runTest {
        val engine = FakePlayerEngine()
        engine.becomeReady(100_000L, playWhenReady = true)
        engine.emitPosition(42_000L)
        val resolver = FakeResolver(AppResult.Success(ResolvedPlayback(PlayableMedia.Unavailable(AppError.Timeout))))
        val history = FakeHistory()
        val controller = newController(engine, resolver, history, clock = { 0L })
        val item = PlaybackQueueItem("BV1adopt", 7L, 80, "重连条目")

        controller.adoptExisting(item)
        advanceUntilIdle()

        assertEquals(item, controller.currentItem.value)
        assertEquals(PlayerState.Ready(100_000L, true, true, false, 1f), controller.state.value)
        assertTrue(controller.isPlaying.value)
        assertEquals(0, resolver.calls)
        assertEquals(0, engine.loadCount)

        controller.pause()
        advanceUntilIdle()

        assertEquals(0, engine.loadCount)
        assertTrue(history.reports.any { it.first == "BV1adopt" && it.second == 42_000L })
        controller.release()
    }

    private fun TestScope.newController(
        engine: PlayerEngine,
        resolver: PlaybackMediaResolver,
        history: PlaybackHistoryStore,
        clock: () -> Long,
        config: PlaybackControllerConfig = PlaybackControllerConfig(
            progressHeartbeatMs = 15_000L,
            progressMaxRetries = 2,
            progressRetryDelayMs = 0L,
        ),
        queue: PlaybackQueueSource = FakeQueue(),
        selector: CdnCandidateSelector = DefaultCdnCandidateSelector(),
    ): PlaybackController {
        val controllerScope = CoroutineScope(
            SupervisorJob(backgroundScope.coroutineContext[Job]) + StandardTestDispatcher(testScheduler),
        )
        return PlaybackController(
            engine = engine,
            resolver = resolver,
            history = history,
            queue = queue,
            cdnSelector = selector,
            scope = controllerScope,
            clock = clock,
            config = config,
        )
    }

    private class FakeResolver(
        var result: AppResult<ResolvedPlayback>,
    ) : PlaybackMediaResolver {
        var calls = 0
        val requests = mutableListOf<PlaybackRequest>()

        override suspend fun resolve(request: PlaybackRequest): AppResult<ResolvedPlayback> {
            calls++
            requests += request
            return result
        }
    }

    private class FakeHistory(
        var stored: Long? = null,
        var failuresBeforeSuccess: Int = 0,
    ) : PlaybackHistoryStore {
        var loadCalls = 0
        var attempts = 0
        val reports = mutableListOf<Triple<String, Long, Long>>()

        override suspend fun loadProgress(bvid: String, cid: Long): Long? {
            loadCalls++
            return stored
        }

        override suspend fun reportProgress(bvid: String, cid: Long, positionMs: Long, durationMs: Long) {
            attempts++
            if (failuresBeforeSuccess > 0) {
                failuresBeforeSuccess--
                throw IllegalStateException("report failure")
            }
            reports += Triple(bvid, positionMs, durationMs)
        }
    }

    private class FakeQueue : PlaybackQueueSource {
        var items: List<PlaybackQueueItem> = emptyList()
        var next: PlaybackQueueItem? = null

        override suspend fun loadQueue(bvid: String, cid: Long): List<PlaybackQueueItem> = items

        override suspend fun nextAfter(item: PlaybackQueueItem): PlaybackQueueItem? = next
    }

    private class FakePlayerEngine : PlayerEngine {
        override val isPlaying = MutableStateFlow(false)
        override val state: MutableStateFlow<PlayerState> = MutableStateFlow(PlayerState.Idle)
        override val positionMs: MutableStateFlow<Long> = MutableStateFlow(0L)
        override var durationMs: Long = 0L
        var currentPosition: Long = 0L
            private set
        var loadCount: Int = 0
            private set
        var loadedMedia: PlayableMedia? = null
            private set
        var loadedStart: Long = 0L
            private set
        var loadedPlayWhenReady: Boolean = false
            private set
        var speed: Float = 1f
            private set
        var volume: Float = 1f
            private set
        var releaseCount: Int = 0
            private set

        override fun currentPositionMs(): Long = currentPosition

        override fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) {
            loadCount++
            loadedMedia = media
            loadedStart = startPositionMs
            loadedPlayWhenReady = playWhenReady
            currentPosition = startPositionMs
            positionMs.value = startPositionMs
            state.value = PlayerState.Preparing
        }

        override fun play() {
            isPlaying.value = true
            val ready = state.value as? PlayerState.Ready
            if (ready != null) {
                state.value = ready.copy(playWhenReady = true, isPlaying = true)
            }
        }

        override fun pause() {
            isPlaying.value = false
            val ready = state.value as? PlayerState.Ready
            if (ready != null) {
                state.value = ready.copy(playWhenReady = false, isPlaying = false)
            }
        }

        override fun seekTo(positionMs: Long) {
            currentPosition = positionMs
            this.positionMs.value = positionMs
        }

        override fun setSpeed(speed: Float) {
            this.speed = speed
        }

        override fun setVolume(volume: Float) {
            this.volume = volume
        }

        override fun release() {
            releaseCount++
            isPlaying.value = false
            state.value = PlayerState.Released
        }

        fun becomeReady(durationMs: Long, playWhenReady: Boolean) {
            this.durationMs = durationMs
            isPlaying.value = playWhenReady
            state.value = PlayerState.Ready(
                durationMs = durationMs,
                playWhenReady = playWhenReady,
                isPlaying = playWhenReady,
                isBuffering = false,
                speed = speed,
            )
        }

        fun emitPosition(positionMs: Long) {
            currentPosition = positionMs
            this.positionMs.value = positionMs
        }

        fun fail(error: AppError) {
            state.value = PlayerState.Error(error)
        }
    }
}
