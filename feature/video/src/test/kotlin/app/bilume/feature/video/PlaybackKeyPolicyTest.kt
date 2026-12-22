package app.bilume.feature.video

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
}
