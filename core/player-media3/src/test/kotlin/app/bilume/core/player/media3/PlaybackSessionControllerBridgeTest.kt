package app.bilume.core.player.media3

import android.content.Context
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.common.AppError
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlaybackSessionMetadata
import app.bilume.core.player.PlaybackSessionSnapshot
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
class PlaybackSessionControllerBridgeTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private var player: ExoPlayer? = null

    @After
    fun tearDown() {
        player?.release()
    }

    private fun idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `commands queue before host attachment and preserve order`() {
        val host = FakeHost()
        val proxy = PlaybackSessionPlayerEngine(ownerId = 7L, broker = PlaybackSessionBroker)
        val media = PlayableMedia.Progressive("https://cdn.example.com/a.m4s", null)
        val metadata = PlaybackSessionMetadata("video:BV1:1", "标题", "副标题", null)

        proxy.load(media, 2_000L, true)
        proxy.play()
        proxy.pause()
        proxy.seekTo(3_000L)
        proxy.setSpeed(1.5f)
        proxy.setVolume(0.4f)
        proxy.updateSessionMetadata(metadata)
        proxy.adoptSession()
        proxy.stopSession()
        assertTrue(host.calls.isEmpty())

        proxy.attachHost(host)

        assertEquals(
            listOf(
                "load:7:2000:true",
                "play:7",
                "pause:7",
                "seek:7:3000",
                "speed:7:1.5",
                "volume:7:0.4",
                "metadata:7:video:BV1:1",
                "adopt:7",
                "stop:7",
            ),
            host.calls,
        )
        proxy.release()
    }

    @Test
    fun `proxy syncs state position snapshot and surface from the host`() {
        val host = FakeHost()
        val proxy = PlaybackSessionPlayerEngine(ownerId = 9L, broker = PlaybackSessionBroker)
        proxy.attachHost(host)
        val exo = ExoPlayer.Builder(context).build().also { player = it }

        host.state.value = PlayerState.Ready(50_000L, true, true, false, 1.25f)
        host.positionMs.value = 4_500L
        host.isPlaying.value = true
        host.snapshot.value = PlaybackSessionSnapshot(
            hasMedia = true,
            contentKey = "video:BV1:2",
            title = "标题",
            positionMs = 4_500L,
            durationMs = 50_000L,
            state = host.state.value,
            speed = 1.25f,
            playWhenReady = true,
        )
        host.currentPosition = 4_500L
        host.surfacePlayer.value = exo
        idleMainLooper()

        assertEquals(host.state.value, proxy.state.value)
        assertEquals(4_500L, proxy.positionMs.value)
        assertTrue(proxy.isPlaying.value)
        assertEquals("video:BV1:2", proxy.sessionSnapshot.value.contentKey)
        assertEquals(exo, proxy.media3PlayerForSurface)
        assertEquals(exo, proxy.media3PlayerSurfaceFlow.value)
        assertEquals(4_500L, proxy.currentPositionMs())

        host.currentPosition = 6_600L
        assertEquals(6_600L, proxy.currentPositionMs())

        proxy.attach()
        assertTrue(proxy.isAttached)
        proxy.detach()
        assertFalse(proxy.isAttached)
        proxy.release()
        assertTrue(proxy.state.value is PlayerState.Released)
        assertNull(proxy.media3PlayerForSurface)
        assertTrue(host.calls.isEmpty())
    }

    @Test
    fun `release detaches without stopping the host and ignores later commands`() {
        val host = FakeHost()
        val proxy = PlaybackSessionPlayerEngine(ownerId = 3L, broker = PlaybackSessionBroker)
        proxy.attachHost(host)
        proxy.load(PlayableMedia.Progressive("https://cdn.example.com/a.m4s", null), 0L, true)
        proxy.release()
        proxy.release()
        proxy.play()
        proxy.seekTo(9_000L)
        proxy.stopSession()

        assertEquals(listOf("load:3:0:true"), host.calls)
        assertTrue(proxy.isReleased)
        assertTrue(proxy.state.value is PlayerState.Released)
    }

    @Test
    fun `host stop marks proxy released and host loss keeps last state until release`() {
        val host = FakeHost()
        val proxy = PlaybackSessionPlayerEngine(ownerId = 4L, broker = PlaybackSessionBroker)
        proxy.attachHost(host)
        host.snapshot.value = PlaybackSessionSnapshot(hasMedia = true, contentKey = "video:BV1:3")
        idleMainLooper()
        proxy.onHostStopped()
        assertTrue(proxy.isReleased)
        assertTrue(proxy.state.value is PlayerState.Released)
        assertNull(proxy.media3PlayerForSurface)

        val second = PlaybackSessionPlayerEngine(ownerId = 5L, broker = PlaybackSessionBroker)
        second.attachHost(FakeHost())
        second.onHostLost()
        assertFalse(second.isReleased)
        assertTrue(second.state.value is PlayerState.Released)
        second.release()
    }

    private class FakeHost : PlaybackSessionHost {
        override val state = MutableStateFlow<PlayerState>(PlayerState.Idle)
        override val positionMs = MutableStateFlow(0L)
        override val isPlaying = MutableStateFlow(false)
        override val snapshot = MutableStateFlow(PlaybackSessionSnapshot())
        override val surfacePlayer = MutableStateFlow<Player?>(null)
        val calls = mutableListOf<String>()
        var currentPosition: Long = 0L

        override fun load(clientId: Long, media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) {
            calls += "load:$clientId:$startPositionMs:$playWhenReady"
        }

        override fun play(clientId: Long) {
            calls += "play:$clientId"
        }

        override fun pause(clientId: Long) {
            calls += "pause:$clientId"
        }

        override fun seekTo(clientId: Long, positionMs: Long) {
            calls += "seek:$clientId:$positionMs"
        }

        override fun setSpeed(clientId: Long, speed: Float) {
            calls += "speed:$clientId:$speed"
        }

        override fun setVolume(clientId: Long, volume: Float) {
            calls += "volume:$clientId:$volume"
        }

        override fun updateMetadata(clientId: Long, metadata: PlaybackSessionMetadata) {
            calls += "metadata:$clientId:${metadata.contentKey}"
        }

        override fun adoptSession(clientId: Long) {
            calls += "adopt:$clientId"
        }

        override fun stopSession(clientId: Long) {
            calls += "stop:$clientId"
        }

        override fun currentPositionMs(): Long = currentPosition

        override fun onTaskRemoved() {
            calls += "taskRemoved"
        }

        override fun release() {
            calls += "release"
        }
    }
}
