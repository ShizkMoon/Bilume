package app.bilume.core.data.playback

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.data.timeline.TimelineMarkRepository
import app.bilume.core.network.BiliApi
import app.bilume.core.network.DashInfo
import app.bilume.core.network.DashMediaTrack
import app.bilume.core.network.InMemoryCookieStore
import app.bilume.core.network.PlayUrl
import app.bilume.core.network.PlayerV2Info
import app.bilume.core.network.SegmentBaseInfo
import app.bilume.core.network.StoredCookie
import app.bilume.core.network.SubtitleTrack
import app.bilume.core.network.ViewPoint
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackRequest
import app.bilume.core.player.TimelineMarkSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlaybackRepositoryTest {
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
    fun resolve_buildsDashWithBackupUrlsAndNormalizesSubtitles() = runTest {
        val dispatchers = testDispatchers()
        val api = fakeBiliApi(
            mapOf(
                "playUrl" to { AppResult.Success(dashPlayUrl()) },
                "playerV2" to {
                    AppResult.Success(
                        PlayerV2Info(
                            subtitles = listOf(
                                SubtitleTrack(
                                    lan = "zh-CN",
                                    lanDoc = "中文",
                                    subtitleUrl = "//sub.example/zh.json",
                                    id = 11L,
                                ),
                            ),
                            viewPoints = listOf(
                                ViewPoint(type = 1, fromSec = 0L, toSec = 30L, content = "开头"),
                            ),
                        ),
                    )
                },
            ),
        )
        val repository = PlaybackRepository(
            api = api,
            dispatcherProvider = dispatchers,
            timelineMarkRepository = TimelineMarkRepository(),
        )
        val request = PlaybackRequest(bvid = "BV1", cid = 2000L)

        val result = repository.resolve(request)

        val resolved = (result as AppResult.Success).value
        val media = resolved.media as PlayableMedia.Dash
        assertTrue(media.manifestXml.contains("https://upos.example/video.m4s?sign=1"))
        assertTrue(media.manifestXml.contains("https://backup.example/video.m4s?sign=2"))
        assertTrue(media.manifestXml.contains("https://upos.example/audio.m4s?sign=3"))
        assertEquals(120_000L, resolved.durationMs)
        assertTrue(resolved.subtitles.isEmpty())

        val supplement = repository.supplements(request)?.lastOrNull()
        assertNotNull(supplement)
        assertEquals(1, supplement!!.subtitles.size)
        assertEquals("https://sub.example/zh.json", supplement.subtitles.single().url)
        assertTrue(supplement.timelineMarks.any { it.source == TimelineMarkSource.ViewPoints })
    }

    @Test
    fun resolve_doesNotWaitForSlowPlayerV2_andSupplementTimesOutIndependently() = runTest {
        val dispatchers = testDispatchers()
        val playerStarted = CompletableDeferred<Unit>()
        val never = CompletableDeferred<Unit>()
        val api = object : BiliApi by fakeBiliApi(emptyMap()) {
            override suspend fun playUrl(bvid: String, cid: Long, qn: Int): AppResult<PlayUrl> =
                AppResult.Success(dashPlayUrl())

            override suspend fun playerV2(bvid: String, cid: Long): AppResult<PlayerV2Info> {
                playerStarted.complete(Unit)
                never.await()
                return AppResult.Success(PlayerV2Info())
            }
        }
        val repository = PlaybackRepository(
            api = api,
            dispatcherProvider = dispatchers,
            playerInfoTimeoutMs = 1_000L,
        )
        val request = PlaybackRequest(bvid = "BV1", cid = 2000L)

        val resolved = repository.resolve(request)

        assertTrue(resolved is AppResult.Success)
        assertFalse(playerStarted.isCompleted)
        assertTrue((resolved as AppResult.Success).value.subtitles.isEmpty())

        val collectJob = async { repository.supplements(request)?.lastOrNull() }
        playerStarted.await()
        advanceTimeBy(1_000L)
        advanceUntilIdle()

        assertNull(collectJob.await())
    }

    @Test
    fun resolve_loginRequiredPlayUrl_retriesAt1080p_andNeverLogsOut() = runTest {
        val dispatchers = testDispatchers()
        val requestedQn = ArrayList<Int>()
        val cookies = InMemoryCookieStore(
            listOf(StoredCookie(name = "SESSDATA", value = "valid", domain = ".bilibili.com")),
        )
        val api = fakeBiliApi(
            mapOf(
                "playUrl" to { args ->
                    val qn = args[2] as Int
                    requestedQn += qn
                    if (qn > 80) {
                        AppResult.Failure(AppError.Media(code = -101, kind = MediaErrorKind.LoginRequired))
                    } else {
                        AppResult.Success(dashPlayUrl())
                    }
                },
                "playerV2" to { AppResult.Success(PlayerV2Info()) },
            ),
        )
        val repository = PlaybackRepository(
            api = api,
            cookieStore = cookies,
            dispatcherProvider = dispatchers,
            clockMs = { 1_000_000L },
        )

        val result = repository.resolve(PlaybackRequest(bvid = "BV1", cid = 2000L, qn = 120))

        assertTrue(result is AppResult.Success)
        assertEquals(listOf(120, 80), requestedQn)
        assertTrue(cookies.readAll().isNotEmpty())
    }

    @Test
    fun resolve_loginRequiredFailure_isMediaLoginRequiredNotGlobalLogout() = runTest {
        val dispatchers = testDispatchers()
        val api = fakeBiliApi(
            mapOf(
                "playUrl" to { AppResult.Failure(AppError.Media(code = -111, kind = MediaErrorKind.LoginRequired)) },
                "playerV2" to { AppResult.Success(PlayerV2Info()) },
            ),
        )
        val repository = PlaybackRepository(api = api, dispatcherProvider = dispatchers)

        val result = repository.resolve(PlaybackRequest(bvid = "BV1", cid = 2000L, qn = 80))

        val failure = result as AppResult.Failure
        assertEquals(AppError.Media(code = -111, kind = MediaErrorKind.LoginRequired), failure.error)
    }

    @Test
    fun signedUrlCache_reusesWithinTwoMinutesAndRefetchesAfterExpiry() = runTest {
        val dispatchers = testDispatchers()
        var nowMs = 1_000_000L
        var playUrlCalls = 0
        val api = fakeBiliApi(
            mapOf(
                "playUrl" to {
                    playUrlCalls++
                    AppResult.Success(dashPlayUrl())
                },
                "playerV2" to { AppResult.Success(PlayerV2Info()) },
            ),
        )
        val repository = PlaybackRepository(
            api = api,
            dispatcherProvider = dispatchers,
            timelineMarkRepository = TimelineMarkRepository(),
            clockMs = { nowMs },
        )
        val request = PlaybackRequest(bvid = "BV1", cid = 2000L, qn = 80)

        assertTrue(repository.resolve(request) is AppResult.Success)
        assertEquals(1, playUrlCalls)

        nowMs += 119_000L
        assertTrue(repository.resolve(request) is AppResult.Success)
        assertEquals(1, playUrlCalls)

        nowMs += 1_000L
        assertTrue(repository.resolve(request) is AppResult.Success)
        assertEquals(2, playUrlCalls)
    }

    @Test
    fun cdnCandidates_keepsHttpsOrderAndDedupesBackups() = runTest {
        val dispatchers = testDispatchers()
        val basePlayUrl = dashPlayUrl()
        val baseDash = basePlayUrl.dash!!
        val playUrl = basePlayUrl.copy(
            dash = baseDash.copy(
                video = baseDash.video + DashMediaTrack(
                    id = 3,
                    baseUrl = "http://insecure.example/v.m4s",
                    backupUrls = listOf("https://upos.example/video.m4s?sign=1"),
                    bandwidth = 1_000_000L,
                    mimeType = "video/mp4",
                    codecs = "hev1.1.6.L120.90",
                    width = 1280,
                    height = 720,
                    codecid = 12,
                    segmentBase = SegmentBaseInfo("0-99", "100-199"),
                ),
            ),
        )
        val api = fakeBiliApi(mapOf("playUrl" to { AppResult.Success(playUrl) }))
        val repository = PlaybackRepository(api = api, dispatcherProvider = dispatchers)

        val candidates = (repository.cdnCandidates(PlaybackRequest("BV1", 2000L, 80)) as AppResult.Success).value

        assertEquals(
            listOf(
                "https://upos.example/video.m4s?sign=1",
                "https://backup.example/video.m4s?sign=2",
                "https://upos.example/audio.m4s?sign=3",
            ),
            candidates.map { it.url },
        )
    }

    @Test
    fun mediaFactory_fallsBackToProgressiveWhenDashHasNoRanges() {
        val playUrl = PlayUrl(
            dash = DashInfo(
                durationMs = 60_000L,
                video = listOf(
                    DashMediaTrack(
                        id = 1,
                        baseUrl = "https://upos.example/v.m4s",
                        bandwidth = 1_000_000L,
                        mimeType = "video/mp4",
                        codecs = "avc1.64001f",
                        width = 1280,
                        height = 720,
                        codecid = 7,
                    ),
                ),
            ),
            durl = listOf(
                app.bilume.core.network.DurlInfo(
                    url = "https://upos.example/progressive.mp4",
                    backupUrls = listOf("https://backup.example/progressive.mp4"),
                    lengthMs = 60_000L,
                ),
            ),
            timelengthMs = 60_000L,
        )

        val build = PlaybackMediaFactory.build(playUrl)

        assertTrue(build is PlaybackMediaBuild.Ready)
        val media = (build as PlaybackMediaBuild.Ready).media
        assertTrue(media is PlayableMedia.Progressive)
        assertEquals("https://upos.example/progressive.mp4", (media as PlayableMedia.Progressive).videoUrl)
    }

    @Test
    fun resolve_reusesPlayerV2WithinTtlAndRefreshesWithPlayUrlAfterExpiry() = runTest {
        val dispatchers = testDispatchers()
        var nowMs = 1_000_000L
        var playUrlCalls = 0
        var playerV2Calls = 0
        val api = fakeBiliApi(
            mapOf(
                "playUrl" to {
                    playUrlCalls++
                    AppResult.Success(dashPlayUrl())
                },
                "playerV2" to {
                    playerV2Calls++
                    AppResult.Success(
                        PlayerV2Info(
                            subtitles = listOf(
                                SubtitleTrack(
                                    lan = "zh-CN",
                                    lanDoc = "中文",
                                    subtitleUrl = "https://sub.example/zh.json",
                                    id = 1L,
                                ),
                            ),
                            viewPoints = listOf(ViewPoint(type = 1, fromSec = 0L, toSec = 30L, content = "开头")),
                        ),
                    )
                },
            ),
        )
        val repository = PlaybackRepository(
            api = api,
            dispatcherProvider = dispatchers,
            timelineMarkRepository = TimelineMarkRepository(),
            clockMs = { nowMs },
        )
        val request = PlaybackRequest(bvid = "BV1", cid = 2000L, qn = 80)

        repeat(2) {
            assertTrue(repository.resolve(request) is AppResult.Success)
            repository.supplements(request)?.lastOrNull()
        }
        assertEquals(1, playUrlCalls)
        assertEquals(1, playerV2Calls)

        nowMs += 60_000L
        val cached = (repository.resolve(request) as AppResult.Success).value
        assertEquals(1, cached.subtitles.size)
        assertTrue(cached.timelineMarks.any { it.source == TimelineMarkSource.ViewPoints })
        repository.supplements(request)?.lastOrNull()
        assertEquals(1, playUrlCalls)
        assertEquals(1, playerV2Calls)

        nowMs += 60_000L
        val expired = (repository.resolve(request) as AppResult.Success).value
        assertTrue(expired.subtitles.isEmpty())
        repository.supplements(request)?.lastOrNull()
        assertEquals(2, playUrlCalls)
        assertEquals(2, playerV2Calls)

        repository.clearSignedUrlCache()
        assertTrue(repository.resolve(request) is AppResult.Success)
        repository.supplements(request)?.lastOrNull()
        assertEquals(3, playUrlCalls)
        assertEquals(3, playerV2Calls)
    }

    @Test
    fun resolve_concurrentSameRequest_sharesSinglePlayUrlAndPlayerV2Fetch() = runTest {
        val dispatchers = testDispatchers()
        val playUrlStarted = CompletableDeferred<Unit>()
        val releasePlayUrl = CompletableDeferred<Unit>()
        val playerStarted = CompletableDeferred<Unit>()
        val releasePlayer = CompletableDeferred<Unit>()
        var playUrlCalls = 0
        var playerV2Calls = 0
        val api = object : BiliApi by fakeBiliApi(emptyMap()) {
            override suspend fun playUrl(bvid: String, cid: Long, qn: Int): AppResult<PlayUrl> {
                playUrlCalls++
                playUrlStarted.complete(Unit)
                releasePlayUrl.await()
                return AppResult.Success(dashPlayUrl())
            }

            override suspend fun playerV2(bvid: String, cid: Long): AppResult<PlayerV2Info> {
                playerV2Calls++
                playerStarted.complete(Unit)
                releasePlayer.await()
                return AppResult.Success(PlayerV2Info())
            }
        }
        val repository = PlaybackRepository(api = api, dispatcherProvider = dispatchers)
        val request = PlaybackRequest(bvid = "BV1", cid = 2000L, qn = 80)

        val jobs = List(5) {
            async {
                val resolved = repository.resolve(request)
                val supplement = repository.supplements(request)?.lastOrNull()
                resolved to supplement
            }
        }
        playUrlStarted.await()
        releasePlayUrl.complete(Unit)
        runCurrent()
        playerStarted.await()
        releasePlayer.complete(Unit)
        runCurrent()
        val results = jobs.awaitAll()

        assertTrue("results=$results", results.all { it.first is AppResult.Success<*> })
        assertTrue("supplements=$results", results.all { it.second != null })
        assertEquals(1, playUrlCalls)
        assertEquals(1, playerV2Calls)
    }
}
