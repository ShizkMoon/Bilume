package app.bilume.core.player.media3

import android.media.MediaFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackSelectionCapabilitiesTest {

    @Test
    fun `resolves 4k 60fps from compatible decoder and display`() {
        val caps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(
                decoder(
                    mime = MediaFormat.MIMETYPE_VIDEO_AVC,
                    width = 3_840,
                    height = 2_160,
                    frameRate = 60,
                    bitrate = 60_000_000,
                ),
            ),
            display = display(width = 3_840, height = 2_160, refresh = 60f),
        )

        assertEquals(3_840, caps.maxVideoWidth)
        assertEquals(2_160, caps.maxVideoHeight)
        assertEquals(60_000_000, caps.maxVideoBitrate)
        assertEquals(60, caps.maxVideoFrameRate)
        assertTrue(caps.avcHardware)
        assertTrue(caps.avcDecodeSupported)
        assertFalse(caps.hevcHardware)
        assertFalse(caps.hdrSupported)
        assertEquals(2, caps.maxAudioChannelCount)
        assertEquals(192_000, caps.maxAudioBitrate)
        assertEquals("zh", caps.preferredAudioLanguage)
        assertTrue(caps.disableTextTracks)
    }

    @Test
    fun `resolves 8k 120fps hdr and caps bitrate at 120mbps`() {
        val caps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(
                decoder(
                    mime = MediaFormat.MIMETYPE_VIDEO_HEVC,
                    width = 7_680,
                    height = 4_320,
                    frameRate = 120,
                    bitrate = 240_000_000,
                    hdr = true,
                ),
            ),
            display = display(width = 4_320, height = 7_680, refresh = 120f, hdr = true),
        )

        assertEquals(7_680, caps.maxVideoWidth)
        assertEquals(4_320, caps.maxVideoHeight)
        assertEquals(120_000_000, caps.maxVideoBitrate)
        assertEquals(120, caps.maxVideoFrameRate)
        assertTrue(caps.hdrSupported)
        assertTrue(caps.hevcHardware)
        assertTrue(caps.hevcDecodeSupported)
    }

    @Test
    fun `display 1080p caps 8k decoder to 1080p`() {
        val caps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(
                decoder(
                    mime = MediaFormat.MIMETYPE_VIDEO_HEVC,
                    width = 7_680,
                    height = 4_320,
                    frameRate = 120,
                    bitrate = 200_000_000,
                    hdr = true,
                ),
            ),
            display = display(width = 1_920, height = 1_080, refresh = 60f, hdr = false),
        )

        assertEquals(1_920, caps.maxVideoWidth)
        assertEquals(1_080, caps.maxVideoHeight)
        assertEquals(120_000_000, caps.maxVideoBitrate)
        assertEquals(60, caps.maxVideoFrameRate)
        assertFalse(caps.hdrSupported)
    }

    @Test
    fun `low end 720p decoder caps 4k display`() {
        val caps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(
                decoder(
                    mime = MediaFormat.MIMETYPE_VIDEO_AVC,
                    width = 1_280,
                    height = 720,
                    frameRate = 30,
                    bitrate = 8_000_000,
                ),
            ),
            display = display(width = 3_840, height = 2_160, refresh = 120f),
        )

        assertEquals(1_280, caps.maxVideoWidth)
        assertEquals(720, caps.maxVideoHeight)
        assertEquals(8_000_000, caps.maxVideoBitrate)
        assertEquals(30, caps.maxVideoFrameRate)
        assertFalse(caps.hevcHardware)
        assertFalse(caps.hevcDecodeSupported)
        assertFalse(caps.av1Hardware)
        assertFalse(caps.av1DecodeSupported)
    }

    @Test
    fun `low end 1080p decoder stays at 1080p on 4k display`() {
        val caps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(
                decoder(
                    mime = MediaFormat.MIMETYPE_VIDEO_AVC,
                    width = 1_920,
                    height = 1_080,
                    frameRate = 60,
                    bitrate = 12_000_000,
                ),
            ),
            display = display(width = 3_840, height = 2_160, refresh = 120f, hdr = true),
        )

        assertEquals(1_920, caps.maxVideoWidth)
        assertEquals(1_080, caps.maxVideoHeight)
        assertEquals(12_000_000, caps.maxVideoBitrate)
        assertEquals(60, caps.maxVideoFrameRate)
        assertFalse(caps.hdrSupported)
    }

    @Test
    fun `no hevc or av1 hardware keeps decode fallback flags`() {
        val caps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(
                decoder(MediaFormat.MIMETYPE_VIDEO_AVC, 1_920, 1_080, hardware = true),
                decoder(
                    MediaFormat.MIMETYPE_VIDEO_HEVC,
                    1_920,
                    1_080,
                    hardware = false,
                    decodeSupported = true,
                ),
            ),
            display = display(1_920, 1_080, 60f),
        )

        assertTrue(caps.avcHardware)
        assertFalse(caps.hevcHardware)
        assertTrue(caps.hevcDecodeSupported)
        assertFalse(caps.av1Hardware)
        assertFalse(caps.av1DecodeSupported)
    }

    @Test
    fun `av1 hardware and hdr require matching decoder and display`() {
        val av1 = decoder(
            mime = MediaFormat.MIMETYPE_VIDEO_AV1,
            width = 3_840,
            height = 2_160,
            frameRate = 120,
            bitrate = 80_000_000,
            hdr = true,
        )
        val hdrCaps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(av1),
            display = display(3_840, 2_160, 120f, hdr = true),
        )
        val sdrDisplayCaps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(av1),
            display = display(3_840, 2_160, 120f, hdr = false),
        )
        val sdrDecoderCaps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(av1.copy(hdrSupported = false)),
            display = display(3_840, 2_160, 120f, hdr = true),
        )

        assertTrue(hdrCaps.av1Hardware)
        assertTrue(hdrCaps.av1DecodeSupported)
        assertTrue(hdrCaps.hdrSupported)
        assertFalse(sdrDisplayCaps.hdrSupported)
        assertFalse(sdrDecoderCaps.hdrSupported)
    }

    @Test
    fun `display refresh limits high frame rate`() {
        val caps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(
                decoder(
                    MediaFormat.MIMETYPE_VIDEO_HEVC,
                    3_840,
                    2_160,
                    frameRate = 120,
                    bitrate = 80_000_000,
                ),
            ),
            display = display(3_840, 2_160, refresh = 90f),
        )

        assertEquals(90, caps.maxVideoFrameRate)
    }

    @Test
    fun `missing display leaves decoder limits capped by safe ceiling`() {
        val caps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(
                decoder(
                    MediaFormat.MIMETYPE_VIDEO_HEVC,
                    width = 9_000,
                    height = 5_000,
                    frameRate = 240,
                    bitrate = 500_000_000,
                    hdr = true,
                ),
            ),
            display = null,
        )

        assertEquals(7_680, caps.maxVideoWidth)
        assertEquals(4_320, caps.maxVideoHeight)
        assertEquals(120_000_000, caps.maxVideoBitrate)
        assertEquals(120, caps.maxVideoFrameRate)
        assertFalse(caps.hdrSupported)
    }

    @Test
    fun `no usable decoders falls back to legacy 1080p`() {
        val caps = TrackSelectionCapabilitiesResolver.resolve(
            decoders = listOf(
                decoder(
                    MediaFormat.MIMETYPE_VIDEO_HEVC,
                    width = 7_680,
                    height = 4_320,
                    hardware = false,
                    decodeSupported = false,
                ),
            ),
            display = display(7_680, 4_320, 120f, hdr = true),
        )

        assertEquals(1_920, caps.maxVideoWidth)
        assertEquals(1_080, caps.maxVideoHeight)
        assertEquals(4_000_000, caps.maxVideoBitrate)
        assertEquals(60, caps.maxVideoFrameRate)
        assertFalse(caps.hdrSupported)
        assertFalse(caps.hevcHardware)
        assertFalse(caps.hevcDecodeSupported)
    }

    @Test
    fun `config limits intersect with effective device capabilities`() {
        val device = TrackSelectionCapabilities(
            maxVideoWidth = 3_840,
            maxVideoHeight = 2_160,
            maxVideoBitrate = 80_000_000,
            maxVideoFrameRate = 60,
            hdrSupported = true,
        )
        val defaults = Media3TrackSelectionConfig().limitedBy(device)
        assertEquals(3_840, defaults.maxVideoWidth)
        assertEquals(2_160, defaults.maxVideoHeight)
        assertEquals(80_000_000, defaults.maxVideoBitrate)
        assertEquals(60, defaults.maxVideoFrameRate)
        assertEquals("zh", defaults.preferredAudioLanguage)
        assertTrue(defaults.disableTextTracks)

        val custom = Media3TrackSelectionConfig(
            maxVideoWidth = 1_280,
            maxVideoHeight = 720,
            maxVideoBitrate = 2_000_000,
            maxVideoFrameRate = 30,
            maxAudioChannelCount = 1,
            maxAudioBitrate = 128_000,
            preferredAudioLanguage = null,
            disableTextTracks = false,
        ).limitedBy(TrackSelectionCapabilities.DEVICE_8K_HDR)
        assertEquals(1_280, custom.maxVideoWidth)
        assertEquals(720, custom.maxVideoHeight)
        assertEquals(2_000_000, custom.maxVideoBitrate)
        assertEquals(30, custom.maxVideoFrameRate)
        assertEquals(1, custom.maxAudioChannelCount)
        assertEquals(128_000, custom.maxAudioBitrate)
        assertEquals(null, custom.preferredAudioLanguage)
        assertFalse(custom.disableTextTracks)
    }

    private fun decoder(
        mime: String,
        width: Int,
        height: Int,
        frameRate: Int = 60,
        bitrate: Int = 60_000_000,
        hardware: Boolean = true,
        decodeSupported: Boolean = true,
        hdr: Boolean = false,
    ): VideoDecoderCapability = VideoDecoderCapability(
        mimeType = mime,
        decodeSupported = decodeSupported,
        hardwareAccelerated = hardware,
        maxWidth = width,
        maxHeight = height,
        maxFrameRate = frameRate,
        maxBitrate = bitrate,
        hdrSupported = hdr,
    )

    private fun display(
        width: Int,
        height: Int,
        refresh: Float,
        hdr: Boolean = false,
    ): DisplayPlaybackCapabilities = DisplayPlaybackCapabilities(
        width = width,
        height = height,
        refreshRateHz = refresh,
        hdrSupported = hdr,
    )
}
