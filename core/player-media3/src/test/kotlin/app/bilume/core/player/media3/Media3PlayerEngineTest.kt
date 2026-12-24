package app.bilume.core.player.media3

import android.content.Context
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.common.AppError
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Media3PlayerEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun newEngine(io: Media3Io = DirectMedia3Io): Media3PlayerEngine =
        Media3PlayerEngine(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = null,
            cacheDirectory = tempFolder.newFolder(),
            io = io,
        )

    @Test
    fun `new engine is idle and surface attach does not play or release`() {
        val engine = newEngine()

        assertTrue(engine.state.value is PlayerState.Idle)
        assertEquals(0L, engine.positionMs.value)
        assertFalse(engine.isPlaying.value)
        assertEquals(0L, engine.durationMs)
        assertFalse(engine.isAttached)
        assertEquals(engine, engine.engine)

        engine.attach()
        assertTrue(engine.isAttached)
        engine.detach()
        assertFalse(engine.isAttached)
        assertTrue(engine.state.value is PlayerState.Idle)

        engine.release()
        assertTrue(engine.state.value is PlayerState.Released)
        assertFalse(engine.isAttached)
    }

    @Test
    fun `release is idempotent and later commands are ignored`() {
        val engine = newEngine()

        engine.release()
        engine.release()
        engine.play()
        engine.pause()
        engine.seekTo(5_000L)
        engine.setSpeed(1.5f)
        engine.setVolume(0.5f)
        engine.load(PlayableMedia.Unavailable(AppError.Timeout), 1_000L, true)

        assertTrue(engine.state.value is PlayerState.Released)
        assertFalse(engine.isPlaying.value)
        assertEquals(0L, engine.currentPositionMs())
        assertFalse(engine.isAttached)
        engine.attach()
        assertFalse(engine.isAttached)
    }

    @Test
    fun `controls on idle engine are safe and keep idle state`() {
        val engine = newEngine()

        engine.play()
        engine.play()
        engine.pause()
        engine.pause()
        engine.seekTo(-5_000L)
        engine.setSpeed(0f)
        engine.setSpeed(Float.NaN)
        engine.setSpeed(1.25f)
        engine.setVolume(-1f)
        engine.setVolume(2f)
        engine.setVolume(Float.NaN)

        assertTrue(engine.state.value is PlayerState.Idle)
        assertFalse(engine.isPlaying.value)
        assertEquals(0L, engine.positionMs.value)
        engine.release()
        assertTrue(engine.state.value is PlayerState.Released)
    }

    @Test
    fun `blank progressive source fails with manifest error`() {
        val engine = newEngine()

        engine.load(PlayableMedia.Progressive(videoUrl = "", audioUrl = null), 800L, false)

        assertEquals(PlayerState.Error(Media3ErrorMapper.manifestError()), engine.state.value)
        assertEquals(800L, engine.positionMs.value)
        assertFalse(engine.isPlaying.value)
        engine.release()
    }

    @Test
    fun `blank hls source fails with manifest error`() {
        val engine = newEngine()

        engine.load(
            PlayableMedia.Hls(url = "", headers = mapOf("Referer" to "https://example.com/")),
            900L,
            false,
        )

        assertEquals(PlayerState.Error(Media3ErrorMapper.manifestError()), engine.state.value)
        assertEquals(900L, engine.positionMs.value)
        assertFalse(engine.isPlaying.value)
        engine.release()
    }

    @Test
    fun `hls source with headers enters preparing and can be released`() {
        val engine = newEngine()

        engine.load(
            PlayableMedia.Hls(
                url = "https://cdn.example.com/master.m3u8",
                headers = mapOf("Referer" to "https://example.com/"),
            ),
            0L,
            false,
        )
        assertTrue(engine.state.value is PlayerState.Preparing)
        engine.release()
        assertEquals(PlayerState.Released, engine.state.value)
    }

    @Test
    fun `progressive source with headers enters preparing and can be released`() {
        val engine = newEngine()

        engine.load(
            PlayableMedia.Progressive(
                videoUrl = "https://cdn.example.com/v.mp4",
                audioUrl = "https://cdn.example.com/a.mp4",
                headers = mapOf("Referer" to "https://example.com/"),
            ),
            0L,
            false,
        )
        assertTrue(engine.state.value is PlayerState.Preparing)
        engine.release()
        assertEquals(PlayerState.Released, engine.state.value)
    }

    @Test
    fun `unavailable media enters error state with requested start position`() {
        val engine = newEngine()
        val error = AppError.Http(403)

        engine.load(
            media = PlayableMedia.Unavailable(error),
            startPositionMs = 1_200L,
            playWhenReady = true,
        )

        assertEquals(PlayerState.Error(error), engine.state.value)
        assertFalse(engine.isPlaying.value)
        assertEquals(1_200L, engine.positionMs.value)
        assertEquals(1_200L, engine.currentPositionMs())
        assertEquals(0L, engine.durationMs)

        engine.release()
        assertEquals(PlayerState.Released, engine.state.value)
    }

    @Test
    fun `loading another unavailable media replaces the error`() {
        val engine = newEngine()
        val first = AppError.Http(500)
        val second = AppError.Media(2_000_000_001, app.bilume.core.common.MediaErrorKind.Region)

        engine.load(PlayableMedia.Unavailable(first), 0L, false)
        engine.load(PlayableMedia.Unavailable(second), 4_000L, false)

        assertEquals(PlayerState.Error(second), engine.state.value)
        assertEquals(4_000L, engine.positionMs.value)
        engine.release()
    }

    @Test
    fun `engine construction schedules cache init on io instead of running it inline`() {
        val io = ManualMedia3Io()
        val engine = newEngine(io)

        assertEquals(1, io.pendingCount)
        engine.load(
            PlayableMedia.Hls(url = "https://cdn.example.com/master.m3u8"),
            0L,
            false,
        )
        assertTrue(engine.state.value is PlayerState.Preparing)

        engine.release()
        io.runAll()
        assertTrue(engine.state.value is PlayerState.Released)
    }

    @Test
    fun `dash manifest write runs on io and completes pending prepare`() {
        val io = ManualMedia3Io()
        val engine = newEngine(io)
        val key = "dash-async-${System.nanoTime()}"
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
              <Period id="0" />
            </MPD>
        """.trimIndent()
        val manifestFile = File(
            File(context.cacheDir, Media3PlayerConfig.DEFAULT_MANIFEST_DIRECTORY_NAME),
            "$key.mpd",
        )

        engine.load(PlayableMedia.Dash(manifestXml = xml, cacheKey = key), 0L, false)
        assertFalse(manifestFile.exists())
        assertTrue(engine.state.value is PlayerState.Preparing)

        io.runAll()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(manifestFile.isFile)
        assertEquals(xml, manifestFile.readText())
        manifestFile.delete()
        engine.release()
    }

    @Test
    fun `dash uri manifest inspection is queued on io before applying`() {
        val io = ManualMedia3Io()
        val engine = newEngine(io)

        engine.load(
            PlayableMedia.Dash(
                manifestXml = "https://cdn.example.com/dash/manifest.mpd",
                cacheKey = "dash-uri-${System.nanoTime()}",
            ),
            0L,
            false,
        )

        assertTrue(engine.state.value is PlayerState.Preparing)
        // 缓存初始化 1 个任务 + DASH inspect/apply 1 个任务；解析不在主线程同步执行。
        assertEquals(2, io.pendingCount)
        engine.release()
        io.runAll()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `blank dash manifest fails asynchronously on io`() {
        val io = ManualMedia3Io()
        val engine = newEngine(io)

        engine.load(
            PlayableMedia.Dash(manifestXml = "  ", cacheKey = "dash-blank-${System.nanoTime()}"),
            0L,
            false,
        )

        assertTrue(engine.state.value is PlayerState.Preparing)
        assertEquals(2, io.pendingCount)
        io.runAll()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(PlayerState.Error(Media3ErrorMapper.manifestError()), engine.state.value)
        engine.release()
    }

    @Test
    fun `stale dash manifest completion does not override a newer load`() {
        val io = ManualMedia3Io()
        val engine = newEngine(io)
        val key = "dash-stale-${System.nanoTime()}"
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
              <Period id="0" />
            </MPD>
        """.trimIndent()
        val manifestFile = File(
            File(context.cacheDir, Media3PlayerConfig.DEFAULT_MANIFEST_DIRECTORY_NAME),
            "$key.mpd",
        )
        val error = AppError.Http(503)

        engine.load(PlayableMedia.Dash(manifestXml = xml, cacheKey = key), 0L, false)
        engine.load(PlayableMedia.Unavailable(error), 1_500L, false)
        assertEquals(PlayerState.Error(error), engine.state.value)

        io.runAll()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(PlayerState.Error(error), engine.state.value)
        assertEquals(1_500L, engine.positionMs.value)
        manifestFile.delete()
        engine.release()
    }
    @Test
    fun `player error stops and clears media and allows reload`() {
        val engine = newEngine()
        engine.load(
            PlayableMedia.Progressive(videoUrl = "https://cdn.example.com/old.mp4", audioUrl = null),
            10_000L,
            true,
        )
        assertTrue(engine.state.value is PlayerState.Preparing)

        val exception = PlaybackException(
            "decoder failed",
            null,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )
        engine.handlePlayerError(exception)

        assertEquals(PlayerState.Error(Media3ErrorMapper.map(exception)), engine.state.value)
        val player = requireNotNull(engine.media3PlayerForSurface)
        assertEquals(0, player.mediaItemCount)
        assertTrue(player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED)
        assertFalse(engine.isPlaying.value)

        engine.play()
        assertTrue(engine.state.value is PlayerState.Error)

        engine.load(
            PlayableMedia.Progressive(videoUrl = "https://cdn.example.com/new.mp4", audioUrl = null),
            0L,
            true,
        )
        assertTrue(engine.state.value is PlayerState.Preparing)
        assertEquals(0L, engine.positionMs.value)
        engine.release()
    }
}

private object DirectMedia3Io : Media3Io {
    override fun submit(task: Runnable) {
        task.run()
    }

    override fun shutdown() = Unit
}

private class ManualMedia3Io : Media3Io {
    private val tasks = ArrayDeque<Runnable>()
    private var closed = false

    val pendingCount: Int
        get() = tasks.size

    override fun submit(task: Runnable) {
        check(!closed) { "ManualMedia3Io is shut down" }
        tasks.addLast(task)
    }

    override fun shutdown() {
        closed = true
    }

    fun runAll() {
        while (tasks.isNotEmpty()) {
            tasks.removeFirst().run()
        }
    }

}
