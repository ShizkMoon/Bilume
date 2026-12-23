package app.bilume.feature.video

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.data.danmaku.DanmakuSendPhase
import app.bilume.core.data.danmaku.PendingDanmaku
import app.bilume.core.datastore.CodecPreference
import app.bilume.core.datastore.DanmakuPreferences
import app.bilume.core.datastore.DanmakuType
import app.bilume.core.datastore.VideoQuality
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.player.PlayerState
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.player.TimelineMarkSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoModelsTest {

    @Test
    fun `two pane layout follows width class and medium height rule`() {
        assertFalse(useTwoPaneMediaLayout(411f, 915f))
        assertFalse(useTwoPaneMediaLayout(599f, 300f))
        assertFalse(useTwoPaneMediaLayout(600f, 480f))
        assertTrue(useTwoPaneMediaLayout(600f, 400f))
        assertTrue(useTwoPaneMediaLayout(840f, 1000f))
        assertTrue(useTwoPaneMediaLayout(1200f, 800f))
        assertTrue(useTwoPaneMediaLayout(1600f, 1200f))
    }

    @Test
    fun `resume policy skips short and near end progress`() {
        val policy = ResumePolicy()
        assertEquals(0L, policy.resumePosition(null, 600_000L))
        assertEquals(0L, policy.resumePosition(5_000L, 600_000L))
        assertEquals(0L, policy.resumePosition(1_000L, 600_000L))
        assertEquals(10_000L, policy.resumePosition(10_000L, 600_000L))
        assertEquals(0L, policy.resumePosition(570_000L, 600_000L))
        assertEquals(0L, policy.resumePosition(599_000L, 600_000L))
        assertEquals(10_000L, policy.resumePosition(10_000L, 0L))
    }

    @Test
    fun `quality options gate high qualities behind login`() {
        val locked = qualityOptions.filter { it.requiresLogin }.map { it.quality }
        assertEquals(listOf(VideoQuality.P1080, VideoQuality.P1080Plus, VideoQuality.P4K), locked)
        assertEquals("1080P", qualityLabel(VideoQuality.P1080))
        assertEquals("4K", qualityLabel(VideoQuality.P4K))
        assertEquals("画质 自动", qualityLabel(VideoQuality.Auto))
        assertEquals("HEVC", codecLabel(CodecPreference.Hevc))
        assertEquals("编码 自动", codecLabel(CodecPreference.Auto))
    }

    @Test
    fun `speed and time formatting`() {
        assertEquals("1x", formatSpeed(1f))
        assertEquals("1.5x", formatSpeed(1.5f))
        assertEquals("0.75x", formatSpeed(0.75f))
        assertEquals("2x", formatSpeed(2f))
        assertEquals("1.25x", formatSpeed(1.25f))
        assertEquals("0.65x", formatSpeed(0.65f))
        assertEquals("1.15x", formatSpeed(1.15f))
        assertEquals("0.05x", formatSpeed(0.05f))
        assertEquals("00:00", formatPlaybackTime(0L))
        assertEquals("01:05", formatPlaybackTime(65_000L))
        assertEquals("1:01:05", formatPlaybackTime(3_665_000L))
        assertEquals("00:00", formatPlaybackTime(-5_000L))
    }

    @Test
    fun `playback speed clamps and quantizes to 005 step`() {
        assertEquals(0.5f, quantizePlaybackSpeed(0.1f), 0.0001f)
        assertEquals(0.5f, quantizePlaybackSpeed(-1f), 0.0001f)
        assertEquals(2f, quantizePlaybackSpeed(3f), 0.0001f)
        assertEquals(1.25f, quantizePlaybackSpeed(1.25f), 0.0001f)
        assertEquals(1.35f, quantizePlaybackSpeed(1.33f), 0.0001f)
        assertEquals(1.1f, quantizePlaybackSpeed(1.12f), 0.0001f)
        assertEquals(0.65f, quantizePlaybackSpeed(0.66f), 0.0001f)
        assertEquals(1f, quantizePlaybackSpeed(Float.NaN), 0.0001f)
        assertEquals(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f), playbackSpeedOptions)
    }

    @Test
    fun `unknown duration formats as placeholder`() {
        assertEquals("--:--", formatPlaybackDuration(0L))
        assertEquals("--:--", formatPlaybackDuration(-1_000L))
        assertEquals("01:05", formatPlaybackDuration(65_000L))
        assertEquals("1:01:05", formatPlaybackDuration(3_665_000L))
        val unknownReady = PlayerState.Ready(
            durationMs = 0L,
            playWhenReady = true,
            isPlaying = false,
            isBuffering = true,
            speed = 1f,
        )
        assertEquals("--:--", formatPlaybackDuration(unknownReady.durationOrZero(0L)))
        assertEquals("00:00", formatPlaybackTime(0L))
    }

    @Test
    fun `player state mapping helpers`() {
        val ready = PlayerState.Ready(600_000L, playWhenReady = true, isPlaying = true, isBuffering = false, speed = 1f)
        assertTrue(ready.isPlayingState())
        assertFalse(ready.isBufferingState())
        assertEquals(600_000L, ready.durationOrZero(1L))
        assertTrue(ready.copy(isPlaying = false, isBuffering = true).isBufferingState())
        assertFalse(ready.copy(isPlaying = false).isPlayingState())
        assertTrue(PlayerState.Preparing.isBufferingState())
        assertTrue(PlayerState.Preparing.durationOrZero(42L) == 42L)
        assertTrue(PlayerState.Ended(120_000L).durationOrZero(42L) == 120_000L)
    }

    @Test
    fun `login related errors`() {
        assertTrue(AppError.LoginRequired.isLoginRelated())
        assertTrue(AppError.Media(code = -101, kind = MediaErrorKind.LoginRequired).isLoginRelated())
        assertTrue(AppError.Api(code = -101, message = "", kind = ApiErrorKind.Unauthorized).isLoginRelated())
        assertFalse(AppError.NetworkUnavailable.isLoginRelated())
        assertFalse(AppError.Media(code = -404, kind = MediaErrorKind.Copyright).isLoginRelated())
    }

    @Test
    fun `danmaku preferences map to engine config`() {
        val prefs = DanmakuPreferences(
            enabled = true,
            opacity = 0.6f,
            fontScale = 1.2f,
            speed = 1.25f,
            areaFraction = 0.5f,
            blockedTypes = setOf(DanmakuType.Scroll, DanmakuType.Bas),
            blockedKeywords = listOf("剧透"),
            blockedRegex = listOf("^广告"),
            blockedColors = setOf(0xFF0000),
            minWeight = 3,
            shadow = false,
        )
        val config = prefs.toDanmakuConfig()
        assertTrue(config.enabled)
        assertEquals(0.6f, config.opacity, 0.001f)
        assertEquals(1.2f, config.fontScale, 0.001f)
        assertEquals(1.25f, config.speed, 0.001f)
        assertEquals(0.5f, config.areaFraction, 0.001f)
        assertEquals(setOf(DanmakuMode.Scroll, DanmakuMode.Bas), config.blockedModes)
        assertEquals(listOf("剧透"), config.blockedKeywords)
        assertEquals(listOf("^广告"), config.blockedRegex)
        assertEquals(setOf(0xFF0000), config.blockedColors)
        assertEquals(3, config.minWeight)
        assertFalse(config.shadow)
        assertEquals(DanmakuMode.Top, DanmakuType.Top.toDanmakuMode())
        assertFalse(prefs.copy(enabled = false).toDanmakuConfig().enabled)
    }

    @Test
    fun `merge timeline marks dedupes and sorts`() {
        val a = TimelineMark(10_000L, 20_000L, TimelineMarkKind.Sponsor, "赞助", TimelineMarkSource.SponsorBlock)
        val b = TimelineMark(0L, 5_000L, TimelineMarkKind.Intro, "片头", TimelineMarkSource.SponsorBlock)
        val merged = mergeTimelineMarks(immediate = listOf(a), stored = listOf(a, b))
        assertEquals(listOf(b, a), merged)
    }

    @Test
    fun `merge pending danmaku adds fresh pending and skips matched or expired`() {
        val serverItem = Danmaku(
            id = 1L,
            progressMs = 10_000,
            mode = DanmakuMode.Scroll,
            content = "匹配",
        )
        val matched = PendingDanmaku(
            localId = -1L,
            cid = 1001L,
            content = "匹配",
            progressMs = 10_500,
            mode = DanmakuMode.Scroll,
            createdAtMs = 0L,
            expiresAtMs = 60_000L,
            phase = DanmakuSendPhase.Submitting,
        )
        val fresh = PendingDanmaku(
            localId = -2L,
            cid = 1001L,
            content = "新弹幕",
            progressMs = 370_000,
            mode = DanmakuMode.Top,
            createdAtMs = 0L,
            expiresAtMs = 60_000L,
            phase = DanmakuSendPhase.Submitting,
        )
        val expired = fresh.copy(localId = -3L, content = "过期", expiresAtMs = 1_000L)
        val merged = mergePendingDanmaku(
            segments = mapOf(0 to listOf(serverItem)),
            pending = listOf(matched, fresh, expired),
            nowMs = 5_000L,
        )
        assertEquals(listOf(serverItem), merged[0])
        assertEquals(1, merged[1]?.size)
        val added = merged[1]!!.single()
        assertEquals(-2L, added.id)
        assertEquals("新弹幕", added.content)
        assertEquals(DanmakuMode.Top, added.mode)
        assertEquals(1, DanmakuProtocolConfig.segmentIndexAt(370_000L))
    }

}
