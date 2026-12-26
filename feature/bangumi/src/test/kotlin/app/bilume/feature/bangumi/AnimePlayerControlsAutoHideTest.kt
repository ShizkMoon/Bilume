package app.bilume.feature.bangumi

import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AnimePlayerControlsAutoHideTest {
    @Test
    fun `paused player keeps controls visible`() {
        assertFalse(
            shouldAutoHideAnimePlayerControls(
                controlsVisible = true,
                isPlaying = false,
                isBuffering = false,
                isHolding = false,
            ),
        )
    }

    @Test
    fun `buffering player keeps controls visible`() {
        assertFalse(
            shouldAutoHideAnimePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = true,
                isHolding = false,
            ),
        )
    }

    @Test
    fun `hidden controls never auto hide`() {
        assertFalse(
            shouldAutoHideAnimePlayerControls(
                controlsVisible = false,
                isPlaying = true,
                isBuffering = false,
                isHolding = false,
            ),
        )
    }

    @Test
    fun `holding control prevents auto hide`() {
        assertFalse(
            shouldAutoHideAnimePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = false,
                isHolding = true,
            ),
        )
    }

    @Test
    fun `playing with visible controls auto hides after idle`() {
        assertTrue(
            shouldAutoHideAnimePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = false,
                isHolding = false,
            ),
        )
    }

    @Test
    fun `focused controls prevent auto hide`() {
        assertFalse(
            shouldAutoHideAnimePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = false,
                isHolding = false,
                controlsFocusActive = true,
            ),
        )
    }

    @Test
    fun `touch exploration prevents auto hide`() {
        assertFalse(
            shouldAutoHideAnimePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = false,
                isHolding = false,
                touchExplorationActive = true,
            ),
        )
    }

    @Test
    fun `hovering controls prevent auto hide`() {
        assertFalse(
            shouldAutoHideAnimePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = false,
                isHolding = false,
                hoveringControls = true,
            ),
        )
    }

    @Test
    fun `open menu prevents auto hide`() {
        assertFalse(
            shouldAutoHideAnimePlayerControls(
                controlsVisible = true,
                isPlaying = true,
                isBuffering = false,
                isHolding = false,
                menuOpen = true,
            ),
        )
    }
}
