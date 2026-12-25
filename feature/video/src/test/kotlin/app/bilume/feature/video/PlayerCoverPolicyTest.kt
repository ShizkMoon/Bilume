package app.bilume.feature.video

import app.bilume.core.common.AppError
import app.bilume.core.player.PlaybackQueueItem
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
    fun `switching cid ignores stale ready until the new playback item reports first frame`() {
        val ready = PlayerState.Ready(
            durationMs = 180_000L,
            playWhenReady = true,
            isPlaying = true,
            isBuffering = false,
            speed = 1f,
            videoWidth = 1920,
            videoHeight = 1080,
        )
        val oldItem = PlaybackQueueItem(bvid = "BVold", cid = 1001L, qn = 80, title = "old")
        val newItem = PlaybackQueueItem(bvid = "BVnew", cid = 1002L, qn = 80, title = "new")

        assertTrue(shouldMarkFirstFrameReady(ready, oldItem, 1001L, 80, playbackToken = 1L, firstFrameReadyToken = 0L))
        assertTrue(isFirstFrameSeen(playbackToken = 1L, firstFrameReadyToken = 1L))

        // 切到新分 P：旧项残留的 Ready/旧 playerItem 不能为新 token 确认首帧。
        assertFalse(shouldMarkFirstFrameReady(ready, oldItem, 1002L, 80, playbackToken = 2L, firstFrameReadyToken = 1L))
        assertFalse(isFirstFrameSeen(playbackToken = 2L, firstFrameReadyToken = 1L))

        assertTrue(shouldMarkFirstFrameReady(ready, newItem, 1002L, 80, playbackToken = 2L, firstFrameReadyToken = 1L))
        assertTrue(isFirstFrameSeen(playbackToken = 2L, firstFrameReadyToken = 2L))

        // 清晰度切换（同 cid 不同 qn）同样拒绝旧条目的 Ready。
        assertFalse(shouldMarkFirstFrameReady(ready, newItem, 1002L, 116, playbackToken = 3L, firstFrameReadyToken = 2L))
        assertFalse(shouldMarkFirstFrameReady(PlayerState.Preparing, newItem, 1002L, 80, playbackToken = 3L, firstFrameReadyToken = 2L))
    }

    @Test
    fun `cover is hidden in pip and on playback failure`() {
        assertFalse(shouldShowPlayerCover(PlayerState.Preparing, firstFrameSeen = false, inPip = true))
        assertFalse(shouldShowPlayerCover(PlayerState.Error(AppError.Timeout), firstFrameSeen = false, inPip = false))
        assertFalse(shouldShowPlayerCover(PlayerState.Released, firstFrameSeen = false, inPip = false))
    }
}
