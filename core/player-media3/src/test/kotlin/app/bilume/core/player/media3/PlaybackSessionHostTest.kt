package app.bilume.core.player.media3

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackFocusCallbacks
import app.bilume.core.player.PlaybackFocusController
import app.bilume.core.player.PlaybackSessionMetadata
import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackSessionHostTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val players = mutableListOf<ExoPlayer>()

    @After
    fun tearDown() {
        players.forEach { it.release() }
        players.clear()
    }

    private fun newPlayer(): ExoPlayer =
        ExoPlayer.Builder(context).build().also { players += it }

    private fun newHost(
        engine: FakeSessionEngine,
        focus: FakeFocusController,
        onStopped: () -> Unit = {},
    ): Media3PlaybackSessionHost {
        val host = Media3PlaybackSessionHost(engine, newPlayer(), onStopped)
        focus.callbacks = host
        host.attachFocusController(focus)
        return host
    }

    private fun idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `metadata title subtitle artwork and playback snapshot follow the engine`() {
        val engine = FakeSessionEngine()
        val focus = FakeFocusController()
        val host = newHost(engine, focus)
        val media = PlayableMedia.Progressive("https://cdn.example.com/video.m4s", null)
        val metadata = PlaybackSessionMetadata(
            contentKey = "video:BV1test:11",
            title = "测试视频标题",
            subtitle = "测试UP主 · P1",
            artworkUri = "https://i0.hdslb.com/cover.jpg",
        )

        host.updateMetadata(1L, metadata)
        val mediaMetadata = host.sessionPlayer.mediaMetadata
        assertEquals("测试视频标题", mediaMetadata.title)
        assertEquals("测试UP主 · P1", mediaMetadata.artist)
        assertEquals(Uri.parse("https://i0.hdslb.com/cover.jpg"), mediaMetadata.artworkUri)

        host.load(1L, media, 12_000L, true)
        assertEquals(1, focus.requests)
        assertEquals(1, engine.loadCount)
        assertEquals(media, engine.loadedMedia)
        assertEquals(12_000L, engine.loadedStart)
        assertTrue(engine.loadedPlayWhenReady)
        assertTrue(host.snapshot.value.hasMedia)
        assertEquals("video:BV1test:11", host.snapshot.value.contentKey)
        assertEquals("测试视频标题", host.snapshot.value.title)
        assertEquals(12_000L, host.snapshot.value.positionMs)
        assertTrue(host.snapshot.value.playWhenReady)

        engine.becomeReady(90_000L, playWhenReady = true)
        engine.positionMs.value = 30_000L
        idleMainLooper()

        assertEquals(90_000L, host.snapshot.value.durationMs)
        assertEquals(PlayerState.Ready(90_000L, true, true, false, 1f), host.state.value)
        assertTrue(host.isPlaying.value)
        assertEquals(30_000L, host.currentPositionMs())
        assertEquals(30_000L, host.snapshot.value.positionMs)
        host.release()
    }

    @Test
    fun `metadata update normalizes protocol relative artwork and notifies listener`() {
        val engine = FakeSessionEngine()
        val focus = FakeFocusController()
        var metadataUpdates = 0
        val host = Media3PlaybackSessionHost(
            engine = engine,
            media3Player = newPlayer(),
            onStopped = {},
            onMetadataChanged = { metadataUpdates++ },
        )
        focus.callbacks = host
        host.attachFocusController(focus)

        host.updateMetadata(
            1L,
            PlaybackSessionMetadata(
                contentKey = "anime:7:第1话:https://example.com/1",
                title = "测试番剧",
                subtitle = "第1话 · 规则线路",
                artworkUri = "//lain.bgm.tv/pic/cover/l/test.jpg",
            ),
        )

        assertEquals(
            Uri.parse("https://lain.bgm.tv/pic/cover/l/test.jpg"),
            host.sessionPlayer.mediaMetadata.artworkUri,
        )
        assertEquals(1, metadataUpdates)
        host.release()
    }

    @Test
    fun `focus denial loads paused and a later play request resumes the same media`() {
        val engine = FakeSessionEngine()
        val focus = FakeFocusController().apply { grant = false }
        val host = newHost(engine, focus)
        val media = PlayableMedia.Progressive("https://cdn.example.com/video.m4s", null)

        host.load(1L, media, 5_000L, true)
        assertEquals(1, engine.loadCount)
        assertFalse(engine.loadedPlayWhenReady)
        assertFalse(host.snapshot.value.playWhenReady)

        engine.becomeReady(60_000L, playWhenReady = false)
        focus.grant = true
        host.play(1L)

        assertEquals(2, focus.requests)
        assertEquals(1, engine.playCount)
        assertEquals(1, engine.loadCount)
        assertTrue(host.snapshot.value.playWhenReady)
        host.release()
    }

    @Test
    fun `only the owning client can stop and adopting transfers ownership`() {
        var stopped = 0
        val engine = FakeSessionEngine()
        val focus = FakeFocusController()
        val host = newHost(engine, focus) { stopped++ }

        host.load(1L, PlayableMedia.Progressive("https://cdn.example.com/a.m4s", null), 0L, true)
        host.stopSession(2L)
        assertEquals(0, stopped)
        assertTrue(host.snapshot.value.hasMedia)

        host.adoptSession(2L)
        host.stopSession(1L)
        assertEquals(0, stopped)
        host.stopSession(2L)

        assertEquals(1, stopped)
        assertFalse(host.snapshot.value.hasMedia)
        assertNull(host.snapshot.value.contentKey)
        assertTrue(host.snapshot.value.title.isEmpty())
        assertFalse(host.snapshot.value.playWhenReady)
        assertTrue(engine.pauseCount > 0)
        host.release()
    }

    @Test
    fun `duck multiplier scales user volume and restores it on gain`() {
        val engine = FakeSessionEngine()
        val host = newHost(engine, FakeFocusController())

        host.load(1L, PlayableMedia.Progressive("https://cdn.example.com/a.m4s", null), 0L, true)
        host.setVolume(1L, 0.5f)
        assertEquals(0.5f, engine.volume, 0.0001f)

        host.applyFocusVolumeMultiplier(0.2f)
        assertEquals(0.1f, engine.volume, 0.0001f)

        host.setVolume(1L, 0.8f)
        assertEquals(0.16f, engine.volume, 0.0001f)

        host.applyFocusVolumeMultiplier(1f)
        assertEquals(0.8f, engine.volume, 0.0001f)
        host.release()
    }

    @Test
    fun `task removal keeps active or buffering playback and stops paused sessions`() {
        var stopped = 0
        val engine = FakeSessionEngine()
        val focus = FakeFocusController()
        val host = newHost(engine, focus) { stopped++ }
        val media = PlayableMedia.Progressive("https://cdn.example.com/a.m4s", null)

        host.load(1L, media, 0L, true)
        engine.becomeReady(60_000L, playWhenReady = true)
        idleMainLooper()
        host.onTaskRemoved()
        assertEquals(0, stopped)
        assertTrue(host.snapshot.value.hasMedia)

        host.load(1L, media, 0L, true)
        assertEquals(0, stopped)
        host.onTaskRemoved()
        assertEquals(0, stopped)
        assertTrue(host.snapshot.value.hasMedia)

        engine.becomeReady(60_000L, playWhenReady = true)
        idleMainLooper()
        host.pause(1L)
        assertFalse(host.snapshot.value.playWhenReady)
        host.onTaskRemoved()

        assertEquals(1, stopped)
        assertFalse(host.snapshot.value.hasMedia)
        host.release()
    }

    @Test
    fun `engine end and error notify focus and snapshot stops advertising play`() {
        val engine = FakeSessionEngine()
        val focus = FakeFocusController()
        val host = newHost(engine, focus)

        host.load(1L, PlayableMedia.Progressive("https://cdn.example.com/a.m4s", null), 0L, true)
        engine.becomeReady(60_000L, playWhenReady = true)
        idleMainLooper()
        engine.end()
        idleMainLooper()

        assertEquals(1, focus.ended)
        assertFalse(host.snapshot.value.playWhenReady)
        assertEquals(PlayerState.Ended(60_000L), host.snapshot.value.state)

        host.load(1L, PlayableMedia.Progressive("https://cdn.example.com/b.m4s", null), 0L, true)
        engine.fail(AppError.Media(403, MediaErrorKind.Region))
        idleMainLooper()

        assertEquals(2, focus.ended)
        assertFalse(host.snapshot.value.playWhenReady)
        host.release()
        assertEquals(1, focus.releases)
    }

    @Test
    fun `metadata update writes underlying media item and triggers metadata changed event`() {
        val engine = FakeSessionEngine()
        val player = newPlayer()
        val host = Media3PlaybackSessionHost(engine, player, onStopped = {})
        var metadataEvents = 0
        player.addListener(object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                metadataEvents++
            }
        })
        player.setMediaItem(MediaItem.fromUri("https://cdn.example.com/video.m4s"))
        idleMainLooper()

        host.updateMetadata(
            1L,
            PlaybackSessionMetadata(
                contentKey = "video:BV1test:11",
                title = "初始标题",
                subtitle = "UP主 · P1",
                artworkUri = "https://i0.hdslb.com/cover.jpg",
            ),
        )
        idleMainLooper()

        assertEquals("初始标题", player.mediaMetadata.title)
        assertEquals(Uri.parse("https://i0.hdslb.com/cover.jpg"), player.mediaMetadata.artworkUri)
        assertTrue(metadataEvents > 0)

        val eventsAfterFirst = metadataEvents
        host.updateMetadata(
            1L,
            PlaybackSessionMetadata(
                contentKey = "video:BV1test:11",
                title = "新标题",
                subtitle = "UP主 · P1",
                artworkUri = null,
            ),
        )
        idleMainLooper()

        assertEquals("新标题", player.mediaMetadata.title)
        assertTrue(metadataEvents > eventsAfterFirst)
        host.release()
    }

    private class FakeFocusController : PlaybackFocusController {
        var callbacks: PlaybackFocusCallbacks? = null
        var grant: Boolean = true
        var requests: Int = 0
        var ended: Int = 0
        var releases: Int = 0

        override fun requestFocusForPlay(): Boolean {
            requests++
            if (grant) return true
            callbacks?.pauseForFocusLoss()
            return false
        }

        override fun onUserPause() {
            callbacks?.pauseForFocusLoss()
        }

        override fun onPlaybackEnded() {
            ended++
            callbacks?.applyFocusVolumeMultiplier(1f)
        }

        override fun onBecomingNoisy() {
            callbacks?.pauseForFocusLoss()
        }

        override fun release() {
            releases++
        }
    }

    private class FakeSessionEngine : PlayerEngine {
        override val isPlaying = MutableStateFlow(false)
        override val state = MutableStateFlow<PlayerState>(PlayerState.Idle)
        override val positionMs = MutableStateFlow(0L)
        override var durationMs: Long = 0L
            private set
        var loadCount: Int = 0
            private set
        var playCount: Int = 0
            private set
        var pauseCount: Int = 0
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

        override fun currentPositionMs(): Long = positionMs.value

        override fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) {
            loadCount++
            loadedMedia = media
            loadedStart = startPositionMs
            loadedPlayWhenReady = playWhenReady
            positionMs.value = startPositionMs
            state.value = PlayerState.Preparing
        }

        override fun play() {
            playCount++
            isPlaying.value = true
            val ready = state.value as? PlayerState.Ready
            if (ready != null) {
                state.value = ready.copy(playWhenReady = true, isPlaying = true)
            }
        }

        override fun pause() {
            pauseCount++
            isPlaying.value = false
            val ready = state.value as? PlayerState.Ready
            if (ready != null) {
                state.value = ready.copy(playWhenReady = false, isPlaying = false)
            }
        }

        override fun seekTo(positionMs: Long) {
            this.positionMs.value = positionMs
        }

        override fun setSpeed(speed: Float) {
            this.speed = speed
            val ready = state.value as? PlayerState.Ready
            if (ready != null) {
                state.value = ready.copy(speed = speed)
            }
        }

        override fun setVolume(volume: Float) {
            this.volume = volume
        }

        override fun release() {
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

        fun end() {
            isPlaying.value = false
            state.value = PlayerState.Ended(durationMs)
        }

        fun fail(error: AppError) {
            isPlaying.value = false
            state.value = PlayerState.Error(error)
        }
    }
}
