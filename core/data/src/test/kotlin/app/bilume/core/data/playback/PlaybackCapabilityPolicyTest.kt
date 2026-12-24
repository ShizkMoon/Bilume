package app.bilume.core.data.playback

import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.player.DashVideoTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCapabilityPolicyTest {

    @Test
    fun `unknown capabilities preserve legacy qn behavior`() {
        assertEquals(120, PlaybackQualityPolicy.requestedQn(120, VideoQuality.Auto, true))
        assertEquals(127, PlaybackQualityPolicy.requestedQn(127, VideoQuality.Auto, true))
        assertEquals(80, PlaybackQualityPolicy.requestedQn(120, VideoQuality.Auto, false))
        assertEquals(80, PlaybackQualityPolicy.requestedQn(0, VideoQuality.Auto, true))
    }

    @Test
    fun `4k hdr device opens 4k hdr and caps 8k request`() {
        val caps = capabilities(width = 3_840, height = 2_160, frameRate = 120, hdr = true)

        assertEquals(120, PlaybackQualityPolicy.requestedQn(120, VideoQuality.Auto, true, caps))
        assertEquals(125, PlaybackQualityPolicy.requestedQn(125, VideoQuality.Auto, true, caps))
        assertEquals(126, PlaybackQualityPolicy.requestedQn(126, VideoQuality.Auto, true, caps))
        assertEquals(120, PlaybackQualityPolicy.requestedQn(127, VideoQuality.Auto, true, caps))
        assertEquals(116, PlaybackQualityPolicy.requestedQn(116, VideoQuality.Auto, true, caps))
    }

    @Test
    fun `1080p device clamps 4k hdr and 8k requests to 1080p`() {
        val caps = capabilities(width = 1_920, height = 1_080, frameRate = 60, hdr = false)

        assertEquals(80, PlaybackQualityPolicy.requestedQn(120, VideoQuality.Auto, true, caps))
        assertEquals(80, PlaybackQualityPolicy.requestedQn(125, VideoQuality.Auto, true, caps))
        assertEquals(80, PlaybackQualityPolicy.requestedQn(126, VideoQuality.Auto, true, caps))
        assertEquals(80, PlaybackQualityPolicy.requestedQn(127, VideoQuality.Auto, true, caps))
        assertEquals(116, PlaybackQualityPolicy.requestedQn(116, VideoQuality.Auto, true, caps))
    }

    @Test
    fun `4k sdr device downgrades hdr and dolby requests to 4k`() {
        val caps = capabilities(width = 3_840, height = 2_160, frameRate = 120, hdr = false)

        assertEquals(120, PlaybackQualityPolicy.requestedQn(120, VideoQuality.Auto, true, caps))
        assertEquals(120, PlaybackQualityPolicy.requestedQn(125, VideoQuality.Auto, true, caps))
        assertEquals(120, PlaybackQualityPolicy.requestedQn(126, VideoQuality.Auto, true, caps))
        assertEquals(120, PlaybackQualityPolicy.requestedQn(127, VideoQuality.Auto, true, caps))
    }

    @Test
    fun `8k device opens 8k request and requires hdr for hdr tiers`() {
        val hdrCaps = capabilities(width = 7_680, height = 4_320, frameRate = 120, hdr = true)
        val sdrCaps = capabilities(width = 7_680, height = 4_320, frameRate = 120, hdr = false)

        assertEquals(127, PlaybackQualityPolicy.requestedQn(127, VideoQuality.Auto, true, hdrCaps))
        assertEquals(125, PlaybackQualityPolicy.requestedQn(125, VideoQuality.Auto, true, hdrCaps))
        assertEquals(127, PlaybackQualityPolicy.requestedQn(127, VideoQuality.Auto, true, sdrCaps))
        assertEquals(120, PlaybackQualityPolicy.requestedQn(125, VideoQuality.Auto, true, sdrCaps))
    }

    @Test
    fun `1080p60 request requires 60fps capability`() {
        val caps30 = capabilities(width = 1_920, height = 1_080, frameRate = 30, hdr = false)
        val caps60 = capabilities(width = 1_920, height = 1_080, frameRate = 60, hdr = false)

        assertEquals(80, PlaybackQualityPolicy.requestedQn(116, VideoQuality.Auto, true, caps30))
        assertEquals(116, PlaybackQualityPolicy.requestedQn(116, VideoQuality.Auto, true, caps60))
    }

    @Test
    fun `default quality resolves through device capability`() {
        val caps4k = capabilities(width = 3_840, height = 2_160, frameRate = 120, hdr = true)
        val caps1080 = capabilities(width = 1_920, height = 1_080, frameRate = 60, hdr = false)

        assertEquals(80, PlaybackQualityPolicy.requestedQn(0, VideoQuality.P4K, true, caps1080))
        assertEquals(120, PlaybackQualityPolicy.requestedQn(0, VideoQuality.P4K, true, caps4k))
        assertEquals(80, PlaybackQualityPolicy.requestedQn(0, VideoQuality.P4K, false, caps4k))
    }

    @Test
    fun `codec policy keeps software decode fallback and falls back to raw tracks`() {
        val caps = capabilities(
            width = 3_840,
            height = 2_160,
            hevcDecodeSupported = true,
        )
        val avc = track(id = 1, codecid = VideoCodec.Avc.codecid, height = 1_080, bandwidth = 4_000_000)
        val hevc = track(id = 2, codecid = VideoCodec.Hevc.codecid, height = 2_160, bandwidth = 12_000_000)
        val av1 = track(id = 3, codecid = VideoCodec.Av1.codecid, height = 2_160, bandwidth = 10_000_000)

        val selected = CodecPolicy.filterVideoTracks(
            tracks = listOf(av1, hevc, avc),
            preference = CodecPreference.Auto,
            capabilities = caps,
        )
        assertEquals(listOf(1, 2), selected.map { it.id })

        val onlyUnsupported = CodecPolicy.filterVideoTracks(
            tracks = listOf(av1),
            preference = CodecPreference.Auto,
            capabilities = caps,
        )
        assertEquals(listOf(3), onlyUnsupported.map { it.id })
        assertEquals(
            listOf(3),
            CodecPolicy.filterVideoTracks(
                tracks = listOf(av1),
                preference = CodecPreference.Av1,
                capabilities = caps,
            ).map { it.id },
        )
    }

    @Test
    fun `forced hardware preference requires hardware support`() {
        val caps = capabilities(
            width = 3_840,
            height = 2_160,
            hevcDecodeSupported = true,
            hevcHardware = false,
        )
        val avc = track(id = 1, codecid = VideoCodec.Avc.codecid, height = 1_080)
        val hevc = track(id = 2, codecid = VideoCodec.Hevc.codecid, height = 2_160)

        val selected = CodecPolicy.filterVideoTracks(
            tracks = listOf(hevc, avc),
            preference = CodecPreference.Hevc,
            capabilities = caps,
        )
        assertEquals(listOf(1, 2), selected.map { it.id })
        assertFalse(CodecPolicy.isHardwareSupported(VideoCodec.Hevc, caps))
        assertTrue(CodecPolicy.isDecodeSupported(VideoCodec.Hevc, caps))
    }

    private fun capabilities(
        width: Int? = null,
        height: Int? = null,
        bitrate: Int? = null,
        frameRate: Int? = null,
        hdr: Boolean? = null,
        hevcHardware: Boolean = false,
        av1Hardware: Boolean = false,
        hevcDecodeSupported: Boolean = false,
        av1DecodeSupported: Boolean = false,
    ): DecoderCapabilities = DecoderCapabilities(
        avcHardware = true,
        hevcHardware = hevcHardware,
        av1Hardware = av1Hardware,
        hevcDecodeSupported = hevcDecodeSupported,
        av1DecodeSupported = av1DecodeSupported,
        maxVideoWidth = width,
        maxVideoHeight = height,
        maxVideoBitrate = bitrate,
        maxVideoFrameRate = frameRate,
        hdrSupported = hdr,
    )

    private fun track(
        id: Int,
        codecid: Int,
        height: Int,
        bandwidth: Long = 8_000_000,
    ): DashVideoTrack = DashVideoTrack(
        id = id,
        baseUrl = "https://cdn.example.com/$id.m4s",
        bandwidth = bandwidth,
        codecid = codecid,
        width = height * 16 / 9,
        height = height,
    )
}
