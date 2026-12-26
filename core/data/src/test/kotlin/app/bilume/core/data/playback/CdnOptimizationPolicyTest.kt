package app.bilume.core.data.playback

import app.bilume.core.common.AppResult
import app.bilume.core.data.support.fakeBiliApi
import app.bilume.core.data.support.testDispatchers
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.CacheClearTarget
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.network.DashInfo
import app.bilume.core.network.DashMediaTrack
import app.bilume.core.network.PlayUrl
import app.bilume.core.network.PlayerV2Info
import app.bilume.core.network.SegmentBaseInfo
import app.bilume.core.player.CdnCandidate
import app.bilume.core.player.CdnProbeCache
import app.bilume.core.player.CdnProbeRecord
import app.bilume.core.player.NetworkClass
import app.bilume.core.player.OfflinePlaybackSource
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CdnOptimizationPolicyTest {

    private class FakeSettingsRepository(initial: AppPreferences) : SettingsRepository {
        val state = MutableStateFlow(initial)
        override val preferences: Flow<AppPreferences> = state
        override val clearRequests = kotlinx.coroutines.flow.MutableSharedFlow<CacheClearTarget>(extraBufferCapacity = 1)
        override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
            state.value = transform(state.value)
        }
        override suspend fun requestCacheClear(target: CacheClearTarget) = Unit
    }

    private fun playUrl(): PlayUrl = PlayUrl(
        quality = 80,
        timelengthMs = 60_000L,
        dash = DashInfo(
            durationMs = 60_000L,
            video = listOf(
                DashMediaTrack(
                    id = 1,
                    baseUrl = "https://primary.example/v.m4s?sign=1",
                    backupUrls = listOf("https://fast.example/v.m4s?sign=2"),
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
                    baseUrl = "https://primary.example/a.m4s?sign=3",
                    bandwidth = 128_000L,
                    mimeType = "audio/mp4",
                    codecs = "mp4a.40.2",
                    codecid = 30280,
                    segmentBase = SegmentBaseInfo("0-999", "1000-1999"),
                ),
            ),
        ),
    )

    private fun fakeApi() = fakeBiliApi(
        mapOf(
            "playUrl" to { AppResult.Success(playUrl()) },
            "playerV2" to { AppResult.Success(PlayerV2Info()) },
        ),
    )

    private fun preferences(enabled: Boolean) = AppPreferences(
        privacy = AppPreferences().privacy.copy(cdnOptimizationEnabled = enabled),
    )

    private fun seededProbeCache(onlyFast: Boolean = false): CdnProbeCache = CdnProbeCache().apply {
        put(
            CdnProbeRecord(
                host = "fast.example",
                network = NetworkClass.Wifi,
                ok = true,
                latencyMs = 15L,
                bytesPerSec = 20_000_000L,
                measuredAtMs = 900L,
            ),
        )
        if (!onlyFast) {
            put(
                CdnProbeRecord(
                    host = "primary.example",
                    network = NetworkClass.Wifi,
                    ok = true,
                    latencyMs = 800L,
                    bytesPerSec = 300_000L,
                    measuredAtMs = 900L,
                ),
            )
        }
    }

    @Test
    fun `disabled cdn optimization keeps api order and skips probing`() = runTest {
        var probeCalls = 0
        val repository = PlaybackRepository(
            api = fakeApi(),
            settingsRepository = FakeSettingsRepository(preferences(enabled = false)),
            dispatcherProvider = testDispatchers(),
            clockMs = { 1_000L },
            networkClassProvider = { NetworkClass.Wifi },
            cdnProbeRunner = { _, _ ->
                probeCalls++
                emptyList()
            },
            cdnProbeCache = seededProbeCache(),
            probeScope = this,
        )

        val result = repository.resolve(PlaybackRequest(bvid = "BV1", cid = 1L, qn = 80))
        advanceUntilIdle()

        val media = (result as AppResult.Success).value.media as PlayableMedia.Dash
        assertTrue(media.manifestXml.contains("https://primary.example/v.m4s?sign=1"))
        assertEquals(0, probeCalls)
        assertEquals(
            "https://primary.example/v.m4s?sign=1",
            repository.downloadPlayUrl("BV1", 1L, 80).let { (it as AppResult.Success).value }
                .dash!!.video.single().baseUrl,
        )
        assertEquals(0, probeCalls)
    }

    @Test
    fun `enabled cdn optimization reorders playurl using cached probes`() = runTest {
        val dispatched = ArrayList<List<CdnCandidate>>()
        val repository = PlaybackRepository(
            api = fakeApi(),
            settingsRepository = FakeSettingsRepository(preferences(enabled = true)),
            dispatcherProvider = testDispatchers(),
            clockMs = { 1_000L },
            networkClassProvider = { NetworkClass.Wifi },
            cdnProbeRunner = { candidates, _ ->
                dispatched += candidates
                emptyList()
            },
            cdnProbeCache = seededProbeCache(onlyFast = true),
            probeScope = this,
        )

        val playUrl = (repository.downloadPlayUrl("BV1", 1L, 80) as AppResult.Success).value
        advanceUntilIdle()

        val video = playUrl.dash!!.video.single()
        assertEquals("https://fast.example/v.m4s?sign=2", video.baseUrl)
        assertTrue(dispatched.flatten().any { it.host == "primary.example" })
    }

    @Test
    fun `cellular network does not probe even when enabled`() = runTest {
        var probeCalls = 0
        val repository = PlaybackRepository(
            api = fakeApi(),
            settingsRepository = FakeSettingsRepository(preferences(enabled = true)),
            dispatcherProvider = testDispatchers(),
            clockMs = { 1_000L },
            networkClassProvider = { NetworkClass.Cellular },
            cdnProbeRunner = { _, _ ->
                probeCalls++
                emptyList()
            },
            cdnProbeCache = CdnProbeCache(),
            probeScope = this,
        )

        repository.resolve(PlaybackRequest(bvid = "BV1", cid = 1L, qn = 80))
        advanceUntilIdle()

        assertEquals(0, probeCalls)
    }

    @Test
    fun `offline lookup resolves offline media without calling playurl`() = runTest {
        var playUrlCalls = 0
        val repository = PlaybackRepository(
            api = fakeBiliApi(
                mapOf(
                    "playUrl" to {
                        playUrlCalls++
                        AppResult.Success(playUrl())
                    },
                ),
            ),
            dispatcherProvider = testDispatchers(),
            offlineLookup = { bvid, cid, qn ->
                if (bvid == "BV1" && cid == 42L && qn == 80) {
                    OfflinePlaybackSource(
                        downloadId = "BV1_42_80",
                        uri = "file:///offline/manifest.mpd",
                        mimeType = PlayableMedia.DASH_MIME_TYPE,
                        durationMs = 60_000L,
                    )
                } else {
                    null
                }
            },
        )

        val result = repository.resolve(PlaybackRequest(bvid = "BV1", cid = 42L, qn = 80))

        val resolved = (result as AppResult.Success).value
        assertEquals(
            PlayableMedia.Offline(
                downloadId = "BV1_42_80",
                uri = "file:///offline/manifest.mpd",
                mimeType = PlayableMedia.DASH_MIME_TYPE,
            ),
            resolved.media,
        )
        assertEquals(60_000L, resolved.durationMs)
        assertEquals(0, playUrlCalls)
    }

    @Test
    fun `download manifest keeps single primary url so cache keys match offline playback`() {
        val spec = PlaybackMediaFactory.buildDownload(
            playUrl = playUrl(),
            codecPreference = CodecPreference.Auto,
            capabilities = DecoderCapabilities(),
        )
        assertTrue(spec is DownloadMediaSpec.Dash)
        val xml = (spec as DownloadMediaSpec.Dash).manifestXml
        assertTrue(xml.contains("https://primary.example/v.m4s?sign=1"))
        assertFalse(xml.contains("fast.example"))
        assertFalse(xml.contains("https://primary.example/a.m4s?sign=3") && xml.contains("fast.example"))
    }

    @Test
    fun `wifi cache miss waits for fast probe and reorders first play`() = runTest {
        val cache = CdnProbeCache()
        val repository = PlaybackRepository(
            api = fakeApi(),
            settingsRepository = FakeSettingsRepository(preferences(enabled = true)),
            dispatcherProvider = testDispatchers(),
            clockMs = { 1_000L },
            networkClassProvider = { NetworkClass.Wifi },
            cdnProbeRunner = { _, _ ->
                delay(100L)
                listOf(
                    CdnProbeRecord(
                        host = "fast.example",
                        network = NetworkClass.Wifi,
                        ok = true,
                        latencyMs = 15L,
                        bytesPerSec = 20_000_000L,
                        measuredAtMs = 1_000L,
                    ),
                )
            },
            cdnProbeCache = cache,
            probeScope = this,
        )

        val startedAt = testScheduler.currentTime
        val playUrl = (repository.downloadPlayUrl("BV1", 1L, 80) as AppResult.Success).value

        assertEquals(100L, testScheduler.currentTime - startedAt)
        assertEquals("https://fast.example/v.m4s?sign=2", playUrl.dash!!.video.single().baseUrl)
        advanceUntilIdle()
        assertTrue(cache.snapshot(1_000L).any { it.host == "fast.example" })
    }

    @Test
    fun `wifi cache miss falls back after 500ms and background probe still writes cache`() = runTest {
        val cache = CdnProbeCache()
        val repository = PlaybackRepository(
            api = fakeApi(),
            settingsRepository = FakeSettingsRepository(preferences(enabled = true)),
            dispatcherProvider = testDispatchers(),
            clockMs = { 1_000L },
            networkClassProvider = { NetworkClass.Wifi },
            cdnProbeRunner = { _, _ ->
                delay(5_000L)
                listOf(
                    CdnProbeRecord(
                        host = "fast.example",
                        network = NetworkClass.Wifi,
                        ok = true,
                        latencyMs = 15L,
                        bytesPerSec = 20_000_000L,
                        measuredAtMs = 1_000L,
                    ),
                )
            },
            cdnProbeCache = cache,
            probeScope = this,
        )

        val startedAt = testScheduler.currentTime
        val playUrl = (repository.downloadPlayUrl("BV1", 1L, 80) as AppResult.Success).value
        val elapsed = testScheduler.currentTime - startedAt

        assertTrue("elapsed=$elapsed", elapsed in 450L..550L)
        assertEquals("https://primary.example/v.m4s?sign=1", playUrl.dash!!.video.single().baseUrl)
        assertTrue(cache.snapshot(1_000L).isEmpty())

        advanceUntilIdle()

        assertTrue(cache.snapshot(1_000L).any { it.host == "fast.example" && it.ok })
    }

    @Test
    fun `probe timeout record is not cached and keeps reachable primary first`() = runTest {
        val cache = CdnProbeCache().apply {
            put(
                CdnProbeRecord(
                    host = "primary.example",
                    network = NetworkClass.Wifi,
                    ok = true,
                    latencyMs = 800L,
                    bytesPerSec = 300_000L,
                    measuredAtMs = 900L,
                ),
            )
        }
        val repository = PlaybackRepository(
            api = fakeApi(),
            settingsRepository = FakeSettingsRepository(preferences(enabled = true)),
            dispatcherProvider = testDispatchers(),
            clockMs = { 1_000L },
            networkClassProvider = { NetworkClass.Wifi },
            cdnProbeRunner = { _, _ ->
                delay(50L)
                listOf(
                    CdnProbeRecord(
                        host = "fast.example",
                        network = NetworkClass.Wifi,
                        ok = false,
                        latencyMs = null,
                        bytesPerSec = null,
                        measuredAtMs = 1_000L,
                        timedOut = true,
                    ),
                )
            },
            cdnProbeCache = cache,
            probeScope = this,
        )

        val playUrl = (repository.downloadPlayUrl("BV1", 1L, 80) as AppResult.Success).value

        assertEquals("https://primary.example/v.m4s?sign=1", playUrl.dash!!.video.single().baseUrl)
        assertTrue(cache.get("fast.example", NetworkClass.Wifi, 1_000L) == null)
        assertEquals(listOf("primary.example"), cache.snapshot(1_000L).map { it.host })
    }

    @Test
    fun `in flight probe keyed by host and network starts ethernet probe after switch`() = runTest {
        val cache = CdnProbeCache()
        var network = NetworkClass.Wifi
        val wifiStarted = CompletableDeferred<Unit>()
        val wifiGate = CompletableDeferred<Unit>()
        val contexts = ArrayList<NetworkClass>()
        val repository = PlaybackRepository(
            api = fakeApi(),
            settingsRepository = FakeSettingsRepository(preferences(enabled = true)),
            dispatcherProvider = testDispatchers(),
            clockMs = { 1_000L },
            networkClassProvider = { network },
            cdnProbeRunner = { _, context ->
                contexts += context.network
                when (context.network) {
                    NetworkClass.Wifi -> {
                        wifiStarted.complete(Unit)
                        wifiGate.await()
                        listOf(
                            CdnProbeRecord(
                                host = "fast.example",
                                network = NetworkClass.Wifi,
                                ok = true,
                                latencyMs = 10L,
                                bytesPerSec = 20_000_000L,
                                measuredAtMs = 1_000L,
                            ),
                        )
                    }

                    NetworkClass.Ethernet -> listOf(
                        CdnProbeRecord(
                            host = "fast.example",
                            network = NetworkClass.Ethernet,
                            ok = true,
                            latencyMs = 30L,
                            bytesPerSec = 10_000_000L,
                            measuredAtMs = 1_000L,
                        ),
                        CdnProbeRecord(
                            host = "rogue.example",
                            network = NetworkClass.Wifi,
                            ok = true,
                            latencyMs = 1L,
                            bytesPerSec = 1_000_000L,
                            measuredAtMs = 1_000L,
                        ),
                    )

                    else -> emptyList()
                }
            },
            cdnProbeCache = cache,
            probeScope = this,
        )

        val wifiRequest = async { repository.downloadPlayUrl("BV1", 1L, 80) }
        wifiStarted.await()
        advanceTimeBy(501L)
        val wifiPlayUrl = (wifiRequest.await() as AppResult.Success).value
        assertEquals("https://primary.example/v.m4s?sign=1", wifiPlayUrl.dash!!.video.single().baseUrl)
        assertEquals(listOf(NetworkClass.Wifi), contexts)

        network = NetworkClass.Ethernet
        val ethernetStartedAt = testScheduler.currentTime
        val ethernetRequest = async { repository.downloadPlayUrl("BV1", 1L, 80) }
        advanceUntilIdle()
        val ethernetPlayUrl = (ethernetRequest.await() as AppResult.Success).value

        assertEquals(0L, testScheduler.currentTime - ethernetStartedAt)
        assertEquals("https://fast.example/v.m4s?sign=2", ethernetPlayUrl.dash!!.video.single().baseUrl)
        assertEquals(listOf(NetworkClass.Wifi, NetworkClass.Ethernet), contexts)

        wifiGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(10L, cache.get("fast.example", NetworkClass.Wifi, 1_000L)?.latencyMs)
        assertEquals(30L, cache.get("fast.example", NetworkClass.Ethernet, 1_000L)?.latencyMs)
        assertTrue(cache.get("rogue.example", NetworkClass.Wifi, 1_000L) == null)
        assertEquals(2, cache.snapshot(1_000L).size)
    }
}
