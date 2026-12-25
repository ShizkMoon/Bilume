package app.bilume.feature.video

import app.bilume.core.common.AppError
import app.bilume.core.player.PlayerState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerCoverPolicyTest {
    @Test
    fun `cover is visible before first frame and hidden after ready video dimensions`() {
        assertTrue(shouldShowPlayerCover(PlayerState.Idle, firstFrameSeen = false, inPip = false))
        assertTrue(shouldShowPlayerCover(PlayerState.Preparing, firstFrameSeen = false, inPip = false))
        assertFalse(shouldShowPlayerCover(PlayerState.Preparing, firstFrameSeen = true, inPip = false))
    }

    @Test
    fun `first frame requires reported video dimensions for ready state`() {
        val audioOnly = PlayerState.Ready(
            durationMs = 180_000L,
            playWhenReady = true,
            isPlaying = true,
            isBuffering = false,
            speed = 1f,
        )
        val video = audioOnly.copy(videoWidth = 1920, videoHeight = 1080)

        assertFalse(playerFirstFrameAvailable(audioOnly))
        assertTrue(shouldShowPlayerCover(audioOnly, firstFrameSeen = false, inPip = false))
        assertFalse(shouldShowPlayerCover(video, firstFrameSeen = false, inPip = false))
        assertTrue(playerFirstFrameAvailable(video))
        assertFalse(playerFirstFrameAvailable(PlayerState.Preparing))
        assertTrue(playerFirstFrameAvailable(PlayerState.Ended(180_000L)))
    }

    @Test
    fun `cover is hidden in pip and on playback failure`() {
        assertFalse(shouldShowPlayerCover(PlayerState.Preparing, firstFrameSeen = false, inPip = true))
        assertFalse(shouldShowPlayerCover(PlayerState.Error(AppError.Timeout), firstFrameSeen = false, inPip = false))
        assertFalse(shouldShowPlayerCover(PlayerState.Released, firstFrameSeen = false, inPip = false))
    }
}
