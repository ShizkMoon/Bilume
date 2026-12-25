package app.bilume.core.player.media3

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import app.bilume.core.player.PlaybackFocusAction
import app.bilume.core.player.PlaybackFocusCallbacks
import app.bilume.core.player.PlaybackFocusController
import app.bilume.core.player.PlaybackFocusEvent
import app.bilume.core.player.PlaybackFocusPolicy
import app.bilume.core.player.PlaybackFocusState

/**
 * Android 音频焦点适配器：把 [AudioManager] 回调送入纯策略 [PlaybackFocusPolicy]，
 * 并把策略动作映射到宿主的暂停/恢复/音量回调。
 */
internal class PlaybackAudioFocusController(
    context: Context,
    private val callbacks: PlaybackFocusCallbacks,
) : PlaybackFocusController {
    private val audioManager: AudioManager? =
        context.applicationContext.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var state = PlaybackFocusState.Idle
    private var lastRequestGranted = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        onFocusChange(change)
    }

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build(),
        )
        .setAcceptsDelayedFocusGain(false)
        .setWillPauseWhenDucked(false)
        .setOnAudioFocusChangeListener(focusListener, handler)
        .build()

    override fun requestFocusForPlay(): Boolean {
        if (state == PlaybackFocusState.Active || state == PlaybackFocusState.Ducking) {
            return true
        }
        lastRequestGranted = false
        dispatch(PlaybackFocusEvent.PlayRequested)
        return lastRequestGranted
    }

    override fun onUserPause() {
        if (state == PlaybackFocusState.Idle) {
            callbacks.pauseForFocusLoss()
            return
        }
        dispatch(PlaybackFocusEvent.UserPause)
    }

    override fun onPlaybackEnded() {
        dispatch(PlaybackFocusEvent.PlaybackEnded)
    }

    override fun onBecomingNoisy() {
        if (state == PlaybackFocusState.Idle) {
            callbacks.pauseForFocusLoss()
            return
        }
        dispatch(PlaybackFocusEvent.BecomingNoisy)
    }

    override fun release() {
        if (state != PlaybackFocusState.Idle) {
            abandonFocus()
        }
        state = PlaybackFocusState.Idle
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> dispatch(PlaybackFocusEvent.FocusLost)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                dispatch(PlaybackFocusEvent.FocusLostTransient)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                dispatch(PlaybackFocusEvent.FocusLostTransientCanDuck)
            AudioManager.AUDIOFOCUS_GAIN -> dispatch(PlaybackFocusEvent.FocusGranted)
        }
    }

    private fun dispatch(event: PlaybackFocusEvent) {
        val transition = PlaybackFocusPolicy.reduce(state, event)
        state = transition.state
        transition.actions.forEach(::execute)
    }

    private fun execute(action: PlaybackFocusAction) {
        when (action) {
            PlaybackFocusAction.RequestFocus -> requestFocusNow()
            PlaybackFocusAction.AbandonFocus -> abandonFocus()
            PlaybackFocusAction.Pause -> callbacks.pauseForFocusLoss()
            PlaybackFocusAction.Resume -> callbacks.resumeForFocusGain()
            is PlaybackFocusAction.SetVolumeMultiplier ->
                callbacks.applyFocusVolumeMultiplier(action.multiplier)
        }
    }

    private fun requestFocusNow() {
        val result = audioManager?.requestAudioFocus(focusRequest) ?: AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        lastRequestGranted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        dispatch(
            if (lastRequestGranted) {
                PlaybackFocusEvent.FocusGranted
            } else {
                PlaybackFocusEvent.FocusDenied
            },
        )
    }

    private fun abandonFocus() {
        audioManager?.abandonAudioFocusRequest(focusRequest)
    }
}
