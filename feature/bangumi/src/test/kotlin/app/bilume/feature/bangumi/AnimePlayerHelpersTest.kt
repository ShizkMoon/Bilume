package app.bilume.feature.bangumi

import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.player.PlayableMedia
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnimePlayerHelpersTest {

    @Test
    fun formatPlaybackTime_formatsMinutesAndSeconds() {
        assertEquals("00:00", formatPlaybackTime(0L))
        assertEquals("00:00", formatPlaybackTime(999L))
        assertEquals("00:01", formatPlaybackTime(1_000L))
        assertEquals("00:59", formatPlaybackTime(59_999L))
        assertEquals("01:00", formatPlaybackTime(60_000L))
        assertEquals("01:01", formatPlaybackTime(61_000L))
        assertEquals("59:59", formatPlaybackTime(3_599_999L))
    }

    @Test
    fun formatPlaybackTime_formatsHoursWhenNeeded() {
        assertEquals("01:00:00", formatPlaybackTime(3_600_000L))
        assertEquals("01:01:01", formatPlaybackTime(3_661_000L))
        assertEquals("10:00:00", formatPlaybackTime(36_000_000L))
    }

    @Test
    fun formatPlaybackTime_clampsNegativeToZero() {
        assertEquals("00:00", formatPlaybackTime(-1L))
        assertEquals("00:00", formatPlaybackTime(-120_000L))
    }

    @Test
    fun nextSpeed_cyclesThroughPreviewSpeeds() {
        assertEquals(1.25f, nextSpeed(1.0f))
        assertEquals(1.5f, nextSpeed(1.25f))
        assertEquals(2.0f, nextSpeed(1.5f))
        assertEquals(1.0f, nextSpeed(2.0f))
    }

    @Test
    fun nextSpeed_recoversFromInvalidInput() {
        assertEquals(1.0f, nextSpeed(Float.NaN))
        assertEquals(1.0f, nextSpeed(Float.POSITIVE_INFINITY))
    }

    @Test
    fun planDanmakuWindow_unknownDurationSkipsPrefetch() {
        assertEquals(
            DanmakuWindowPlan(currentSegment = 0, prefetchSegment = null),
            planDanmakuWindow(positionMs = 359_000L, durationMs = 0L),
        )
    }

    @Test
    fun planDanmakuWindow_prefetchesNextSegmentNearSegmentEnd() {
        val durationMs = 1_200_000L
        assertEquals(DanmakuWindowPlan(0, null), planDanmakuWindow(269_000L, durationMs))
        assertEquals(DanmakuWindowPlan(0, 1), planDanmakuWindow(270_000L, durationMs))
        assertEquals(DanmakuWindowPlan(1, 2), planDanmakuWindow(700_000L, durationMs))
        assertEquals(DanmakuWindowPlan(1, null), planDanmakuWindow(360_000L, durationMs))
    }

    @Test
    fun planDanmakuWindow_usesShorterThresholdAtFastPlayback() {
        val durationMs = 1_200_000L
        val remaining60s = 300_000L
        assertEquals(DanmakuWindowPlan(0, 1), planDanmakuWindow(remaining60s, durationMs, speed = 1f))
        assertEquals(DanmakuWindowPlan(0, null), planDanmakuWindow(remaining60s, durationMs, speed = 1.5f))
        assertEquals(
            DanmakuWindowPlan(0, 1),
            planDanmakuWindow(
                DanmakuProtocolConfig.SEGMENT_DURATION_MS - DanmakuProtocolConfig.PREFETCH_SECOND_REMAINING_MS,
                durationMs,
                speed = 1.5f,
            ),
        )
    }

    @Test
    fun planDanmakuWindow_doesNotPrefetchPastLastSegment() {
        val durationMs = 600_000L
        assertEquals(DanmakuWindowPlan(1, null), planDanmakuWindow(590_000L, durationMs))
    }

    @Test
    fun planDanmakuWindow_clampsNegativePosition() {
        assertEquals(DanmakuWindowPlan(0, null), planDanmakuWindow(-100_000L, 600_000L))
    }

    @Test
    fun segmentLoadTracker_retriesAfterLeavingFailedSegment() {
        val tracker = DanmakuSegmentLoadTracker()
        assertTrue(tracker.enterSegment(0))
        assertTrue(tracker.canRequest(0))
        tracker.onFailure(0)
        assertFalse(tracker.canRequest(0))
        assertFalse(tracker.enterSegment(0))
        assertFalse(tracker.canRequest(0))

        assertTrue(tracker.enterSegment(1))
        assertTrue(tracker.canRequest(1))
        assertTrue(tracker.enterSegment(0))
        assertTrue(tracker.canRequest(0))
    }

    @Test
    fun segmentLoadTracker_blocksFailedPrefetchUntilSegmentEntered() {
        val tracker = DanmakuSegmentLoadTracker()
        assertTrue(tracker.enterSegment(0))
        tracker.onFailure(1)
        assertFalse(tracker.canRequest(1))
        assertEquals(false, tracker.enterSegment(0))
        assertTrue(tracker.enterSegment(1))
        assertTrue(tracker.canRequest(1))
        tracker.onSuccess(1)
        assertTrue(tracker.canRequest(1))
    }

    @Test
    fun isHlsUrl_matchesM3u8KeywordIgnoringCase() {
        assertTrue(isHlsUrl("https://cdn.example.com/master.m3u8?token=1"))
        assertTrue(isHlsUrl("https://cdn.example.com/stream?format=M3U8"))
        assertFalse(isHlsUrl("https://cdn.example.com/video.mp4"))
        assertFalse(isHlsUrl(""))
    }

    @Test
    fun resolveMedia_buildsHlsWithHeaders() {
        val headers = mapOf(
            "Referer" to "https://site.example.com/ep/1",
            "User-Agent" to AnimeStreamUrlDetector.MOBILE_UA,
        )
        val media = resolveMedia("https://cdn.example.com/master.m3u8", headers)
        val hls = assertIs<PlayableMedia.Hls>(media)
        assertEquals("https://cdn.example.com/master.m3u8", hls.url)
        assertEquals(headers, hls.headers)
    }

    @Test
    fun resolveMedia_buildsProgressiveWithHeaders() {
        val headers = mapOf("Referer" to "https://site.example.com/ep/1")
        val media = resolveMedia("https://cdn.example.com/ep1.mp4", headers)
        val progressive = assertIs<PlayableMedia.Progressive>(media)
        assertEquals("https://cdn.example.com/ep1.mp4", progressive.videoUrl)
        assertNull(progressive.audioUrl)
        assertEquals(headers, progressive.headers)
    }
}
