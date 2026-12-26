package app.bilume.feature.video

import androidx.lifecycle.ViewModel
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.common.PagingState
import app.bilume.core.data.action.ActionState
import app.bilume.core.data.comment.CommentInteraction
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.ui.UiNextAction
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.DanmakuPreferences
import app.bilume.core.datastore.DanmakuType
import app.bilume.core.datastore.PlaybackPreferences
import app.bilume.core.datastore.SkipCategory
import app.bilume.core.datastore.SubtitlePreferences
import app.bilume.core.datastore.TimelinePreferences
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.navigation.VideoRoute
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackSessionSnapshot
import app.bilume.core.player.PlayerState
import app.bilume.core.player.ResolvedPlayback
import app.bilume.core.player.SubtitleTrack
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.player.TimelineMarkSource
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.Reply
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoSummary
import app.bilume.core.model.WatchLaterItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VideoViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private val route = VideoRoute("BV1test00001", page = 1)

    private fun createViewModel(
        h: VideoTestHarness,
        route: VideoRoute = this.route,
        positionDispatcher: TestDispatcher = mainRule.dispatcher,
        watchLaterWriter: WatchLaterWriter? = null,
    ): VideoViewModel = VideoViewModel(route, h.dependencies, positionDispatcher, watchLaterWriter = watchLaterWriter)

    private class RecordingWatchLaterWriter(
        var result: AppResult<Unit> = AppResult.Success(Unit),
    ) : WatchLaterWriter {
        val items = mutableListOf<WatchLaterItem>()

        override suspend fun add(item: WatchLaterItem): AppResult<Unit> {
            items += item
            return result
        }
    }

    private fun releaseViewModel(vm: VideoViewModel) {
        val method = ViewModel::class.java.getDeclaredMethod("onCleared")
        method.isAccessible = true
        method.invoke(vm)
    }

    private fun settlePosition(mainDispatcher: TestDispatcher, positionDispatcher: TestDispatcher) {
        repeat(4) {
            mainDispatcher.scheduler.advanceUntilIdle()
            positionDispatcher.scheduler.advanceUntilIdle()
        }
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    private fun sponsorMark(startMs: Long = 270_000L, endMs: Long = 290_000L) = TimelineMark(
        startMs = startMs,
        endMs = endMs,
        kind = TimelineMarkKind.Sponsor,
        label = "赞助",
        source = TimelineMarkSource.SponsorBlock,
    )

    private fun autoSkipHarness(mark: TimelineMark): VideoTestHarness {
        val harness = VideoTestHarness(
            settings = FakeSettingsRepository(
                AppPreferences(timeline = TimelinePreferences(autoSkipCategories = setOf(SkipCategory.Sponsor))),
            ),
        )
        harness.resolver.handler = {
            AppResult.Success(
                ResolvedPlayback(
                    media = PlayableMedia.Progressive("https://example.invalid/v.mp4", audioUrl = null),
                    durationMs = 600_000L,
                    timelineMarks = listOf(mark),
                ),
            )
        }
        return harness
    }

    @Test
    fun `detail load resolves route page and starts playback with danmaku and comments`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h, VideoRoute("BV1test00001", cid = 1002L, page = 2))
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("BV1test00001", state.bvid)
        assertNotNull(state.detail)
        assertEquals(1002L, state.selectedCid)
        assertEquals(2, state.selectedPage)
        assertFalse(state.detailLoading)

        assertEquals(1, h.engine.loaded.size)
        assertTrue(h.engine.loaded[0].media is PlayableMedia.Progressive)
        assertEquals(0L, h.engine.loaded[0].startPositionMs)
        assertTrue(h.engine.loaded[0].playWhenReady)
        assertEquals(1002L, h.resolver.requests.single().cid)
        assertEquals(VideoQuality.Auto.qn, h.resolver.requests.single().qn)

        assertTrue(h.danmaku.prefetchCalls.isNotEmpty())
        assertEquals(1002L, h.danmaku.prefetchCalls.first().cid)

        assertEquals(1, h.comments.pagers.size)
        assertEquals(100L, h.comments.pagers.single().first)
        assertEquals(VideoCommentSort.Hot, h.comments.pagers.single().second)
        assertEquals(1, vm.commentSheet.value.items.size)
        assertFalse(vm.commentSheet.value.visible)
        val pager = h.comments.pagers.single().third
        assertEquals(1, pager.refreshCalls)

        vm.ensureCommentsLoaded()
        vm.ensureCommentsLoaded()
        advanceUntilIdle()
        assertEquals(1, h.comments.pagers.size)
        assertEquals(1, pager.refreshCalls)
        assertFalse(vm.commentSheet.value.visible)
    }

    @Test
    fun `comment preload failure does not block playback`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        h.comments.createPagerFailure = IllegalStateException("comment preload failed")
        val vm = createViewModel(h)
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.detail)
        assertFalse(vm.uiState.value.detailLoading)
        assertEquals(1, h.engine.loaded.size)
        assertTrue(h.comments.pagers.isEmpty())
        assertTrue(vm.commentSheet.value.items.isEmpty())
    }

    @Test
    fun `detail failure exposes error and retryDetail refreshes`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        var fail = true
        h.detailSource.handler = { bvid, _ ->
            if (fail) {
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Success(testDetail(bvid = bvid))
            }
        }
        val vm = createViewModel(h)
        advanceUntilIdle()

        assertNull(vm.uiState.value.detail)
        assertNotNull(vm.uiState.value.detailError)
        assertFalse(vm.uiState.value.detailLoading)
        assertTrue(h.engine.loaded.isEmpty())

        fail = false
        vm.retryDetail()
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.detail)
        assertNull(vm.uiState.value.detailError)
        assertEquals(2, h.detailSource.detailCalls.size)
        assertTrue(h.detailSource.detailCalls[1].second)
        assertEquals(1, h.engine.loaded.size)
    }

    @Test
    fun `refreshRelated updates related without restarting playback`() = runTest(mainRule.dispatcher) {

        val h = VideoTestHarness()
        val next = VideoSummary(bvid = "BV1next00001", aid = 200L, cid = 0L, title = "下一个")
        h.detailSource.handler = { bvid, _ -> AppResult.Success(testDetail(bvid = bvid)) }
        h.detailSource.relatedHandler = { _, force ->
            AppResult.Success(if (force) listOf(next) else emptyList())
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()
        h.engine.emitPosition(42_000L)
        advanceUntilIdle()

        val loadedBefore = h.engine.loaded.toList()
        val pauseCallsBefore = h.engine.pauseCalls
        val seekCallsBefore = h.engine.seekCalls.toList()
        assertTrue(vm.uiState.value.related.isEmpty())
        assertEquals(listOf("BV1test00001" to false), h.detailSource.relatedCalls)

        vm.refreshRelated()
        advanceUntilIdle()

        assertEquals(listOf(next), vm.uiState.value.related)
        assertEquals(1, h.detailSource.detailCalls.size)
        assertEquals(
            listOf("BV1test00001" to false, "BV1test00001" to true),
            h.detailSource.relatedCalls,
        )
        assertEquals(loadedBefore, h.engine.loaded)
        assertEquals(pauseCallsBefore, h.engine.pauseCalls)
        assertEquals(seekCallsBefore, h.engine.seekCalls)
        assertEquals(42_000L, h.engine.currentPositionMs())
        assertEquals(1001L, vm.uiState.value.selectedCid)
        assertEquals(1, vm.uiState.value.selectedPage)
    }

    @Test
    fun `refreshRelated failure emits message and keeps current detail`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val old = VideoSummary(bvid = "BV1old000001", aid = 190L, cid = 0L, title = "旧推荐")
        h.detailSource.handler = { bvid, _ ->
            AppResult.Success(testDetail(bvid = bvid, related = listOf(old)))
        }
        h.detailSource.relatedHandler = { bvid, force ->
            if (force) {
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Success(listOf(old))
            }
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        val events = mutableListOf<VideoEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        h.engine.emitReady()
        advanceUntilIdle()
        val loadedBefore = h.engine.loaded.toList()
        assertEquals(listOf(old), vm.uiState.value.related)

        vm.refreshRelated()
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.detail)
        assertNull(vm.uiState.value.detailError)
        assertEquals(listOf(old), vm.uiState.value.related)
        assertEquals(1, h.detailSource.detailCalls.size)
        assertEquals(
            listOf("BV1test00001" to false, "BV1test00001" to true),
            h.detailSource.relatedCalls,
        )
        assertEquals(loadedBefore, h.engine.loaded)
        assertTrue(events.contains(VideoEvent.Message("刷新失败：网络不可用")))
        collector.cancel()
    }

    @Test
    fun `resolve login required surfaces login error and retries after login`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness(isLoggedIn = kotlinx.coroutines.flow.MutableStateFlow(false))
        h.resolver.handler = {
            AppResult.Failure(AppError.Media(code = -101, kind = MediaErrorKind.LoginRequired))
        }
        val vm = createViewModel(h)
        advanceUntilIdle()

        val errorState = vm.playerState.value
        assertTrue(errorState is PlayerState.Error)
        assertTrue((errorState as PlayerState.Error).error.isLoginRelated())
        assertTrue(h.engine.loaded.isEmpty())

        h.resolver.handler = { request ->
            AppResult.Success(
                ResolvedPlayback(
                    media = PlayableMedia.Progressive("https://example.invalid/${request.cid}.mp4", audioUrl = null),
                    durationMs = 600_000L,
                ),
            )
        }
        h.isLoggedIn.value = true
        advanceUntilIdle()

        assertEquals(1, h.engine.loaded.size)
        assertEquals(2, h.resolver.requests.size)
        assertTrue(vm.uiState.value.isLoggedIn)
    }

    @Test
    fun `resolve failure can be retried manually`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        var fail = true
        h.resolver.handler = { request ->
            if (fail) {
                AppResult.Failure(AppError.Timeout)
            } else {
                AppResult.Success(
                    ResolvedPlayback(
                        media = PlayableMedia.Progressive("https://example.invalid/${request.cid}.mp4", audioUrl = null),
                        durationMs = 600_000L,
                    ),
                )
            }
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        assertTrue(vm.playerState.value is PlayerState.Error)
        assertTrue(h.engine.loaded.isEmpty())

        fail = false
        vm.retry()
        advanceUntilIdle()

        assertEquals(1, h.engine.loaded.size)
        assertEquals(2, h.resolver.requests.size)
        assertEquals(PlayerState.Preparing, vm.playerState.value)
    }

    @Test
    fun `quality selection requires login for high quality and reloads preserving position`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()

        h.isLoggedIn.value = false
        advanceUntilIdle()
        vm.selectQuality(VideoQuality.P4K)
        advanceUntilIdle()
        assertEquals(VideoQuality.Auto, vm.uiState.value.selectedQuality)
        assertEquals(1, h.resolver.requests.size)

        h.isLoggedIn.value = true
        advanceUntilIdle()
        h.engine.emitPosition(30_000L)
        advanceUntilIdle()
        vm.selectQuality(VideoQuality.P720)
        advanceUntilIdle()

        assertEquals(VideoQuality.P720, vm.uiState.value.selectedQuality)
        assertEquals(2, h.resolver.requests.size)
        assertEquals(VideoQuality.P720.qn, h.resolver.requests.last().qn)
        assertEquals(2, h.engine.loaded.size)
        assertEquals(30_000L, h.engine.loaded.last().startPositionMs)
        assertTrue(h.engine.loaded.last().playWhenReady)
    }

    @Test
    fun `codec preference persists and reloads`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()

        vm.setCodecPreference(CodecPreference.Hevc)
        advanceUntilIdle()

        assertEquals(CodecPreference.Hevc, vm.uiState.value.codecPreference)
        assertEquals(CodecPreference.Hevc, h.settings.state.value.playback.codecPreference)
        assertEquals(2, h.engine.loaded.size)
        assertEquals(2, h.resolver.requests.size)
    }

    @Test
    fun `speed and temporary speed update engine`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()

        vm.setSpeed(1.5f)
        assertEquals(1.5f, vm.uiState.value.speed)
        assertEquals(1.5f, h.engine.speedCalls.last())

        vm.beginTemporarySpeed()
        assertTrue(vm.uiState.value.temporarySpeed)
        assertEquals(2f, h.engine.speedCalls.last())

        vm.endTemporarySpeed()
        assertFalse(vm.uiState.value.temporarySpeed)
        assertEquals(1.5f, h.engine.speedCalls.last())
        assertEquals(1.5f, vm.uiState.value.speed)
    }

    @Test
    fun `remember speed applies stored last speed on init only`() = runTest(mainRule.dispatcher) {
        val remembered = VideoTestHarness(
            settings = FakeSettingsRepository(
                AppPreferences(playback = PlaybackPreferences(rememberSpeed = true, lastSpeed = 1.25f)),
            ),
        )
        val vm = createViewModel(remembered)
        advanceUntilIdle()
        assertEquals(1.25f, vm.uiState.value.speed, 0.001f)
        assertEquals(1.25f, remembered.engine.speedCalls.last(), 0.001f)

        val ignored = VideoTestHarness(
            settings = FakeSettingsRepository(
                AppPreferences(playback = PlaybackPreferences(rememberSpeed = false, lastSpeed = 1.25f)),
            ),
        )
        val vm2 = createViewModel(ignored)
        advanceUntilIdle()
        assertEquals(1f, vm2.uiState.value.speed, 0.001f)
        assertEquals(1f, ignored.engine.speedCalls.last(), 0.001f)
    }

    @Test
    fun `setSpeed clamps quantizes and persists only when remember speed enabled`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()

        vm.setSpeed(0.1f)
        assertEquals(0.5f, vm.uiState.value.speed, 0.001f)
        vm.setSpeed(3f)
        assertEquals(2f, vm.uiState.value.speed, 0.001f)
        vm.setSpeed(1.33f)
        assertEquals(1.35f, vm.uiState.value.speed, 0.001f)
        assertEquals(1.35f, h.engine.speedCalls.last(), 0.001f)
        advanceUntilIdle()
        assertEquals(1f, h.settings.state.value.playback.lastSpeed, 0.001f)

        val remembering = VideoTestHarness(
            settings = FakeSettingsRepository(
                AppPreferences(playback = PlaybackPreferences(rememberSpeed = true, lastSpeed = 1f)),
            ),
        )
        val vm2 = createViewModel(remembering)
        advanceUntilIdle()

        vm2.setSpeed(1.33f)
        advanceUntilIdle()
        assertEquals(1.35f, vm2.uiState.value.speed, 0.001f)
        assertEquals(1.35f, remembering.settings.state.value.playback.lastSpeed, 0.001f)

        vm2.beginTemporarySpeed()
        advanceUntilIdle()
        vm2.endTemporarySpeed()
        advanceUntilIdle()
        assertEquals(1.35f, remembering.settings.state.value.playback.lastSpeed, 0.001f)

        vm2.beginTemporarySpeed()
        vm2.setSpeed(0.75f)
        advanceUntilIdle()
        assertEquals(2f, remembering.engine.speedCalls.last(), 0.001f)
        assertEquals(1.35f, remembering.settings.state.value.playback.lastSpeed, 0.001f)
        vm2.endTemporarySpeed()
        advanceUntilIdle()
        assertEquals(0.75f, remembering.engine.speedCalls.last(), 0.001f)
    }

    @Test
    fun `quality switch failure rolls back selection and reports message`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()

        h.resolver.handler = { request ->
            if (request.qn == VideoQuality.P720.qn) {
                AppResult.Failure(AppError.Timeout)
            } else {
                AppResult.Success(
                    ResolvedPlayback(
                        media = PlayableMedia.Progressive("https://example.invalid/${request.cid}.mp4", audioUrl = null),
                        durationMs = 600_000L,
                    ),
                )
            }
        }
        val events = mutableListOf<VideoEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        vm.selectQuality(VideoQuality.P720)
        advanceUntilIdle()

        assertEquals(VideoQuality.Auto, vm.uiState.value.selectedQuality)
        assertTrue(vm.playerState.value is PlayerState.Error)
        assertTrue(events.contains(VideoEvent.Message("切换播放源失败，已恢复原选择")))
        assertEquals(1, h.engine.loaded.size)

        h.resolver.handler = { request ->
            AppResult.Success(
                ResolvedPlayback(
                    media = PlayableMedia.Progressive("https://example.invalid/${request.cid}.mp4", audioUrl = null),
                    durationMs = 600_000L,
                ),
            )
        }
        vm.retry()
        advanceUntilIdle()
        assertEquals(VideoQuality.Auto.qn, h.resolver.requests.last().qn)
        assertEquals(2, h.engine.loaded.size)
        collector.cancel()
    }

    @Test
    fun `page switch failure rolls back page selection`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()
        val page2 = testDetail().pages[1]

        h.resolver.handler = { request ->
            if (request.cid == page2.cid) {
                AppResult.Failure(AppError.NetworkUnavailable)
            } else {
                AppResult.Success(
                    ResolvedPlayback(
                        media = PlayableMedia.Progressive("https://example.invalid/${request.cid}.mp4", audioUrl = null),
                        durationMs = 600_000L,
                    ),
                )
            }
        }
        val events = mutableListOf<VideoEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        vm.selectPage(page2)
        advanceUntilIdle()

        assertEquals(1001L, vm.uiState.value.selectedCid)
        assertEquals(1, vm.uiState.value.selectedPage)
        assertTrue(vm.playerState.value is PlayerState.Error)
        assertTrue(events.contains(VideoEvent.Message("切换播放源失败，已恢复原选择")))
        collector.cancel()
    }

    @Test
    fun `switching page resets first frame token and ignores stale ready until new item emits`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady(videoWidth = 1920, videoHeight = 1080)
        advanceUntilIdle()
        assertTrue(isFirstFrameSeen(vm.uiState.value.playbackToken, vm.uiState.value.firstFrameReadyToken))
        val firstToken = vm.uiState.value.playbackToken

        val page2 = testDetail().pages[1]
        vm.selectPage(page2)
        // selectPage 同帧切换 cid/token：旧 Ready 不能为新项确认首帧。
        assertEquals(page2.cid, vm.uiState.value.selectedCid)
        assertTrue(vm.uiState.value.playbackToken > firstToken)
        assertFalse(isFirstFrameSeen(vm.uiState.value.playbackToken, vm.uiState.value.firstFrameReadyToken))

        advanceUntilIdle()
        assertEquals(PlayerState.Preparing, vm.playerState.value)
        assertFalse(isFirstFrameSeen(vm.uiState.value.playbackToken, vm.uiState.value.firstFrameReadyToken))

        h.engine.emitReady(videoWidth = 1920, videoHeight = 1080)
        advanceUntilIdle()
        assertTrue(isFirstFrameSeen(vm.uiState.value.playbackToken, vm.uiState.value.firstFrameReadyToken))
    }

    @Test
    fun `resume restores stored progress except short or near end`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        h.history.storedProgress = 120_000L
        createViewModel(h)
        advanceUntilIdle()
        assertEquals(120_000L, h.engine.loaded.single().startPositionMs)

        val nearEnd = VideoTestHarness()
        nearEnd.history.storedProgress = 590_000L
        createViewModel(nearEnd)
        advanceUntilIdle()
        assertEquals(0L, nearEnd.engine.loaded.single().startPositionMs)

        val tooShort = VideoTestHarness()
        tooShort.history.storedProgress = 3_000L
        createViewModel(tooShort)
        advanceUntilIdle()
        assertEquals(0L, tooShort.engine.loaded.single().startPositionMs)
    }

    @Test
    fun `progress heartbeat throttles and pause flushes`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()

        h.nowMs = 16_000L
        h.engine.emitPosition(16_000L)
        advanceUntilIdle()
        assertEquals(1, h.history.reports.size)
        assertEquals(16_000L, h.history.reports.last().positionMs)

        h.nowMs = 20_000L
        h.engine.emitPosition(20_000L)
        advanceUntilIdle()
        assertEquals(1, h.history.reports.size)

        h.nowMs = 21_000L
        vm.onLeave()
        advanceUntilIdle()
        assertEquals(2, h.history.reports.size)
        assertEquals(20_000L, h.history.reports.last().positionMs)
        assertEquals(1001L, h.history.reports.last().cid)
    }

    @Test
    fun `onLeave releases engine and onEnter restores position without autoplay`() =
        runTest(mainRule.dispatcher) {
            val first = FakePlayerEngine()
            val engines = mutableListOf(first)
            var created = 0
            val factory = VideoPlayerFactory {
                if (created++ == 0) first else FakePlayerEngine().also { engines += it }
            }
            val h = VideoTestHarness(engine = first, playerFactoryOverride = factory)
            val vm = createViewModel(h)
            advanceUntilIdle()
            first.emitReady()
            first.emitPosition(42_000L)
            advanceUntilIdle()
            val loadsBefore = first.loaded.size

            vm.onLeave()
            advanceUntilIdle()

            assertEquals(1, first.releaseCalls)
            assertTrue(vm.playerState.value is PlayerState.Released)
            assertEquals(42_000L, vm.positionMs.value)
            assertEquals(loadsBefore, first.loaded.size)

            vm.play()
            advanceUntilIdle()
            assertFalse(vm.playerState.value.isPlayingState())

            vm.onEnter()
            advanceUntilIdle()

            assertEquals(2, engines.size)
            val second = engines[1]
            assertEquals(1, second.loaded.size)
            assertEquals(42_000L, second.loaded.single().startPositionMs)
            assertFalse(second.loaded.single().playWhenReady)
            assertFalse(vm.playerState.value.isPlayingState())
            assertEquals(42_000L, vm.positionMs.value)

            second.emitReady(durationMs = 600_000L, playWhenReady = false, isPlaying = false)
            advanceUntilIdle()
            val loadsAfterEnter = second.loaded.size
            vm.play()
            advanceUntilIdle()
            assertTrue(vm.playerState.value.isPlayingState())
            assertEquals(loadsAfterEnter, second.loaded.size)
        }

    @Test
    fun `playback metadata is published and returning to an active session adopts it`() =
        runTest(mainRule.dispatcher) {
            val engine = FakePlayerEngine()
            val h = VideoTestHarness(engine = engine)
            val detailHandler: suspend (String, Boolean) -> AppResult<VideoDetail> = { bvid, _ ->
                AppResult.Success(testDetail(bvid = bvid).copy(coverUrl = "https://i0.hdslb.com/cover.jpg"))
            }
            h.detailSource.handler = detailHandler
            val first = createViewModel(h)
            advanceUntilIdle()
            engine.emitReady(durationMs = 600_000L)
            engine.emitPosition(30_000L)
            advanceUntilIdle()

            val metadata = engine.metadataUpdates.last()
            assertEquals("video:BV1test00001:1001", metadata.contentKey)
            assertEquals("测试视频", metadata.title)
            assertEquals("测试UP · P1 第一集", metadata.subtitle)
            assertEquals("https://i0.hdslb.com/cover.jpg", metadata.artworkUri)
            assertEquals(1, engine.loaded.size)

            engine.preserveStateOnRelease = true
            engine.sessionSnapshotState.value = PlaybackSessionSnapshot(
                hasMedia = true,
                contentKey = metadata.contentKey,
                title = metadata.title,
                subtitle = metadata.subtitle,
                artworkUri = metadata.artworkUri,
                positionMs = 30_000L,
                durationMs = 600_000L,
                state = engine.state.value,
                speed = 1f,
                playWhenReady = true,
            )
            releaseViewModel(first)

            val secondHarness = VideoTestHarness(engine = engine)
            secondHarness.detailSource.handler = detailHandler
            val second = createViewModel(secondHarness)
            advanceUntilIdle()

            assertEquals(1, engine.loaded.size)
            assertEquals(1, engine.adoptCalls)
            assertTrue(second.playerState.value is PlayerState.Ready)
            assertEquals(30_000L, second.positionMs.value)
        }

    @Test
    fun `ended auto next loads related video when enabled`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val related = VideoSummary(bvid = "BV1next00001", aid = 200L, cid = 0L, title = "下一个")
        h.detailSource.handler = { bvid, _ -> AppResult.Success(testDetail(bvid = bvid)) }
        h.detailSource.relatedHandler = { bvid, _ ->
            AppResult.Success(if (bvid == "BV1test00001") listOf(related) else emptyList())
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()
        assertEquals(listOf(related), vm.uiState.value.related)

        h.engine.emitEnded()
        advanceUntilIdle()

        assertEquals(2, h.detailSource.detailCalls.size)
        assertEquals("BV1next00001", h.detailSource.detailCalls[1].first)
        assertEquals(2, h.engine.loaded.size)
        assertEquals("BV1next00001", h.resolver.requests.last().bvid)
    }

    @Test
    fun `ended does not auto next when disabled`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness(
            settings = FakeSettingsRepository(AppPreferences(playback = PlaybackPreferences(autoNext = false))),
        )
        val related = VideoSummary(bvid = "BV1next00001", aid = 200L, cid = 0L, title = "下一个")
        h.detailSource.handler = { bvid, _ -> AppResult.Success(testDetail(bvid = bvid)) }
        h.detailSource.relatedHandler = { _, _ -> AppResult.Success(listOf(related)) }
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()
        assertEquals(listOf(related), vm.uiState.value.related)

        h.engine.emitEnded()
        advanceUntilIdle()

        assertEquals(1, h.detailSource.detailCalls.size)
        assertEquals(1, h.engine.loaded.size)
    }

    @Test
    fun `danmaku preferences map to config and toggle persists`() = runTest(mainRule.dispatcher) {
        val prefs = DanmakuPreferences(
            enabled = true,
            opacity = 0.6f,
            fontScale = 1.2f,
            speed = 1.25f,
            areaFraction = 0.5f,
            blockedTypes = setOf(DanmakuType.Scroll, DanmakuType.Bas),
            blockedKeywords = listOf("剧透"),
            blockedRegex = listOf("^广告"),
            blockedColors = setOf(0xFF0000),
            minWeight = 3,
            shadow = false,
        )
        val h = VideoTestHarness(settings = FakeSettingsRepository(AppPreferences(danmaku = prefs)))
        val vm = createViewModel(h)
        advanceUntilIdle()

        val config = vm.danmakuConfig.value
        assertEquals(0.6f, config.opacity, 0.001f)
        assertEquals(1.2f, config.fontScale, 0.001f)
        assertEquals(1.25f, config.speed, 0.001f)
        assertEquals(0.5f, config.areaFraction, 0.001f)
        assertEquals(setOf(DanmakuMode.Scroll, DanmakuMode.Bas), config.blockedModes)
        assertEquals(listOf("剧透"), config.blockedKeywords)
        assertEquals(listOf("^广告"), config.blockedRegex)
        assertEquals(3, config.minWeight)
        assertFalse(config.shadow)

        vm.setDanmakuEnabled(false)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.danmakuEnabled)
        assertFalse(vm.danmakuConfig.value.enabled)
        assertFalse(h.settings.state.value.danmaku.enabled)

        vm.updateDanmaku { it.copy(opacity = 0.4f) }
        advanceUntilIdle()
        assertEquals(0.4f, vm.danmakuConfig.value.opacity, 0.001f)
        assertEquals(0.4f, h.settings.state.value.danmaku.opacity, 0.001f)
    }

    @Test
    fun `danmaku cache populates current segment`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()

        h.danmaku.emitCache(
            mapOf(0 to listOf(Danmaku(id = 1L, progressMs = 1_000, mode = DanmakuMode.Scroll, content = "hi"))),
        )
        advanceUntilIdle()

        val items = vm.danmakuSegments.value[0].orEmpty()
        assertEquals(1, items.size)
        assertEquals(1L, items[0].id)
        assertEquals(1_000, items[0].progressMs)
    }

    @Test
    fun `related videos are deduplicated by bvid on load and refresh`() = runTest(mainRule.dispatcher) {
        val first = VideoSummary(bvid = "BV1dup000001", aid = 201L, cid = 0L, title = "第一个")
        val second = VideoSummary(bvid = "BV1dup000002", aid = 202L, cid = 0L, title = "第二个")
        val self = VideoSummary(bvid = "BV1test00001", aid = 100L, cid = 1001L, title = "当前")
        val blank = VideoSummary(bvid = "  ", aid = 203L, cid = 0L, title = "空")
        val h = VideoTestHarness()
        h.detailSource.handler = { bvid, _ -> AppResult.Success(testDetail(bvid = bvid)) }
        h.detailSource.relatedHandler = { _, force ->
            if (force) {
                AppResult.Success(listOf(second, first, second))
            } else {
                AppResult.Success(listOf(first, first, self, blank, second, first))
            }
        }
        val vm = createViewModel(h)
        advanceUntilIdle()

        assertEquals(listOf("BV1dup000001", "BV1dup000002"), vm.uiState.value.related.map { it.bvid })
        assertEquals(1, h.detailSource.detailCalls.size)
        assertEquals(listOf("BV1test00001" to false), h.detailSource.relatedCalls)

        vm.refreshRelated()
        advanceUntilIdle()
        assertEquals(listOf("BV1dup000002", "BV1dup000001"), vm.uiState.value.related.map { it.bvid })
        assertEquals(1, h.detailSource.detailCalls.size)
        assertEquals(
            listOf("BV1test00001" to false, "BV1test00001" to true),
            h.detailSource.relatedCalls,
        )
    }

    @Test
    fun `related starts loading before detail settles into empty`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val relatedStarted = CompletableDeferred<Unit>()
        val relatedGate = CompletableDeferred<AppResult<List<VideoSummary>>>()
        h.detailSource.handler = { bvid, _ -> AppResult.Success(testDetail(bvid = bvid)) }
        h.detailSource.relatedHandler = { _, _ ->
            relatedStarted.complete(Unit)
            relatedGate.await()
        }
        val vm = createViewModel(h)
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.detail)
        assertTrue(relatedStarted.isCompleted)
        assertTrue(vm.uiState.value.relatedLoading)
        assertTrue(vm.uiState.value.related.isEmpty())
        assertNull(vm.uiState.value.relatedError)

        relatedGate.complete(AppResult.Success(emptyList()))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.relatedLoading)
        assertTrue(vm.uiState.value.related.isEmpty())
        assertNull(vm.uiState.value.relatedError)
        assertEquals(1, h.engine.loaded.size)
    }

    @Test
    fun `related loading resolves into list without reloading playback`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val later = VideoSummary(bvid = "BV1later0001", aid = 300L, cid = 0L, title = "稍后返回")
        val relatedGate = CompletableDeferred<AppResult<List<VideoSummary>>>()
        h.detailSource.handler = { bvid, _ -> AppResult.Success(testDetail(bvid = bvid)) }
        h.detailSource.relatedHandler = { _, _ -> relatedGate.await() }
        val vm = createViewModel(h)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.relatedLoading)
        assertTrue(vm.uiState.value.related.isEmpty())
        val loadedBefore = h.engine.loaded.toList()

        relatedGate.complete(AppResult.Success(listOf(later)))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.relatedLoading)
        assertEquals(listOf(later), vm.uiState.value.related)
        assertNull(vm.uiState.value.relatedError)
        assertEquals(loadedBefore, h.engine.loaded)
        assertEquals(1001L, vm.uiState.value.selectedCid)
        assertEquals(1, vm.uiState.value.selectedPage)
    }

    @Test
    fun `related loads asynchronously after detail and does not block playback`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val later = VideoSummary(bvid = "BV1later0001", aid = 300L, cid = 0L, title = "稍后返回")
        val relatedStarted = CompletableDeferred<Unit>()
        val relatedGate = CompletableDeferred<AppResult<List<VideoSummary>>>()
        h.detailSource.handler = { bvid, _ -> AppResult.Success(testDetail(bvid = bvid)) }
        h.detailSource.relatedHandler = { _, _ ->
            relatedStarted.complete(Unit)
            relatedGate.await()
        }
        val vm = createViewModel(h)
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.detail)
        assertEquals(1, h.engine.loaded.size)
        assertTrue(relatedStarted.isCompleted)
        assertTrue(vm.uiState.value.related.isEmpty())
        assertEquals(listOf("BV1test00001" to false), h.detailSource.relatedCalls)

        relatedGate.complete(AppResult.Success(listOf(later)))
        advanceUntilIdle()

        assertEquals(listOf(later), vm.uiState.value.related)
        assertEquals(1, h.detailSource.detailCalls.size)
        assertEquals(1, h.engine.loaded.size)
    }

    @Test
    fun `related failure is silent and keeps initial related list`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val old = VideoSummary(bvid = "BV1old000001", aid = 190L, cid = 0L, title = "旧推荐")
        h.detailSource.handler = { bvid, _ ->
            AppResult.Success(testDetail(bvid = bvid, related = listOf(old)))
        }
        h.detailSource.relatedHandler = { _, _ ->
            AppResult.Failure(AppError.NetworkUnavailable)
        }
        val vm = createViewModel(h)
        val events = mutableListOf<VideoEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.detail)
        assertNull(vm.uiState.value.detailError)
        assertFalse(vm.uiState.value.relatedLoading)
        assertEquals(listOf(old), vm.uiState.value.related)
        assertEquals("网络不可用", vm.uiState.value.relatedError?.title)
        assertEquals(1, h.engine.loaded.size)
        assertEquals(listOf("BV1test00001" to false), h.detailSource.relatedCalls)
        assertTrue(events.none { it is VideoEvent.Message })
        collector.cancel()
    }

    @Test
    fun `initial related failure keeps retryable error until retry succeeds`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val next = VideoSummary(bvid = "BV1next00001", aid = 200L, cid = 0L, title = "重试返回")
        var fail = true
        h.detailSource.relatedHandler = { _, _ ->
            if (fail) {
                AppResult.Failure(AppError.Timeout)
            } else {
                AppResult.Success(listOf(next))
            }
        }
        val vm = createViewModel(h)
        advanceUntilIdle()

        assertNotNull(vm.uiState.value.detail)
        assertFalse(vm.uiState.value.relatedLoading)
        assertTrue(vm.uiState.value.related.isEmpty())
        val error = vm.uiState.value.relatedError
        assertNotNull(error)
        assertEquals("请求超时", error?.title)
        assertTrue(error?.canRetry == true)
        val loadedBefore = h.engine.loaded.toList()

        fail = false
        vm.refreshRelated()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.relatedLoading)
        assertNull(vm.uiState.value.relatedError)
        assertEquals(listOf(next), vm.uiState.value.related)
        assertEquals(loadedBefore, h.engine.loaded)
    }

    @Test
    fun `refreshRelated keeps list and ignores duplicate calls while refreshing`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val old = VideoSummary(bvid = "BV1old000001", aid = 190L, cid = 0L, title = "旧推荐")
        val next = VideoSummary(bvid = "BV1next00001", aid = 200L, cid = 0L, title = "新推荐")
        val refreshStarted = CompletableDeferred<Unit>()
        val refreshGate = CompletableDeferred<AppResult<List<VideoSummary>>>()
        h.detailSource.handler = { bvid, _ ->
            AppResult.Success(testDetail(bvid = bvid, related = listOf(old)))
        }
        h.detailSource.relatedHandler = { _, force ->
            if (force) {
                refreshStarted.complete(Unit)
                refreshGate.await()
            } else {
                AppResult.Success(listOf(old))
            }
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        assertEquals(listOf(old), vm.uiState.value.related)
        assertFalse(vm.uiState.value.relatedLoading)
        val loadedBefore = h.engine.loaded.toList()

        vm.refreshRelated()
        runCurrent()

        assertTrue(refreshStarted.isCompleted)
        assertTrue(vm.uiState.value.relatedLoading)
        assertEquals(listOf(old), vm.uiState.value.related)
        assertNull(vm.uiState.value.relatedError)

        vm.refreshRelated()
        vm.refreshRelated()
        runCurrent()

        assertEquals(
            listOf("BV1test00001" to false, "BV1test00001" to true),
            h.detailSource.relatedCalls,
        )
        assertEquals(listOf(old), vm.uiState.value.related)
        assertEquals(loadedBefore, h.engine.loaded)

        refreshGate.complete(AppResult.Success(listOf(next)))
        advanceUntilIdle()

        assertFalse(vm.uiState.value.relatedLoading)
        assertNull(vm.uiState.value.relatedError)
        assertEquals(listOf(next), vm.uiState.value.related)
        assertEquals(
            listOf("BV1test00001" to false, "BV1test00001" to true),
            h.detailSource.relatedCalls,
        )
        assertEquals(loadedBefore, h.engine.loaded)
        assertEquals(1001L, vm.uiState.value.selectedCid)
        assertEquals(1, vm.uiState.value.selectedPage)
    }

    @Test
    fun `refreshRelated failure records retryable error and retry succeeds without playback reload`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val old = VideoSummary(bvid = "BV1old000001", aid = 190L, cid = 0L, title = "旧推荐")
        val next = VideoSummary(bvid = "BV1next00001", aid = 200L, cid = 0L, title = "新推荐")
        var failRefresh = true
        h.detailSource.handler = { bvid, _ ->
            AppResult.Success(testDetail(bvid = bvid, related = listOf(old)))
        }
        h.detailSource.relatedHandler = { _, force ->
            when {
                !force -> AppResult.Success(listOf(old))
                failRefresh -> AppResult.Failure(AppError.NetworkUnavailable)
                else -> AppResult.Success(listOf(next))
            }
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        val events = mutableListOf<VideoEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
        val loadedBefore = h.engine.loaded.toList()

        vm.refreshRelated()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.relatedLoading)
        assertEquals(listOf(old), vm.uiState.value.related)
        val error = vm.uiState.value.relatedError
        assertNotNull(error)
        assertEquals("网络不可用", error?.title)
        assertTrue(error?.canRetry == true)
        assertTrue(events.contains(VideoEvent.Message("刷新失败：网络不可用")))
        assertEquals(loadedBefore, h.engine.loaded)

        failRefresh = false
        vm.refreshRelated()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.relatedLoading)
        assertNull(vm.uiState.value.relatedError)
        assertEquals(listOf(next), vm.uiState.value.related)
        assertEquals(
            listOf(
                "BV1test00001" to false,
                "BV1test00001" to true,
                "BV1test00001" to true,
            ),
            h.detailSource.relatedCalls,
        )
        assertEquals(loadedBefore, h.engine.loaded)
        collector.cancel()
    }

    @Test
    fun `detail failure does not request related`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        h.detailSource.handler = { _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        val vm = createViewModel(h)
        advanceUntilIdle()

        assertNull(vm.uiState.value.detail)
        assertNotNull(vm.uiState.value.detailError)
        assertTrue(h.detailSource.relatedCalls.isEmpty())
        assertTrue(h.engine.loaded.isEmpty())
    }

    @Test
    fun `switching video cancels old related request and ignores stale response`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val oldRelated = VideoSummary(bvid = "BV1old000001", aid = 190L, cid = 0L, title = "旧视频推荐")
        val newRelated = VideoSummary(bvid = "BV1new000001", aid = 210L, cid = 0L, title = "新视频推荐")
        var oldCancelled = false
        h.detailSource.handler = { bvid, _ -> AppResult.Success(testDetail(bvid = bvid)) }
        h.detailSource.relatedHandler = { bvid, _ ->
            if (bvid == "BV1test00001") {
                try {
                    CompletableDeferred<Unit>().await()
                    AppResult.Success(listOf(oldRelated))
                } catch (_: kotlinx.coroutines.CancellationException) {
                    oldCancelled = true
                    AppResult.Success(listOf(oldRelated))
                }
            } else {
                AppResult.Success(listOf(newRelated))
            }
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        assertEquals(listOf("BV1test00001" to false), h.detailSource.relatedCalls)

        vm.openVideo("BV1other0001")
        advanceUntilIdle()

        assertTrue(oldCancelled)
        assertEquals("BV1other0001", vm.uiState.value.bvid)
        assertEquals(listOf(newRelated), vm.uiState.value.related)
        assertEquals(2, h.detailSource.detailCalls.size)
        assertEquals(
            listOf("BV1test00001" to false, "BV1other0001" to false),
            h.detailSource.relatedCalls,
        )
        assertEquals(2, h.engine.loaded.size)
    }

    @Test
    fun `like is optimistic and rolls back on failure`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        assertEquals(10, vm.uiState.value.actionState.likeCount)

        val gate = CompletableDeferred<AppResult<ActionState>>()
        h.actions.toggleLikeHandler = { _, _, _, _ -> gate.await() }
        vm.toggleLike()
        runCurrent()
        assertTrue(vm.uiState.value.actionState.liked)
        assertEquals(11, vm.uiState.value.actionState.likeCount)

        gate.complete(AppResult.Failure(AppError.NetworkUnavailable))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.actionState.liked)
        assertEquals(10, vm.uiState.value.actionState.likeCount)

        h.isLoggedIn.value = false
        advanceUntilIdle()
        vm.toggleLike()
        advanceUntilIdle()
        assertEquals(1, h.actions.calls.size)
    }

    @Test
    fun `coin success keeps like and favorite counts`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        assertEquals(10, vm.uiState.value.actionState.likeCount)
        assertEquals(3, vm.uiState.value.actionState.favoriteCount)
        h.actions.addCoinHandler = { _, _, _, count ->
            AppResult.Success(ActionState(coinCount = count + 1, coined = true))
        }

        vm.addCoin()
        advanceUntilIdle()

        val state = vm.uiState.value.actionState
        assertEquals(3, state.coinCount)
        assertTrue(state.coined)
        assertEquals(10, state.likeCount)
        assertEquals(3, state.favoriteCount)
    }

    @Test
    fun `like then coin uses updated coin baseline and keeps like count`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        var coinBaseline = -1
        h.actions.addCoinHandler = { _, _, _, count ->
            coinBaseline = count
            AppResult.Success(ActionState(coinCount = count + 1, coined = true))
        }
        val vm = createViewModel(h)
        advanceUntilIdle()

        vm.toggleLike()
        advanceUntilIdle()
        assertEquals(11, vm.uiState.value.actionState.likeCount)
        assertEquals(2, vm.uiState.value.actionState.coinCount)

        vm.addCoin()
        advanceUntilIdle()

        assertEquals(2, coinBaseline)
        val state = vm.uiState.value.actionState
        assertTrue(state.liked)
        assertEquals(11, state.likeCount)
        assertEquals(3, state.coinCount)
        assertTrue(state.coined)
        assertEquals(3, state.favoriteCount)
    }

    @Test
    fun `successful video actions do not clobber each other`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        h.actions.toggleLikeHandler = { _, _, liked, count ->
            AppResult.Success(
                ActionState(
                    liked = !liked,
                    likeCount = (count + if (liked) -1 else 1).coerceAtLeast(0),
                ),
            )
        }
        h.actions.toggleFavoriteHandler = { _, _, favorited, count ->
            AppResult.Success(
                ActionState(
                    favorited = !favorited,
                    favoriteCount = (count + if (favorited) -1 else 1).coerceAtLeast(0),
                ),
            )
        }
        h.actions.addCoinHandler = { _, _, _, count ->
            AppResult.Success(ActionState(coinCount = count + 1, coined = true))
        }
        val vm = createViewModel(h)
        advanceUntilIdle()

        vm.toggleLike()
        advanceUntilIdle()
        vm.addCoin()
        advanceUntilIdle()
        vm.toggleFavorite()
        advanceUntilIdle()

        val afterAll = vm.uiState.value.actionState
        assertTrue(afterAll.liked)
        assertEquals(11, afterAll.likeCount)
        assertTrue(afterAll.coined)
        assertEquals(3, afterAll.coinCount)
        assertTrue(afterAll.favorited)
        assertEquals(4, afterAll.favoriteCount)

        vm.toggleLike()
        advanceUntilIdle()

        val unliked = vm.uiState.value.actionState
        assertFalse(unliked.liked)
        assertEquals(10, unliked.likeCount)
        assertTrue(unliked.coined)
        assertEquals(3, unliked.coinCount)
        assertTrue(unliked.favorited)
        assertEquals(4, unliked.favoriteCount)
    }

    @Test
    fun `comment like is optimistic and rolls back on failure`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        vm.ensureCommentsLoaded()
        advanceUntilIdle()
        val comment = vm.commentSheet.value.items.single()
        assertEquals(7, comment.likeCount)

        val gate = CompletableDeferred<AppResult<CommentInteraction>>()
        h.comments.toggleLikeHandler = { _, _, _, _, _ -> gate.await() }
        vm.toggleCommentLike(comment)
        runCurrent()
        assertTrue(vm.commentSheet.value.items.single().liked)
        assertEquals(8, vm.commentSheet.value.items.single().likeCount)

        gate.complete(AppResult.Failure(AppError.NetworkUnavailable))
        advanceUntilIdle()
        assertFalse(vm.commentSheet.value.items.single().liked)
        assertEquals(7, vm.commentSheet.value.items.single().likeCount)

        h.comments.toggleLikeHandler = { _, _, liked, count, _ ->
            AppResult.Success(CommentInteraction(liked = !liked, likeCount = count + 1))
        }
        vm.toggleCommentLike(vm.commentSheet.value.items.single())
        advanceUntilIdle()
        assertTrue(vm.commentSheet.value.items.single().liked)
        assertEquals(8, vm.commentSheet.value.items.single().likeCount)
    }

    @Test
    fun `comment like passes current disliked on cold cache`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        h.comments.pageState = { _, _ ->
            PagingState(
                items = listOf(testComment().copy(disliked = true)),
                initialized = true,
                end = true,
            )
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        vm.ensureCommentsLoaded()
        advanceUntilIdle()
        val comment = vm.commentSheet.value.items.single()
        assertTrue(comment.disliked)

        h.comments.toggleLikeHandler = { _, _, liked, count, _ ->
            AppResult.Success(
                CommentInteraction(liked = !liked, likeCount = count + 1, disliked = false),
            )
        }
        vm.toggleCommentLike(comment)
        advanceUntilIdle()

        assertEquals(listOf(true), h.comments.likeDislikedCalls)
        val updated = vm.commentSheet.value.items.single()
        assertTrue(updated.liked)
        assertFalse(updated.disliked)
        assertEquals(8, updated.likeCount)
    }

    @Test
    fun `comment send keeps draft on failure clears on success and gates login`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()

        vm.openComments()
        advanceUntilIdle()
        assertTrue(vm.commentSheet.value.visible)
        assertEquals(1, vm.commentSheet.value.items.size)

        vm.setCommentSort(VideoCommentSort.Latest)
        advanceUntilIdle()
        assertEquals(2, h.comments.pagers.size)
        assertEquals(VideoCommentSort.Latest, h.comments.pagers.last().second)

        h.comments.sendHandler = { _, _, _, _ -> AppResult.Failure(AppError.NetworkUnavailable) }
        vm.setCommentDraft("我的评论")
        vm.sendComment()
        advanceUntilIdle()
        assertEquals("我的评论", vm.commentSheet.value.draft)
        assertNotNull(vm.commentSheet.value.sendError)
        assertFalse(vm.commentSheet.value.sending)
        assertEquals(listOf(501L), vm.commentSheet.value.items.map { it.rpid })

        h.comments.sendHandler = { _, content, _, _ -> AppResult.Success(testComment(rpid = 999L, content = content)) }
        vm.sendComment()
        advanceUntilIdle()
        assertEquals("", vm.commentSheet.value.draft)
        assertNull(vm.commentSheet.value.sendError)
        assertNull(vm.commentSheet.value.replyTarget)
        assertEquals(999L, vm.commentSheet.value.items.first().rpid)
        assertEquals("我的评论", vm.commentSheet.value.items.first().content)

        h.isLoggedIn.value = false
        advanceUntilIdle()
        vm.setCommentDraft("需要登录")
        vm.sendComment()
        advanceUntilIdle()
        assertEquals(UiNextAction.Login, vm.commentSheet.value.sendError?.nextAction)
    }

    @Test
    fun `comment send inserts returned comment immediately and dedupes when pager catches up`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        vm.openComments()
        advanceUntilIdle()
        val pager = h.comments.pagers.single().third
        val refreshBefore = pager.refreshCalls

        h.comments.sendHandler = { _, content, _, _ -> AppResult.Success(testComment(rpid = 777L, content = content)) }
        vm.setCommentDraft("刚发的新评论")
        vm.sendComment()
        advanceUntilIdle()

        val items = vm.commentSheet.value.items
        assertEquals(listOf(777L, 501L), items.map { it.rpid })
        assertEquals("刚发的新评论", items.first().content)
        assertEquals(refreshBefore, pager.refreshCalls)

        pager.emit(
            PagingState(
                items = listOf(testComment(rpid = 888L), testComment(rpid = 777L)),
                initialized = true,
                end = true,
            ),
        )
        advanceUntilIdle()
        val merged = vm.commentSheet.value.items
        assertEquals(listOf(888L, 777L), merged.map { it.rpid })
        assertEquals(1, merged.count { it.rpid == 777L })
    }

    @Test
    fun `page switch cancels previous resolve and keeps single load`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val gate = CompletableDeferred<Unit>()
        h.resolver.handler = { request ->
            if (request.cid == 1001L) gate.await()
            AppResult.Success(
                ResolvedPlayback(
                    media = PlayableMedia.Progressive("https://example.invalid/${request.cid}.mp4", audioUrl = null),
                    durationMs = 600_000L,
                ),
            )
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        assertTrue(h.engine.loaded.isEmpty())
        assertTrue(h.engine.pauseCalls >= 1)

        val page2 = testDetail().pages[1]
        vm.selectPage(page2)
        advanceUntilIdle()
        assertEquals(1, h.engine.loaded.size)
        val media = h.engine.loaded.single().media as PlayableMedia.Progressive
        assertTrue(media.videoUrl.contains("1002"))
        assertEquals(1002L, vm.uiState.value.selectedCid)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, h.engine.loaded.size)
        assertEquals(2, h.resolver.requests.size)
    }

    @Test
    fun `syncRoute switches page within same video`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()

        vm.syncRoute(VideoRoute("BV1test00001", cid = 1002L, page = 2))
        advanceUntilIdle()

        assertEquals(1002L, vm.uiState.value.selectedCid)
        assertEquals(2, vm.uiState.value.selectedPage)
        assertEquals(1002L, h.resolver.requests.last().cid)
    }

    @Test
    fun `position updates switch danmaku segment and prefetch only when key changes`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()
        val initialPrefetches = h.danmaku.prefetchCalls.size

        h.engine.emitPosition(1_000L)
        advanceUntilIdle()
        val afterFirstTick = h.danmaku.prefetchCalls.size
        assertEquals(initialPrefetches + 1, afterFirstTick)
        assertEquals(1001L, h.danmaku.prefetchCalls.last().cid)
        assertEquals(0, vm.currentDanmakuSegment.value)

        h.engine.emitPosition(2_000L)
        advanceUntilIdle()
        assertEquals(afterFirstTick, h.danmaku.prefetchCalls.size)

        h.engine.emitPosition(DanmakuProtocolConfig.SEGMENT_DURATION_MS + 1_000L)
        advanceUntilIdle()

        assertEquals(1, vm.currentDanmakuSegment.value)
        assertEquals(afterFirstTick + 1, h.danmaku.prefetchCalls.size)
    }

    @Test
    fun `timeline marks expose skip button and auto skip only when opted in`() = runTest(mainRule.dispatcher) {
        val sponsor = TimelineMark(
            startMs = 10_000L,
            endMs = 20_000L,
            kind = TimelineMarkKind.Sponsor,
            label = "赞助",
            source = TimelineMarkSource.SponsorBlock,
        )
        val manual = VideoTestHarness()
        manual.resolver.handler = {
            AppResult.Success(
                ResolvedPlayback(
                    media = PlayableMedia.Progressive("https://example.invalid/v.mp4", audioUrl = null),
                    durationMs = 600_000L,
                    timelineMarks = listOf(sponsor),
                ),
            )
        }
        val manualVm = createViewModel(manual)
        advanceUntilIdle()
        manual.engine.emitReady()
        advanceUntilIdle()
        manual.nowMs = 12_000L
        manual.engine.emitPosition(12_000L)
        advanceUntilIdle()

        assertEquals(sponsor, manualVm.skippableMark.value)
        assertTrue(manual.engine.seekCalls.isEmpty())
        manualVm.skipCurrentMark()
        assertEquals(listOf(20_000L), manual.engine.seekCalls)

        val auto = VideoTestHarness(
            settings = FakeSettingsRepository(
                AppPreferences(timeline = TimelinePreferences(autoSkipCategories = setOf(SkipCategory.Sponsor))),
            ),
        )
        auto.resolver.handler = {
            AppResult.Success(
                ResolvedPlayback(
                    media = PlayableMedia.Progressive("https://example.invalid/v.mp4", audioUrl = null),
                    durationMs = 600_000L,
                    timelineMarks = listOf(sponsor),
                ),
            )
        }
        val events = mutableListOf<VideoEvent>()
        val autoVm = createViewModel(auto)
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { autoVm.events.collect { events += it } }
        advanceUntilIdle()
        auto.engine.emitReady()
        advanceUntilIdle()
        auto.nowMs = 12_000L
        auto.engine.emitPosition(12_000L)
        advanceUntilIdle()

        assertTrue(auto.engine.seekCalls.contains(20_000L))
        assertTrue(events.contains(VideoEvent.Message("已跳过：赞助")))
        collector.cancel()
    }

    @Test
    fun `subtitle toggle enables preferred track and loads cues`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness(
            settings = FakeSettingsRepository(AppPreferences(subtitles = SubtitlePreferences(enabled = false))),
        )
        h.resolver.handler = { request ->
            AppResult.Success(
                ResolvedPlayback(
                    media = PlayableMedia.Progressive("https://example.invalid/${request.cid}.mp4", audioUrl = null),
                    durationMs = 600_000L,
                    subtitles = listOf(SubtitleTrack(1L, "zh-CN", "中文", "https://example.invalid/zh.json")),
                ),
            )
        }
        val vm = createViewModel(h)
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.subtitleTracks.size)
        assertFalse(vm.uiState.value.subtitlesEnabled)

        vm.toggleSubtitles()
        advanceUntilIdle()

        assertTrue(vm.subtitleState.value.enabled)
        assertEquals("zh-CN", vm.subtitleState.value.selectedTrack?.lan)
        assertEquals(1, h.subtitleLoader.calls)
        assertTrue(h.settings.state.value.subtitles.enabled)
    }

    @Test
    fun `onCleared releases engine`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()

        releaseViewModel(vm)
        advanceUntilIdle()

        assertEquals(1, h.engine.releaseCalls)
        assertTrue(vm.playerState.value is PlayerState.Released)
    }

    @Test
    fun `stale position before page switch does not prefetch or auto skip during history wait`() =
        runTest(mainRule.dispatcher) {
            val sponsor = sponsorMark()
            val h = autoSkipHarness(sponsor)
            val events = mutableListOf<VideoEvent>()
            val positionDispatcher = StandardTestDispatcher(scheduler = TestCoroutineScheduler())
            val vm = createViewModel(h, positionDispatcher = positionDispatcher)
            val collector = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }
            advanceUntilIdle()
            h.engine.emitReady()
            settlePosition(mainRule.dispatcher, positionDispatcher)
            h.nowMs = 280_000L
            val prefetchesBefore = h.danmaku.prefetchCalls.size

            // 旧条目的位置在 positionDispatcher 上排队，尚未交给主线程归约。
            h.engine.emitPosition(275_000L)
            runCurrent()

            val gate = CompletableDeferred<Unit>()
            h.history.loadProgressGate = gate
            vm.selectPage(testDetail().pages[1])
            runCurrent()
            assertEquals(1002L, vm.uiState.value.selectedCid)
            assertEquals(0, vm.currentDanmakuSegment.value)

            // 新分 P 仍挂起在历史进度读取时，旧位置事件到达主线程必须被丢弃。
            positionDispatcher.scheduler.advanceUntilIdle()
            mainRule.dispatcher.scheduler.advanceUntilIdle()
            assertTrue(h.engine.seekCalls.isEmpty())
            assertEquals(prefetchesBefore, h.danmaku.prefetchCalls.size)
            assertFalse(events.contains(VideoEvent.Message("已跳过：赞助")))
            assertNull(vm.skippableMark.value)

            gate.complete(Unit)
            settlePosition(mainRule.dispatcher, positionDispatcher)
            assertEquals(1002L, h.resolver.requests.last().cid)
            assertEquals(2, h.engine.loaded.size)

            h.engine.emitReady()
            settlePosition(mainRule.dispatcher, positionDispatcher)
            h.engine.emitPosition(275_000L)
            settlePosition(mainRule.dispatcher, positionDispatcher)
            assertTrue(h.engine.seekCalls.contains(290_000L))
            assertTrue(h.danmaku.prefetchCalls.any { it.cid == 1002L })
            assertTrue(events.contains(VideoEvent.Message("已跳过：赞助")))
            collector.cancel()
        }

    @Test
    fun `stale position before quality reload does not prefetch or auto skip`() = runTest(mainRule.dispatcher) {
        val h = autoSkipHarness(sponsorMark())
        val positionDispatcher = StandardTestDispatcher(scheduler = TestCoroutineScheduler())
        val vm = createViewModel(h, positionDispatcher = positionDispatcher)
        advanceUntilIdle()
        h.engine.emitReady()
        settlePosition(mainRule.dispatcher, positionDispatcher)
        h.nowMs = 280_000L
        val prefetchesBefore = h.danmaku.prefetchCalls.size

        h.engine.emitPosition(275_000L)
        runCurrent()
        vm.selectQuality(VideoQuality.P720)
        positionDispatcher.scheduler.advanceUntilIdle()
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertTrue(h.engine.seekCalls.isEmpty())
        assertEquals(prefetchesBefore, h.danmaku.prefetchCalls.size)
        assertNull(vm.skippableMark.value)
        assertEquals(VideoQuality.P720, vm.uiState.value.selectedQuality)
        assertEquals(VideoQuality.P720.qn, h.resolver.requests.last().qn)

        h.engine.emitReady()
        settlePosition(mainRule.dispatcher, positionDispatcher)
        h.engine.emitPosition(276_000L)
        settlePosition(mainRule.dispatcher, positionDispatcher)
        assertTrue(h.engine.seekCalls.contains(290_000L))
        assertTrue(h.danmaku.prefetchCalls.size > prefetchesBefore)
    }

    @Test
    fun `stale position before codec reload does not prefetch or auto skip`() = runTest(mainRule.dispatcher) {
        val h = autoSkipHarness(sponsorMark())
        val positionDispatcher = StandardTestDispatcher(scheduler = TestCoroutineScheduler())
        val vm = createViewModel(h, positionDispatcher = positionDispatcher)
        advanceUntilIdle()
        h.engine.emitReady()
        settlePosition(mainRule.dispatcher, positionDispatcher)
        h.nowMs = 280_000L
        val prefetchesBefore = h.danmaku.prefetchCalls.size

        h.engine.emitPosition(275_000L)
        runCurrent()
        vm.setCodecPreference(CodecPreference.Avc)
        // 先让设置写入与重载在主线程完成，再让排队的旧位置事件在位置线程归约。
        mainRule.dispatcher.scheduler.advanceUntilIdle()
        positionDispatcher.scheduler.advanceUntilIdle()
        mainRule.dispatcher.scheduler.advanceUntilIdle()

        assertTrue(h.engine.seekCalls.isEmpty())
        assertEquals(prefetchesBefore, h.danmaku.prefetchCalls.size)
        assertNull(vm.skippableMark.value)
        assertEquals(CodecPreference.Avc, vm.uiState.value.codecPreference)
        assertEquals(2, h.engine.loaded.size)

        h.engine.emitReady()
        settlePosition(mainRule.dispatcher, positionDispatcher)
        h.engine.emitPosition(276_000L)
        settlePosition(mainRule.dispatcher, positionDispatcher)
        assertTrue(h.engine.seekCalls.contains(290_000L))
    }

    @Test
    fun `route initial tab opens comments tab on load`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val vm = createViewModel(
            h,
            route = VideoRoute("BV1test00001", page = 1, initialTab = VideoRoute.TAB_COMMENTS),
        )
        advanceUntilIdle()

        assertEquals(VideoRoute.TAB_COMMENTS, vm.selectedVideoTab.value)
        assertEquals("BV1test00001", vm.uiState.value.bvid)
    }

    @Test
    fun `add to watch later writes selected page metadata and marks added`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        h.nowMs = 1_700_000_000_000L
        val writer = RecordingWatchLaterWriter()
        val vm = createViewModel(
            h,
            route = VideoRoute("BV1test00001", cid = 1002L, page = 2),
            watchLaterWriter = writer,
        )
        advanceUntilIdle()
        val events = mutableListOf<VideoEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }

        vm.addToWatchLater()
        advanceUntilIdle()

        assertEquals(1, writer.items.size)
        assertEquals("BV1test00001", writer.items.single().bvid)
        assertEquals("测试视频", writer.items.single().title)
        assertEquals(TEST_UP.name, writer.items.single().upName)
        assertEquals(300_000L, writer.items.single().durationMs)
        assertEquals(1_700_000_000L, writer.items.single().addedAtSec)
        assertTrue(vm.uiState.value.watchLaterAdded)
        assertTrue(events.contains(VideoEvent.Message("已加入稍后再看")))
        collector.cancel()
    }

    @Test
    fun `guest add to watch later requests login without writing`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness(isLoggedIn = MutableStateFlow(false))
        val writer = RecordingWatchLaterWriter()
        val vm = createViewModel(h, watchLaterWriter = writer)
        advanceUntilIdle()
        val events = mutableListOf<VideoEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }

        vm.addToWatchLater()
        advanceUntilIdle()

        assertTrue(writer.items.isEmpty())
        assertFalse(vm.uiState.value.watchLaterAdded)
        assertTrue(events.contains(VideoEvent.RequestLogin))
        collector.cancel()
    }

    @Test
    fun `watch later write failure reports message without marking added`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val writer = RecordingWatchLaterWriter(AppResult.Failure(AppError.NetworkUnavailable))
        val vm = createViewModel(h, watchLaterWriter = writer)
        advanceUntilIdle()
        val events = mutableListOf<VideoEvent>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }

        vm.addToWatchLater()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.watchLaterAdded)
        assertTrue(events.contains(VideoEvent.Message("操作失败，请稍后重试")))
        collector.cancel()
    }

    @Test
    fun `open video loads new detail and resets per item state`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        h.detailSource.handler = { bvid, _ ->
            AppResult.Success(testDetail(bvid = bvid, aid = if (bvid == "BV1test00001") 100L else 200L))
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        h.engine.emitReady()
        advanceUntilIdle()

        vm.openVideo("BV1other0001")
        advanceUntilIdle()

        assertEquals("BV1other0001", vm.uiState.value.bvid)
        assertEquals(2, h.engine.loaded.size)
        assertTrue(h.engine.pauseCalls >= 1)
        assertEquals(2, h.danmaku.prefetchCalls.size)
    }

    @Test
    fun `reply thread paginates and reports server total`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val root = testComment(rpid = 501L, replyCount = 5).copy(
            replies = listOf(testReply(601L, "预览一"), testReply(602L, "预览二")),
        )
        h.comments.pageState = { _, _ ->
            PagingState(items = listOf(root), initialized = true, end = true)
        }
        h.comments.replyTotal = 5
        h.comments.replyPageState = { _, _, _ ->
            PagingState(
                items = listOf(testReply(601L, "第一页一"), testReply(602L, "第一页二")),
                initialized = true,
                end = false,
            )
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        vm.openComments()
        advanceUntilIdle()

        vm.openCommentReplies(vm.commentSheet.value.items.single())
        advanceUntilIdle()
        val thread = vm.commentSheet.value.replyThread
        assertNotNull(thread)
        assertEquals(listOf(601L, 602L), thread!!.replies.map { it.rpid })
        assertEquals(5, thread.total)
        assertFalse(thread.end)
        assertEquals(listOf(Triple(501L, 100L, 1)), h.comments.replyPagers.map { Triple(it.first, it.second, it.third.refreshCalls) })

        val replyPager = h.comments.replyPagers.single().third
        replyPager.emit(
            PagingState(
                items = listOf(testReply(601L, "第一页一"), testReply(602L, "第一页二"), testReply(603L, "第二页")),
                initialized = true,
                end = true,
            ),
            total = 6,
        )
        advanceUntilIdle()
        val loaded = vm.commentSheet.value.replyThread!!
        assertEquals(listOf(601L, 602L, 603L), loaded.replies.map { it.rpid })
        assertEquals(6, loaded.total)
        assertTrue(loaded.end)

        vm.closeCommentReplies()
        assertNull(vm.commentSheet.value.replyThread)
    }

    @Test
    fun `comment and reply dislike toggle optimistically rolls back and stays exclusive with like`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val root = testComment(rpid = 501L, likeCount = 7, liked = false)
        h.comments.pageState = { _, _ ->
            PagingState(items = listOf(root), initialized = true, end = true)
        }
        h.comments.replyPageState = { _, _, _ ->
            PagingState(items = listOf(testReply(601L, "回复")), initialized = true, end = true)
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        vm.openComments()
        advanceUntilIdle()

        val likeGate = CompletableDeferred<AppResult<CommentInteraction>>()
        h.comments.toggleLikeHandler = { _, _, _, _, _ -> likeGate.await() }
        vm.toggleCommentLike(vm.commentSheet.value.items.single())
        runCurrent()
        assertTrue(vm.commentSheet.value.items.single().liked)
        assertEquals(8, vm.commentSheet.value.items.single().likeCount)
        likeGate.complete(AppResult.Success(CommentInteraction(liked = true, likeCount = 8)))
        advanceUntilIdle()
        assertTrue(vm.commentSheet.value.items.single().liked)

        val dislikeGate = CompletableDeferred<AppResult<CommentInteraction>>()
        h.comments.toggleDislikeHandler = { _, _, _, _, _ -> dislikeGate.await() }
        vm.toggleCommentDislike(vm.commentSheet.value.items.single())
        runCurrent()
        val optimistic = vm.commentSheet.value.items.single()
        assertTrue(optimistic.disliked)
        assertFalse(optimistic.liked)
        assertEquals(7, optimistic.likeCount)
        dislikeGate.complete(
            AppResult.Success(CommentInteraction(liked = false, likeCount = 7, disliked = true)),
        )
        advanceUntilIdle()
        assertTrue(vm.commentSheet.value.items.single().disliked)
        assertEquals(listOf(100L to true), h.comments.dislikeCalls)

        // 取消点踩失败时回滚到已点踩状态。
        val failGate = CompletableDeferred<AppResult<CommentInteraction>>()
        h.comments.toggleDislikeHandler = { _, _, _, _, _ -> failGate.await() }
        vm.toggleCommentDislike(vm.commentSheet.value.items.single())
        runCurrent()
        assertFalse(vm.commentSheet.value.items.single().disliked)
        failGate.complete(AppResult.Failure(AppError.NetworkUnavailable))
        advanceUntilIdle()
        assertTrue(vm.commentSheet.value.items.single().disliked)
        assertEquals(7, vm.commentSheet.value.items.single().likeCount)

        // 回复线程中的点踩/点赞共用同一套互斥与回滚。
        vm.openCommentReplies(vm.commentSheet.value.items.single())
        advanceUntilIdle()
        val reply = vm.commentSheet.value.replyThread!!.replies.single()
        h.comments.toggleDislikeHandler = { _, _, _, _, _ ->
            AppResult.Success(CommentInteraction(liked = false, likeCount = 0, disliked = true))
        }
        vm.toggleReplyDislike(reply)
        runCurrent()
        assertTrue(vm.commentSheet.value.replyThread!!.replies.single().disliked)
        advanceUntilIdle()
        assertTrue(vm.commentSheet.value.replyThread!!.replies.single().disliked)
        h.comments.toggleLikeHandler = { _, _, _, _, _ ->
            AppResult.Success(CommentInteraction(liked = true, likeCount = 1, disliked = false))
        }
        vm.toggleReplyLike(vm.commentSheet.value.replyThread!!.replies.single())
        advanceUntilIdle()
        val updated = vm.commentSheet.value.replyThread!!.replies.single()
        assertTrue(updated.liked)
        assertFalse(updated.disliked)
        assertEquals(1, updated.likeCount)
    }

    @Test
    fun `reply send prefixes target mention and inserts local reply`() = runTest(mainRule.dispatcher) {
        val h = VideoTestHarness()
        val root = testComment(rpid = 501L, replyCount = 2)
        val target = Reply(
            rpid = 602L,
            rootId = 501L,
            parentId = 501L,
            author = UserSummary(mid = 77L, name = "路人甲"),
            content = "原回复",
            likeCount = 0,
            liked = false,
            createdAtSec = 1_700_000_100L,
        )
        h.comments.pageState = { _, _ ->
            PagingState(items = listOf(root), initialized = true, end = true)
        }
        h.comments.replyPageState = { _, _, _ ->
            PagingState(items = listOf(target), initialized = true, end = true)
        }
        val vm = createViewModel(h)
        advanceUntilIdle()
        vm.openComments()
        advanceUntilIdle()
        vm.openCommentReplies(vm.commentSheet.value.items.single())
        advanceUntilIdle()

        vm.setReplyTargetReply(target)
        vm.setReplyDraft("收到")
        h.comments.typedSendHandler = { call ->
            AppResult.Success(
                testComment(rpid = 900L, content = call.content).copy(
                    rootId = call.rootId,
                    parentId = call.parentId,
                ),
            )
        }
        vm.sendReply()
        advanceUntilIdle()

        val call = h.comments.sendCalls.single()
        assertEquals(100L, call.oid)
        assertEquals(501L, call.rootId)
        assertEquals(602L, call.parentId)
        assertEquals(1, call.type)
        assertEquals("路人甲", call.replyToName)
        assertEquals("回复 @路人甲 : 收到", call.content)
        val thread = vm.commentSheet.value.replyThread!!
        assertEquals(listOf(900L, 602L), thread.replies.map { it.rpid })
        assertEquals("", thread.draft)
        assertNull(thread.replyTarget)
        assertEquals(3, thread.total)
        assertEquals(3, vm.commentSheet.value.items.single().replyCount)
    }
}
