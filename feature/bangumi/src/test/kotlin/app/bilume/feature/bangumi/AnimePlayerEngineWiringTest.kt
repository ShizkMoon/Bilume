package app.bilume.feature.bangumi

import app.bilume.core.player.PlayerEngine
import app.bilume.core.player.PlayerState
import app.bilume.core.player.PlayableMedia
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import kotlin.test.assertSame

class AnimePlayerEngineWiringTest {

    @Test
    fun `shared player engine factory is used when provided`() {
        val sharedEngine = RecordingPlayerEngine()
        val fallbackEngine = RecordingPlayerEngine()

        val created = createAnimePlayerEngine(
            sharedFactory = { sharedEngine },
            fallback = { fallbackEngine },
        )

        assertSame(sharedEngine, created)
    }

    @Test
    fun `fallback factory is used when shared factory is absent`() {
        val fallbackEngine = RecordingPlayerEngine()

        val created = createAnimePlayerEngine(
            sharedFactory = null,
            fallback = { fallbackEngine },
        )

        assertSame(fallbackEngine, created)
    }

    private class RecordingPlayerEngine : PlayerEngine {
        override val state = MutableStateFlow<PlayerState>(PlayerState.Idle)
        override val positionMs = MutableStateFlow(0L)
        override val isPlaying = MutableStateFlow(false)
        override val durationMs: Long = 0L

        override fun load(media: PlayableMedia, startPositionMs: Long, playWhenReady: Boolean) = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun release() = Unit
        override fun currentPositionMs(): Long = 0L
    }
}
