package app.bilume.core.player.media3

import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.player.PlaybackFocusCallbacks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackAudioFocusControllerTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private class RecordingCallbacks : PlaybackFocusCallbacks {
        var pauses = 0
        var resumes = 0
        val volumes = mutableListOf<Float>()

        override fun pauseForFocusLoss() {
            pauses++
        }

        override fun resumeForFocusGain() {
            resumes++
        }

        override fun applyFocusVolumeMultiplier(multiplier: Float) {
            volumes += multiplier
        }
    }

    @Test
    fun `focus callbacks map to pause duck resume and abandon without auto resume`() {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val shadow = shadowOf(audioManager)
        val callbacks = RecordingCallbacks()
        val controller = PlaybackAudioFocusController(context, callbacks)

        assertTrue(controller.requestFocusForPlay())
        val request = shadow.lastAudioFocusRequest
        assertNotNull(request)
        val listener = request.listener
        assertNotNull(listener)

        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(1, callbacks.pauses)
        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1, callbacks.resumes)

        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0.2f, callbacks.volumes.last())
        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1f, callbacks.volumes.last())

        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(2, callbacks.pauses)
        assertEquals(request.audioFocusRequest, shadow.lastAbandonedAudioFocusRequest)

        listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1, callbacks.resumes)
        controller.release()
    }

    @Test
    fun `user pause noisy broadcast and playback end pause and abandon focus`() {
        val audioManager = context.getSystemService(AudioManager::class.java)
        val shadow = shadowOf(audioManager)
        val callbacks = RecordingCallbacks()
        val controller = PlaybackAudioFocusController(context, callbacks)

        assertTrue(controller.requestFocusForPlay())
        controller.onUserPause()
        assertEquals(1, callbacks.pauses)
        assertNotNull(shadow.lastAbandonedAudioFocusRequest)

        assertTrue(controller.requestFocusForPlay())
        controller.onBecomingNoisy()
        assertEquals(2, callbacks.pauses)

        assertTrue(controller.requestFocusForPlay())
        controller.onPlaybackEnded()
        assertEquals(2, callbacks.pauses)
        controller.release()
    }
}
