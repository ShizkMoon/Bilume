package app.bilume.feature.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerControlsAutoHideTest {

    @Test
    fun `paused playback never starts the auto hide timer`() {
        assertFalse(
            shouldAutoHidePlayerControls(
                controlsVisible = true,
                isPlaying = false,
                isBuffering = false,
                anyHoldRequest = false,
            ),
        )
    }

    @Test
    fun `buffering never starts the auto hide timer even while playing`() {
        assertFalse(
            shouldAutoHidePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = true,
                anyHoldRequest = false,
            ),
        )
    }

    @Test
    fun `playing without holds auto hides visible controls`() {
        assertTrue(
            shouldAutoHidePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = false,
                anyHoldRequest = false,
            ),
        )
    }

    @Test
    fun `hidden controls do not schedule another hide`() {
        assertFalse(
            shouldAutoHidePlayerControls(
                controlsVisible = false,
                isPlaying = true,
                isBuffering = false,
                anyHoldRequest = false,
            ),
        )
    }

    @Test
    fun `menu panel drag focus hover and touch exploration holds keep controls visible`() {
        assertFalse(
            shouldAutoHidePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = false,
                anyHoldRequest = true,
            ),
        )
    }
}
