package app.bilume.core.player.media3

import android.app.NotificationManager
import android.content.Context
import androidx.media3.common.C
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.network.ProtocolConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Media3PlayerConfigTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun `default config matches documented playback limits`() {
        val config = Media3PlayerConfig()

        assertEquals(15_000, config.loadControl.minBufferMs)
        assertEquals(45_000, config.loadControl.maxBufferMs)
        assertEquals(1_500, config.loadControl.bufferForPlaybackMs)
        assertEquals(2_500, config.loadControl.bufferForPlaybackAfterRebufferMs)
        assertEquals(96 * 1024 * 1024, config.loadControl.targetBufferBytes)
        assertTrue(config.loadControl.prioritizeTimeOverSizeThresholds)
        assertEquals(7_680, config.trackSelection.maxVideoWidth)
        assertEquals(4_320, config.trackSelection.maxVideoHeight)
        assertEquals(120_000_000, config.trackSelection.maxVideoBitrate)
        assertEquals(120, config.trackSelection.maxVideoFrameRate)
        assertEquals(2, config.trackSelection.maxAudioChannelCount)
        assertEquals(192_000, config.trackSelection.maxAudioBitrate)
        assertEquals("zh", config.trackSelection.preferredAudioLanguage)
        assertTrue(config.trackSelection.disableTextTracks)
        assertEquals(C.USAGE_MEDIA, config.audio.usage)
        assertEquals(C.AUDIO_CONTENT_TYPE_MOVIE, config.audio.contentType)
        assertTrue(config.audio.handleAudioFocus)
        assertTrue(config.audio.handleAudioBecomingNoisy)
        assertTrue(config.audio.enableDecoderFallback)
        assertEquals(256L * 1024L * 1024L, config.cacheMaxBytes)
        assertEquals(ProtocolConfig.DEFAULT_USER_AGENT, config.userAgent)
        assertEquals(ProtocolConfig.DEFAULT_REFERER, config.referer)
    }

    @Test
    fun `load control builder applies buffer durations`() {
        val loadControl = Media3PlayerComponents.buildLoadControl(Media3PlayerConfig().loadControl)

        assertEquals(15_000_000L, readLongField(loadControl, "minBufferUs"))
        assertEquals(45_000_000L, readLongField(loadControl, "maxBufferUs"))
        assertEquals(1_500_000L, readLongField(loadControl, "bufferForPlaybackUs"))
        assertEquals(2_500_000L, readLongField(loadControl, "bufferForPlaybackAfterRebufferUs"))
        assertEquals(96 * 1024 * 1024, readIntField(loadControl, "targetBufferBytesOverwrite"))
        assertTrue(readBooleanField(loadControl, "prioritizeTimeOverSizeThresholds"))
    }

    @Test
    fun `renderers factory prefers hardware with decoder fallback and no extensions`() {
        val factory = Media3PlayerComponents.buildRenderersFactory(
            context,
            Media3PlayerConfig().audio,
        )

        assertTrue(readBooleanField(factory, "enableDecoderFallback"))
        assertEquals(0, readIntField(factory, "extensionRendererMode"))
    }

    @Test
    fun `track selector applies video audio and text limits`() {
        val selector = Media3PlayerComponents.buildTrackSelector(
            context,
            Media3PlayerConfig().trackSelection,
            TrackSelectionCapabilities.LEGACY_1080P,
        )
        val parameters = selector.parameters

        assertEquals(1_920, parameters.maxVideoWidth)
        assertEquals(1_080, parameters.maxVideoHeight)
        assertEquals(4_000_000, parameters.maxVideoBitrate)
        assertEquals(60, parameters.maxVideoFrameRate)
        assertEquals(2, parameters.maxAudioChannelCount)
        assertEquals(192_000, parameters.maxAudioBitrate)
        assertEquals(listOf("zh"), parameters.preferredAudioLanguages)
        assertTrue(parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
    }

    @Test
    fun `track selector opens 8k hdr capabilities from device caps`() {
        val selector = Media3PlayerComponents.buildTrackSelector(
            context,
            Media3PlayerConfig().trackSelection,
            TrackSelectionCapabilities.DEVICE_8K_HDR,
        )
        val parameters = selector.parameters

        assertEquals(7_680, parameters.maxVideoWidth)
        assertEquals(4_320, parameters.maxVideoHeight)
        assertEquals(120_000_000, parameters.maxVideoBitrate)
        assertEquals(120, parameters.maxVideoFrameRate)
        assertEquals(2, parameters.maxAudioChannelCount)
        assertEquals(192_000, parameters.maxAudioBitrate)
        assertEquals(listOf("zh"), parameters.preferredAudioLanguages)
        assertTrue(parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
    }

    @Test
    fun `custom track selection config overrides defaults`() {
        val selection = Media3TrackSelectionConfig(
            maxVideoWidth = 1_280,
            maxVideoHeight = 720,
            maxVideoBitrate = 2_000_000,
            maxVideoFrameRate = 30,
            maxAudioChannelCount = 1,
            maxAudioBitrate = 128_000,
            preferredAudioLanguage = null,
            disableTextTracks = false,
        )
        val selector = Media3PlayerComponents.buildTrackSelector(
            context,
            selection,
            TrackSelectionCapabilities.DEVICE_8K_HDR,
        )
        val parameters = selector.parameters

        assertEquals(1_280, parameters.maxVideoWidth)
        assertEquals(720, parameters.maxVideoHeight)
        assertEquals(2_000_000, parameters.maxVideoBitrate)
        assertEquals(30, parameters.maxVideoFrameRate)
        assertEquals(1, parameters.maxAudioChannelCount)
        assertEquals(128_000, parameters.maxAudioBitrate)
        assertTrue(parameters.preferredAudioLanguages.isEmpty())
        assertTrue(!parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
    }

    @Test
    fun `audio attributes follow config`() {
        val attributes = Media3PlayerComponents.buildAudioAttributes(Media3PlayerConfig().audio)

        assertEquals(C.USAGE_MEDIA, attributes.usage)
        assertEquals(C.AUDIO_CONTENT_TYPE_MOVIE, attributes.contentType)
    }

    @Test
    fun `request headers carry configured user agent and referer`() {
        val defaults = Media3PlayerComponents.buildRequestHeaders(Media3PlayerConfig())
        assertEquals(ProtocolConfig.DEFAULT_USER_AGENT, defaults["User-Agent"])
        assertEquals(ProtocolConfig.DEFAULT_REFERER, defaults["Referer"])

        val custom = Media3PlayerComponents.buildRequestHeaders(
            Media3PlayerConfig(userAgent = "BilumeTest/1.0", referer = "https://example.com/"),
        )
        assertEquals("BilumeTest/1.0", custom["User-Agent"])
        assertEquals("https://example.com/", custom["Referer"])

        val withMediaHeaders = Media3PlayerComponents.buildRequestHeaders(
            Media3PlayerConfig(),
            mapOf(
                "Referer" to "https://media.example.com/",
                "X-Custom" to "1",
            ),
        )
        assertEquals(ProtocolConfig.DEFAULT_USER_AGENT, withMediaHeaders["User-Agent"])
        assertEquals("https://media.example.com/", withMediaHeaders["Referer"])
        assertEquals("1", withMediaHeaders["X-Custom"])
    }

    @Test
    fun `cache handle uses injected directory and reopens after close`() {
        val directory = tempFolder.newFolder("media3-cache")
        val config = Media3PlayerConfig()

        val first = requireNotNull(Media3CacheHandle.create(context, directory, config.cacheMaxBytes))
        assertTrue(directory.listFiles()?.isNotEmpty() == true)
        first.close()

        val second = requireNotNull(Media3CacheHandle.create(context, directory, config.cacheMaxBytes))
        second.close()
    }

    @Test
    fun `invalid config values are rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            Media3PlayerConfig(cacheMaxBytes = 0L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Media3LoadControlConfig(minBufferMs = 20_000, maxBufferMs = 10_000)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Media3TrackSelectionConfig(maxAudioChannelCount = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Media3LoadControlConfig(targetBufferBytes = 0)
        }
    }

    @Test
    fun `playback notification channel is created with low importance`() {
        PlaybackNotifications.ensureChannel(context)
        PlaybackNotifications.ensureChannel(context)

        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = requireNotNull(manager.getNotificationChannel(PlaybackNotifications.CHANNEL_ID))
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
    }

    private fun readLongField(target: Any, name: String): Long {
        val field = target.javaClass.getDeclaredField(name)
        field.isAccessible = true
        return field.getLong(target)
    }

    private fun readBooleanField(target: Any, name: String): Boolean {
        val field = target.javaClass.getDeclaredField(name)
        field.isAccessible = true
        return field.getBoolean(target)
    }

    private fun readIntField(target: Any, name: String): Int {
        val field = target.javaClass.getDeclaredField(name)
        field.isAccessible = true
        return field.getInt(target)
    }
}
