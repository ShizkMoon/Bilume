package app.bilume.feature.video

import androidx.compose.ui.input.key.Key
import app.bilume.core.designsystem.PlaybackKeyAction
import app.bilume.core.designsystem.PlaybackKeyCode
import app.bilume.core.designsystem.playbackKeyAction
import app.bilume.core.designsystem.playbackSeekPercentTarget
import app.bilume.core.designsystem.playbackSeekRelativeTarget
import app.bilume.core.designsystem.playbackShortcutAction
import app.bilume.core.designsystem.toBilumePlaybackKeyCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackKeyPolicyTest {

    @Test
    fun `space and k toggle play pause`() {
        assertEquals(PlaybackKeyAction.TogglePlayPause, playbackKeyAction(PlaybackKeyCode.Space))
        assertEquals(PlaybackKeyAction.TogglePlayPause, playbackKeyAction(PlaybackKeyCode.K))
    }

    @Test
    fun `seek keys map to five and ten second jumps`() {
        assertEquals(PlaybackKeyAction.SeekBackward5s, playbackKeyAction(PlaybackKeyCode.A))
        assertEquals(PlaybackKeyAction.SeekBackward5s, playbackKeyAction(PlaybackKeyCode.Left))
        assertEquals(PlaybackKeyAction.SeekForward5s, playbackKeyAction(PlaybackKeyCode.D))
        assertEquals(PlaybackKeyAction.SeekForward5s, playbackKeyAction(PlaybackKeyCode.Right))
        assertEquals(PlaybackKeyAction.SeekBackward10s, playbackKeyAction(PlaybackKeyCode.J))
        assertEquals(PlaybackKeyAction.SeekForward10s, playbackKeyAction(PlaybackKeyCode.L))
    }

    @Test
    fun `function keys map to fullscreen and replay`() {
        assertEquals(PlaybackKeyAction.ToggleFullscreen, playbackKeyAction(PlaybackKeyCode.F))
        assertEquals(PlaybackKeyAction.Replay, playbackKeyAction(PlaybackKeyCode.R))
    }

    @Test
    fun `digits seek to ten percent steps`() {
        val digits = listOf(
            PlaybackKeyCode.Digit0,
            PlaybackKeyCode.Digit1,
            PlaybackKeyCode.Digit2,
            PlaybackKeyCode.Digit3,
            PlaybackKeyCode.Digit4,
            PlaybackKeyCode.Digit5,
            PlaybackKeyCode.Digit6,
            PlaybackKeyCode.Digit7,
            PlaybackKeyCode.Digit8,
            PlaybackKeyCode.Digit9,
        )
        digits.forEachIndexed { index, code ->
            assertEquals(PlaybackKeyAction.SeekPercent(index * 10), playbackKeyAction(code))
        }
    }

    @Test
    fun `repeat ignores toggle actions but allows seeks`() {
        listOf(
            PlaybackKeyCode.Space,
            PlaybackKeyCode.K,
            PlaybackKeyCode.F,
            PlaybackKeyCode.R,
        ).forEach { code ->
            assertNull(playbackKeyAction(code, isRepeat = true))
        }
        listOf(
            PlaybackKeyCode.A,
            PlaybackKeyCode.Left,
            PlaybackKeyCode.D,
            PlaybackKeyCode.Right,
            PlaybackKeyCode.J,
            PlaybackKeyCode.L,
            PlaybackKeyCode.Digit5,
        ).forEach { code ->
            assertEquals(playbackKeyAction(code), playbackKeyAction(code, isRepeat = true))
        }
    }

    @Test
    fun `compose keys map to playback codes and enter stays with focused controls`() {
        assertEquals(PlaybackKeyCode.Space, Key.Spacebar.toBilumePlaybackKeyCode())
        assertEquals(PlaybackKeyCode.Left, Key.DirectionLeft.toBilumePlaybackKeyCode())
        assertEquals(PlaybackKeyCode.Right, Key.DirectionRight.toBilumePlaybackKeyCode())
        assertNull(Key.Enter.toBilumePlaybackKeyCode())
    }

    @Test
    fun `focused controls keep space and arrows while player shortcuts still work`() {
        assertNull(
            playbackShortcutAction(key = Key.Spacebar, focusInsideControls = true),
        )
        assertNull(
            playbackShortcutAction(key = Key.DirectionRight, focusInsideControls = true),
        )
        assertEquals(
            PlaybackKeyAction.TogglePlayPause,
            playbackShortcutAction(key = Key.Spacebar, focusInsideControls = false),
        )
        assertEquals(
            PlaybackKeyAction.SeekForward5s,
            playbackShortcutAction(key = Key.DirectionRight, focusInsideControls = false),
        )
        assertEquals(
            PlaybackKeyAction.SeekForward5s,
            playbackShortcutAction(key = Key.DirectionRight, isRepeat = true, focusInsideControls = false),
        )
        assertNull(playbackShortcutAction(key = Key.Enter))
    }

    @Test
    fun `seek targets stay inside media bounds and support percent jumps`() {
        assertEquals(0L, playbackSeekRelativeTarget(positionMs = 2_000L, deltaMs = -5_000L, durationMs = 60_000L))
        assertEquals(60_000L, playbackSeekRelativeTarget(positionMs = 58_000L, deltaMs = 5_000L, durationMs = 60_000L))
        assertEquals(15_000L, playbackSeekRelativeTarget(positionMs = 10_000L, deltaMs = 5_000L, durationMs = 60_000L))
        assertEquals(10_000L, playbackSeekRelativeTarget(positionMs = 10_000L, deltaMs = 5_000L, durationMs = 0L))
        assertEquals(30_000L, playbackSeekPercentTarget(percent = 50, durationMs = 60_000L))
        assertEquals(60_000L, playbackSeekPercentTarget(percent = 150, durationMs = 60_000L))
        assertEquals(0L, playbackSeekPercentTarget(percent = -10, durationMs = 60_000L))
    }
}
