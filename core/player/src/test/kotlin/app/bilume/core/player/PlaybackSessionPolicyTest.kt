package app.bilume.core.player

import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackSessionPolicyTest {

    @Test
    fun `restore policy adopts only the same resumable content`() {
        val ready = PlaybackSessionSnapshot(
            hasMedia = true,
            contentKey = "video:BV1:11",
            state = PlayerState.Ready(60_000L, true, true, false, 1f),
        )
        val preparing = ready.copy(state = PlayerState.Preparing)
        val ended = ready.copy(state = PlayerState.Ended(60_000L))
        val error = ready.copy(state = PlayerState.Error(AppError.Timeout))
        val idle = ready.copy(state = PlayerState.Idle)
        val released = ready.copy(state = PlayerState.Released)

        assertEquals(PlaybackSessionRestoreDecision.AdoptExisting, PlaybackSessionRestorePolicy.decide(ready, "video:BV1:11"))
        assertEquals(PlaybackSessionRestoreDecision.AdoptExisting, PlaybackSessionRestorePolicy.decide(preparing, "video:BV1:11"))
        assertEquals(PlaybackSessionRestoreDecision.LoadFresh, PlaybackSessionRestorePolicy.decide(ready, "video:BV1:12"))
        assertEquals(PlaybackSessionRestoreDecision.LoadFresh, PlaybackSessionRestorePolicy.decide(ready.copy(hasMedia = false), "video:BV1:11"))
        assertEquals(PlaybackSessionRestoreDecision.LoadFresh, PlaybackSessionRestorePolicy.decide(ended, "video:BV1:11"))
        assertEquals(PlaybackSessionRestoreDecision.LoadFresh, PlaybackSessionRestorePolicy.decide(error, "video:BV1:11"))
        assertEquals(PlaybackSessionRestoreDecision.LoadFresh, PlaybackSessionRestorePolicy.decide(idle, "video:BV1:11"))
        assertEquals(PlaybackSessionRestoreDecision.LoadFresh, PlaybackSessionRestorePolicy.decide(released, "video:BV1:11"))
    }

    @Test
    fun `task removal keeps playing or buffering media and stops everything else`() {
        val playing = PlaybackSessionSnapshot(
            hasMedia = true,
            state = PlayerState.Ready(60_000L, true, true, false, 1f),
            playWhenReady = true,
        )
        val buffering = playing.copy(state = PlayerState.Ready(60_000L, true, false, true, 1f))
        val preparing = playing.copy(state = PlayerState.Preparing)
        val paused = playing.copy(
            state = PlayerState.Ready(60_000L, false, false, false, 1f),
            playWhenReady = false,
        )
        val ended = playing.copy(state = PlayerState.Ended(60_000L), playWhenReady = false)
        val error = playing.copy(state = PlayerState.Error(AppError.Media(403, MediaErrorKind.Region)), playWhenReady = false)
        val empty = PlaybackSessionSnapshot(playWhenReady = true)

        assertFalse(PlaybackTaskRemovalPolicy.shouldStopOnTaskRemoved(playing))
        assertFalse(PlaybackTaskRemovalPolicy.shouldStopOnTaskRemoved(buffering))
        assertFalse(PlaybackTaskRemovalPolicy.shouldStopOnTaskRemoved(preparing))
        assertTrue(PlaybackTaskRemovalPolicy.shouldStopOnTaskRemoved(paused))
        assertTrue(PlaybackTaskRemovalPolicy.shouldStopOnTaskRemoved(ended))
        assertTrue(PlaybackTaskRemovalPolicy.shouldStopOnTaskRemoved(error))
        assertTrue(PlaybackTaskRemovalPolicy.shouldStopOnTaskRemoved(empty))
    }

    @Test
    fun `notification permission requests once only on Android 13 and newer`() {
        assertFalse(PlaybackNotificationPermissionPolicy.shouldRequest(33, hasPermission = true, hasRequestedBefore = false))
        assertTrue(PlaybackNotificationPermissionPolicy.shouldRequest(33, hasPermission = false, hasRequestedBefore = false))
        assertFalse(PlaybackNotificationPermissionPolicy.shouldRequest(33, hasPermission = false, hasRequestedBefore = true))
        assertFalse(PlaybackNotificationPermissionPolicy.shouldRequest(34, hasPermission = false, hasRequestedBefore = true))
        assertFalse(PlaybackNotificationPermissionPolicy.shouldRequest(32, hasPermission = false, hasRequestedBefore = false))
    }

    @Test
    fun `content keys keep video and anime sessions separate`() {
        assertEquals("video:BV1xx:1001", PlaybackContentKeys.video("BV1xx", 1001L))
        assertEquals("anime:42:第1话:https://example.com/1", PlaybackContentKeys.anime(42L, "第1话", "https://example.com/1"))
    }

    @Test
    fun `focus gain after transient loss resumes playback`() {
        val lost = PlaybackFocusPolicy.reduce(PlaybackFocusState.Active, PlaybackFocusEvent.FocusLostTransient)
        assertEquals(PlaybackFocusState.TransientPaused, lost.state)
        assertEquals(
            listOf(
                PlaybackFocusAction.SetVolumeMultiplier(1f),
                PlaybackFocusAction.Pause,
            ),
            lost.actions,
        )

        val gained = PlaybackFocusPolicy.reduce(lost.state, PlaybackFocusEvent.FocusGranted)
        assertEquals(PlaybackFocusState.Active, gained.state)
        assertEquals(listOf(PlaybackFocusAction.Resume), gained.actions)
    }

    @Test
    fun `permanent focus loss pauses and abandons without auto resume`() {
        val result = PlaybackFocusPolicy.reduce(PlaybackFocusState.Active, PlaybackFocusEvent.FocusLost)
        assertEquals(PlaybackFocusState.Lost, result.state)
        assertEquals(
            listOf(
                PlaybackFocusAction.SetVolumeMultiplier(1f),
                PlaybackFocusAction.Pause,
                PlaybackFocusAction.AbandonFocus,
            ),
            result.actions,
        )

        val gained = PlaybackFocusPolicy.reduce(result.state, PlaybackFocusEvent.FocusGranted)
        assertEquals(PlaybackFocusState.Lost, gained.state)
        assertTrue(gained.actions.isEmpty())

        val requested = PlaybackFocusPolicy.reduce(gained.state, PlaybackFocusEvent.PlayRequested)
        assertEquals(PlaybackFocusState.Requesting, requested.state)
        assertEquals(listOf(PlaybackFocusAction.RequestFocus), requested.actions)
        val regranted = PlaybackFocusPolicy.reduce(requested.state, PlaybackFocusEvent.FocusGranted)
        assertEquals(PlaybackFocusState.Active, regranted.state)
        assertTrue(regranted.actions.isEmpty())
    }

    @Test
    fun `can duck lowers volume and gain restores it`() {
        val ducked = PlaybackFocusPolicy.reduce(PlaybackFocusState.Active, PlaybackFocusEvent.FocusLostTransientCanDuck)
        assertEquals(PlaybackFocusState.Ducking, ducked.state)
        assertEquals(
            listOf(PlaybackFocusAction.SetVolumeMultiplier(PlaybackFocusPolicy.DUCK_VOLUME_MULTIPLIER)),
            ducked.actions,
        )

        val restored = PlaybackFocusPolicy.reduce(ducked.state, PlaybackFocusEvent.FocusGranted)
        assertEquals(PlaybackFocusState.Active, restored.state)
        assertEquals(listOf(PlaybackFocusAction.SetVolumeMultiplier(1f)), restored.actions)
    }

    @Test
    fun `play request grants focus and denial pauses`() {
        val requested = PlaybackFocusPolicy.reduce(PlaybackFocusState.Idle, PlaybackFocusEvent.PlayRequested)
        assertEquals(PlaybackFocusState.Requesting, requested.state)
        assertEquals(listOf(PlaybackFocusAction.RequestFocus), requested.actions)

        val granted = PlaybackFocusPolicy.reduce(requested.state, PlaybackFocusEvent.FocusGranted)
        assertEquals(PlaybackFocusState.Active, granted.state)
        assertTrue(granted.actions.isEmpty())

        val denied = PlaybackFocusPolicy.reduce(requested.state, PlaybackFocusEvent.FocusDenied)
        assertEquals(PlaybackFocusState.Idle, denied.state)
        assertEquals(listOf(PlaybackFocusAction.Pause), denied.actions)

        val alreadyActive = PlaybackFocusPolicy.reduce(PlaybackFocusState.Active, PlaybackFocusEvent.PlayRequested)
        assertEquals(PlaybackFocusState.Active, alreadyActive.state)
        assertTrue(alreadyActive.actions.isEmpty())
    }

    @Test
    fun `user pause becoming noisy and playback end release focus`() {
        val userPaused = PlaybackFocusPolicy.reduce(PlaybackFocusState.Active, PlaybackFocusEvent.UserPause)
        assertEquals(PlaybackFocusState.Idle, userPaused.state)
        assertEquals(
            listOf(
                PlaybackFocusAction.SetVolumeMultiplier(1f),
                PlaybackFocusAction.Pause,
                PlaybackFocusAction.AbandonFocus,
            ),
            userPaused.actions,
        )

        val noisy = PlaybackFocusPolicy.reduce(PlaybackFocusState.Ducking, PlaybackFocusEvent.BecomingNoisy)
        assertEquals(PlaybackFocusState.Idle, noisy.state)
        assertEquals(
            listOf(
                PlaybackFocusAction.SetVolumeMultiplier(1f),
                PlaybackFocusAction.Pause,
                PlaybackFocusAction.AbandonFocus,
            ),
            noisy.actions,
        )

        val ended = PlaybackFocusPolicy.reduce(PlaybackFocusState.Active, PlaybackFocusEvent.PlaybackEnded)
        assertEquals(PlaybackFocusState.Idle, ended.state)
        assertEquals(
            listOf(
                PlaybackFocusAction.SetVolumeMultiplier(1f),
                PlaybackFocusAction.AbandonFocus,
            ),
            ended.actions,
        )

        val noisyIdle = PlaybackFocusPolicy.reduce(PlaybackFocusState.Idle, PlaybackFocusEvent.BecomingNoisy)
        assertTrue(noisyIdle.actions.isEmpty())
    }
}
