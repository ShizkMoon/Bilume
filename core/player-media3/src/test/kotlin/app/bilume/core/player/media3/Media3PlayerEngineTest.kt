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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Media3PlayerEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun newEngine(
        io: Media3Io = DirectMedia3Io,
        manifestIo: Media3Io = DirectMedia3Io,
    ): Media3PlayerEngine =
        Media3PlayerEngine(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = null,
            cacheDirectory = tempFolder.newFolder(),
            io = io,
            manifestIo = manifestIo,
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
    fun `dash manifest write runs on manifest io and completes pending prepare`() {
        val io = ManualMedia3Io()
        val manifestIo = ManualMedia3Io()
        val engine = newEngine(io, manifestIo)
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
        assertEquals(1, io.pendingCount)
        assertEquals(1, manifestIo.pendingCount)
        assertFalse(manifestFile.exists())
        assertTrue(engine.state.value is PlayerState.Preparing)

        // 缓存初始化先跑完也不会写清单；清单仍待独立 executor 执行。
        io.runAll()
        assertFalse(manifestFile.exists())
        manifestIo.runAll()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(manifestFile.isFile)
        assertEquals(xml, manifestFile.readText())
        val player = requireNotNull(engine.media3PlayerForSurface)
        assertEquals(1, player.mediaItemCount)
        manifestFile.delete()
        engine.release()
    }

    @Test
    fun `dash uri manifest inspection is queued on manifest io before applying`() {
        val io = ManualMedia3Io()
        val manifestIo = ManualMedia3Io()
        val engine = newEngine(io, manifestIo)

        engine.load(
            PlayableMedia.Dash(
                manifestXml = "https://cdn.example.com/dash/manifest.mpd",
                cacheKey = "dash-uri-${System.nanoTime()}",
            ),
            0L,
            false,
        )

        assertTrue(engine.state.value is PlayerState.Preparing)
        // 缓存初始化在 cache io，DASH inspect/apply 在独立的 manifest io；解析不在主线程同步执行。
        assertEquals(1, io.pendingCount)
        assertEquals(1, manifestIo.pendingCount)
        manifestIo.runAll()
        shadowOf(Looper.getMainLooper()).idle()
        engine.release()
        io.runAll()
    }

    @Test
    fun `blank dash manifest fails asynchronously on manifest io`() {
        val io = ManualMedia3Io()
        val manifestIo = ManualMedia3Io()
        val engine = newEngine(io, manifestIo)

        engine.load(
            PlayableMedia.Dash(manifestXml = "  ", cacheKey = "dash-blank-${System.nanoTime()}"),
            0L,
            false,
        )

        assertTrue(engine.state.value is PlayerState.Preparing)
        assertEquals(1, io.pendingCount)
        assertEquals(1, manifestIo.pendingCount)
        manifestIo.runAll()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(PlayerState.Error(Media3ErrorMapper.manifestError()), engine.state.value)
        engine.release()
        io.runAll()
    }

    @Test
    fun `stale dash manifest completion does not override a newer load`() {
        val io = ManualMedia3Io()
        val manifestIo = ManualMedia3Io()
        val engine = newEngine(io, manifestIo)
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

        manifestIo.runAll()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(PlayerState.Error(error), engine.state.value)
        assertEquals(1_500L, engine.positionMs.value)
        manifestFile.delete()
        engine.release()
        io.runAll()
    }

    @Test
    fun `blocked cache initialization does not block dash inspect write apply and prepare`() {
        val directory = tempFolder.newFolder("blocked-cache")
        val cacheIo = Media3Io.create()
        val manifestIo = ManualMedia3Io()
        val initStarted = CountDownLatch(1)
        val releaseInit = CountDownLatch(1)
        val initFinished = CountDownLatch(1)
        val blockingLease = Media3CacheRegistry.acquire(directory, cacheIo) {
            initStarted.countDown()
            releaseInit.await(5, TimeUnit.SECONDS)
            initFinished.countDown()
            null
        }
        val engine = Media3PlayerEngine(
            context = context,
            config = Media3PlayerConfig(),
            cdnClient = null,
            cacheDirectory = directory,
            io = cacheIo,
            manifestIo = manifestIo,
        )
        val key = "dash-blocked-${System.nanoTime()}"
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
              <Period id="0" />
            </MPD>
        """.trimIndent()
        val manifestFile = File(
            File(context.cacheDir, Media3PlayerConfig.DEFAULT_MANIFEST_DIRECTORY_NAME),
            "$key.mpd",
        )
        try {
            assertTrue(initStarted.await(5, TimeUnit.SECONDS))

            engine.load(PlayableMedia.Dash(manifestXml = xml, cacheKey = key), 0L, false)
            assertTrue(engine.state.value is PlayerState.Preparing)
            assertEquals(1, manifestIo.pendingCount)

            // 缓存初始化仍阻塞在 latch 上时，清单 inspect/write 与 applySource/prepare 全部完成。
            manifestIo.runAll()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1L, releaseInit.count)
            assertTrue(manifestFile.isFile)
            assertEquals(xml, manifestFile.readText())
            val player = requireNotNull(engine.media3PlayerForSurface)
            assertEquals(1, player.mediaItemCount)
        } finally {
            releaseInit.countDown()
            assertTrue(initFinished.await(5, TimeUnit.SECONDS))
            manifestFile.delete()
            engine.release()
            blockingLease.release(cacheIo)
            manifestIo.runAll()
        }
    }

    @Test
    fun `release shuts down cache and manifest executors`() {
        val io = ManualMedia3Io()
        val manifestIo = ManualMedia3Io()
        val engine = newEngine(io, manifestIo)

        engine.release()
        io.runAll()

        assertTrue(io.isShutdown)
        assertTrue(manifestIo.isShutdown)
        var rejected = false
        try {
            manifestIo.submit {}
        } catch (_: RejectedExecutionException) {
            rejected = true
        }
        assertTrue(rejected)
    }
    @Test
    fun `real media3 io runs queued tasks and rejects submit after shutdown`() {
        listOf(
            "cache" to Media3Io.create(),
            "manifest" to Media3Io.createManifest(),
        ).forEach { (name, io) ->
            val firstStarted = CountDownLatch(1)
            val releaseFirst = CountDownLatch(1)
            val queuedRan = CountDownLatch(1)
            try {
                io.submit {
                    firstStarted.countDown()
                    releaseFirst.await(5, TimeUnit.SECONDS)
                }
                assertTrue("$name first task should start", firstStarted.await(5, TimeUnit.SECONDS))
                io.submit { queuedRan.countDown() }
                io.shutdown()

                var rejected = false
                try {
                    io.submit {}
                } catch (_: RejectedExecutionException) {
                    rejected = true
                }
                assertTrue("$name submit after shutdown should reject", rejected)

                releaseFirst.countDown()
                assertTrue("$name queued task should run", queuedRan.await(5, TimeUnit.SECONDS))
            } finally {
                releaseFirst.countDown()
                io.shutdown()
            }
        }
    }

    @Test
    fun `dash load falls back to progressive when manifest io is already shut down`() {
        val cacheIo = Media3Io.create()
        val manifestIo = Media3Io.createManifest()
        manifestIo.shutdown()
        val engine = newEngine(cacheIo, manifestIo)
        try {
            engine.load(
                PlayableMedia.Dash(
                    manifestXml = "<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" type=\"static\"/>",
                    cacheKey = "dash-rejected-${System.nanoTime()}",
                    fallback = PlayableMedia.Progressive(
                        videoUrl = "https://cdn.example.com/fallback.mp4",
                        audioUrl = null,
                    ),
                ),
                0L,
                false,
            )
            shadowOf(Looper.getMainLooper()).idle()

            val player = requireNotNull(engine.media3PlayerForSurface)
            assertEquals(1, player.mediaItemCount)
            assertTrue(engine.state.value is PlayerState.Preparing)
        } finally {
            engine.release()
            cacheIo.shutdown()
        }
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

    val isShutdown: Boolean
        get() = closed

    override fun submit(task: Runnable) {
        if (closed) throw RejectedExecutionException("ManualMedia3Io is shut down")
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
