package app.bilume.core.player.media3

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.common.AppError
import app.bilume.core.player.PlayableMedia
import app.bilume.core.player.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Media3PlayerEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun newEngine(): Media3PlayerEngine = Media3PlayerEngine(
        context = context,
        cacheDirectory = tempFolder.newFolder(),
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
}
