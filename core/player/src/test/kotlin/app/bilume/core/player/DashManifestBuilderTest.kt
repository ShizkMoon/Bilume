package app.bilume.core.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DashManifestBuilderTest {

    @Test
    fun `golden mpd with multiple video and audio tracks and multiple base urls`() {
        val input = DashManifestInput(
            durationMs = 123_400L,
            videoTracks = listOf(
                DashVideoTrack(
                    id = 80,
                    baseUrl = "https://upos-sz-mirror.bilivideo.com/v/80.m4s?e=abc&uipk=5&a=1",
                    backupUrls = listOf(
                        "https://upos-hz-mirror.bilivideo.com/v/80.m4s?e=abc&uipk=5&a=1",
                        "",
                        "http://insecure.example.com/v/80.m4s",
                        "https://upos-sz-mirror.bilivideo.com/v/80.m4s?e=abc&uipk=5&a=1",
                    ),
                    bandwidth = 2_500_000L,
                    codecs = "hev1.1.6.L120.90",
                    codecid = 12,
                    width = 1920,
                    height = 1080,
                    frameRate = 30.0,
                    segmentBase = DashSegmentBase(initialization = "0-999", indexRange = "1000-5678"),
                ),
                DashVideoTrack(
                    id = 80,
                    baseUrl = "https://upos-sz-mirror.bilivideo.com/v/80-avc.m4s?e=abc&uipk=5",
                    bandwidth = 2_000_000L,
                    codecs = null,
                    codecid = 7,
                    width = 1920,
                    height = 1080,
                    frameRate = 29.97,
                    segmentBase = DashSegmentBase(initialization = "0-800", indexRange = "801-4000"),
                ),
            ),
            audioTracks = listOf(
                DashAudioTrack(
                    id = 30280,
                    baseUrl = "https://upos-sz-mirror.bilivideo.com/a/30280.m4s?e=abc&uipk=5",
                    backupUrls = listOf("https://upos-hz-mirror.bilivideo.com/a/30280.m4s?e=abc&uipk=5"),
                    bandwidth = 192_000L,
                    codecs = "mp4a.40.2",
                    samplingRate = 48_000,
                    segmentBase = DashSegmentBase(initialization = "0-700", indexRange = "701-3000"),
                ),
            ),
        )

        val result = DashManifestBuilder.build(input)

        assertTrue(result.isDirectlyUsable)
        assertTrue(!result.shouldFallback)
        assertEquals(GOLDEN_MPD, result.manifestXml)
        assertEquals(24, result.cacheKey?.length)
        assertEquals(DashManifestBuilder.cacheKeyFor(GOLDEN_MPD), result.cacheKey)
        assertNotNull(result.fallback)
        assertEquals("https://upos-sz-mirror.bilivideo.com/v/80.m4s?e=abc&uipk=5&a=1", result.fallback.videoUrl)
        assertEquals("https://upos-sz-mirror.bilivideo.com/a/30280.m4s?e=abc&uipk=5", result.fallback.audioUrl)
    }

    @Test
    fun `cache key is sha256 prefix of manifest xml`() {
        assertEquals("5868bf991915d5fa342d6f90", DashManifestBuilder.cacheKeyFor("builume-manifest"))
    }

    @Test
    fun `xml special characters in urls and attributes are escaped`() {
        val input = DashManifestInput(
            durationMs = 60_000L,
            videoTracks = listOf(
                DashVideoTrack(
                    id = 64,
                    baseUrl = "https://cdn.example.com/v.m4s?a=1&b=<x>&q=\"y\"&s='z'",
                    bandwidth = 1_000_000L,
                    codecs = "avc1.4d401f",
                    codecid = 7,
                    width = 1280,
                    height = 720,
                    segmentBase = DashSegmentBase(initialization = "0-511", indexRange = "512-2047"),
                ),
            ),
        )

        val result = DashManifestBuilder.build(input)

        assertTrue(result.isDirectlyUsable)
        val xml = result.manifestXml.orEmpty()
        assertTrue(xml.contains("<BaseURL>https://cdn.example.com/v.m4s?a=1&amp;b=&lt;x&gt;&amp;q=&quot;y&quot;&amp;s=&apos;z&apos;</BaseURL>"))
        assertTrue(xml.contains("mediaPresentationDuration=\"PT60S\""))
    }

    @Test
    fun `missing index range falls back to progressive with explicit reason`() {
        val input = DashManifestInput(
            durationMs = 90_000L,
            videoTracks = listOf(
                DashVideoTrack(
                    id = 80,
                    baseUrl = "https://cdn.example.com/v.m4s?token=1",
                    backupUrls = listOf("https://cdn2.example.com/v.m4s?token=1"),
                    bandwidth = 1_000_000L,
                    codecs = "hev1.1.6.L120.90",
                    codecid = 12,
                    width = 1920,
                    height = 1080,
                    segmentBase = DashSegmentBase(initialization = "0-999", indexRange = null),
                ),
            ),
            audioTracks = listOf(
                DashAudioTrack(
                    id = 30280,
                    baseUrl = "https://cdn.example.com/a.m4s?token=1",
                    bandwidth = 128_000L,
                    codecs = "mp4a.40.2",
                    segmentBase = DashSegmentBase(initialization = "0-511", indexRange = "512-2047"),
                ),
            ),
        )

        val result = DashManifestBuilder.build(input)

        assertEquals(DashBuildStatus.Fallback, result.status)
        assertTrue(result.shouldFallback)
        assertTrue(!result.isDirectlyUsable)
        assertNull(result.manifestXml)
        assertEquals(DashFallbackReason.MissingSegmentBase, result.reason)
        assertEquals(PlayableMedia.Progressive("https://cdn.example.com/v.m4s?token=1", "https://cdn.example.com/a.m4s?token=1"), result.fallback)
    }

    @Test
    fun `missing audio segment base also falls back for whole playback`() {
        val input = DashManifestInput(
            durationMs = 90_000L,
            videoTracks = listOf(validVideoTrack()),
            audioTracks = listOf(
                DashAudioTrack(
                    id = 30280,
                    baseUrl = "https://cdn.example.com/a.m4s",
                    bandwidth = 128_000L,
                    codecs = "mp4a.40.2",
                    segmentBase = DashSegmentBase(initialization = null, indexRange = "512-2047"),
                ),
            ),
        )

        val result = DashManifestBuilder.build(input)

        assertEquals(DashFallbackReason.MissingSegmentBase, result.reason)
        assertEquals(PlayableMedia.Progressive("https://cdn.example.com/v.m4s", "https://cdn.example.com/a.m4s"), result.fallback)
    }

    @Test
    fun `invalid duration fails with explicit reason`() {
        val input = DashManifestInput(
            durationMs = 0L,
            videoTracks = listOf(validVideoTrack()),
        )

        val result = DashManifestBuilder.build(input)

        assertEquals(DashBuildStatus.Fallback, result.status)
        assertEquals(DashFallbackReason.InvalidDuration, result.reason)
        assertNotNull(result.fallback)
    }

    @Test
    fun `non https and empty urls are filtered and cannot produce dash`() {
        val input = DashManifestInput(
            durationMs = 60_000L,
            videoTracks = listOf(
                validVideoTrack().copy(
                    baseUrl = "http://cdn.example.com/v.m4s",
                    backupUrls = listOf("", "ftp://cdn.example.com/v.m4s"),
                ),
            ),
        )

        val result = DashManifestBuilder.build(input)

        assertEquals(DashBuildStatus.Failed, result.status)
        assertNull(result.fallback)
        assertEquals(DashFallbackReason.NoPlayableVideoTrack, result.reason)
        assertTrue(!result.isDirectlyUsable)
        assertTrue(!result.shouldFallback)
    }

    @Test
    fun `track without codecs and unknown codecid is skipped`() {
        val input = DashManifestInput(
            durationMs = 60_000L,
            videoTracks = listOf(
                validVideoTrack().copy(id = 16, codecid = 99, codecs = null),
                validVideoTrack().copy(id = 80, codecid = 13, codecs = null),
            ),
        )

        val result = DashManifestBuilder.build(input)

        assertTrue(result.isDirectlyUsable)
        val xml = result.manifestXml.orEmpty()
        assertTrue(!xml.contains("id=\"v-16-99\""))
        assertTrue(xml.contains("id=\"v-80-13\""))
        assertTrue(xml.contains("codecs=\"av01.0.08M.08\""))
    }

    @Test
    fun `frame rate formats integers without decimals and trims fraction`() {
        val input = DashManifestInput(
            durationMs = 1_234L,
            videoTracks = listOf(
                validVideoTrack().copy(frameRate = 60.0),
                validVideoTrack().copy(id = 116, codecid = 12, frameRate = 59.94),
            ),
        )

        val result = DashManifestBuilder.build(input)

        val xml = result.manifestXml.orEmpty()
        assertTrue(xml.contains("mediaPresentationDuration=\"PT1.234S\""))
        assertTrue(xml.contains("frameRate=\"60\""))
        assertTrue(xml.contains("frameRate=\"59.94\""))
    }

    private fun validVideoTrack(): DashVideoTrack = DashVideoTrack(
        id = 80,
        baseUrl = "https://cdn.example.com/v.m4s",
        bandwidth = 1_000_000L,
        codecs = "hev1.1.6.L120.90",
        codecid = 12,
        width = 1920,
        height = 1080,
        segmentBase = DashSegmentBase(initialization = "0-999", indexRange = "1000-5678"),
    )

    private companion object {
        const val GOLDEN_MPD = """<?xml version="1.0" encoding="UTF-8"?>
<MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT123.4S" minBufferTime="PT1.5S" profiles="urn:mpeg:dash:profile:isoff-on-demand:2011">
  <Period>
    <AdaptationSet mimeType="video/mp4" contentType="video" segmentAlignment="true" startWithSAP="1">
      <Representation id="v-80-12" bandwidth="2500000" codecs="hev1.1.6.L120.90" width="1920" height="1080" frameRate="30">
        <BaseURL>https://upos-sz-mirror.bilivideo.com/v/80.m4s?e=abc&amp;uipk=5&amp;a=1</BaseURL>
        <BaseURL>https://upos-hz-mirror.bilivideo.com/v/80.m4s?e=abc&amp;uipk=5&amp;a=1</BaseURL>
        <SegmentBase indexRange="1000-5678">
          <Initialization range="0-999"/>
        </SegmentBase>
      </Representation>
      <Representation id="v-80-7" bandwidth="2000000" codecs="avc1.640028" width="1920" height="1080" frameRate="29.97">
        <BaseURL>https://upos-sz-mirror.bilivideo.com/v/80-avc.m4s?e=abc&amp;uipk=5</BaseURL>
        <SegmentBase indexRange="801-4000">
          <Initialization range="0-800"/>
        </SegmentBase>
      </Representation>
    </AdaptationSet>
    <AdaptationSet mimeType="audio/mp4" contentType="audio" lang="und" segmentAlignment="true" startWithSAP="1">
      <Representation id="a-30280" bandwidth="192000" codecs="mp4a.40.2" audioSamplingRate="48000">
        <BaseURL>https://upos-sz-mirror.bilivideo.com/a/30280.m4s?e=abc&amp;uipk=5</BaseURL>
        <BaseURL>https://upos-hz-mirror.bilivideo.com/a/30280.m4s?e=abc&amp;uipk=5</BaseURL>
        <SegmentBase indexRange="701-3000">
          <Initialization range="0-700"/>
        </SegmentBase>
      </Representation>
    </AdaptationSet>
  </Period>
</MPD>
"""
    }
}
