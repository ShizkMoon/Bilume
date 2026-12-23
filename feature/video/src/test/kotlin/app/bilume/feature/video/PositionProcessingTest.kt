package app.bilume.feature.video

import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.player.AutoSkipPolicy
import app.bilume.core.player.AutoSkipState
import app.bilume.core.player.TimelineMark
import app.bilume.core.player.TimelineMarkKind
import app.bilume.core.player.TimelineMarkSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionProcessingTest {

    private fun mark(
        startMs: Long,
        endMs: Long,
        kind: TimelineMarkKind = TimelineMarkKind.Sponsor,
        source: TimelineMarkSource = TimelineMarkSource.SponsorBlock,
        label: String = "sponsor",
    ) = TimelineMark(
        startMs = startMs,
        endMs = endMs,
        kind = kind,
        label = label,
        source = source,
    )

    @Test
    fun `eligible mark lookup uses inclusive start and exclusive end`() {
        val first = mark(1_000L, 2_000L, label = "first")
        val second = mark(3_000L, 5_000L, label = "second")
        val index = TimelineMarkIndex.of(listOf(first, second))

        assertNull(index.eligibleMarkAt(999L))
        assertEquals(first, index.eligibleMarkAt(1_000L))
        assertEquals(first, index.eligibleMarkAt(1_999L))
        assertNull(index.eligibleMarkAt(2_000L))
        assertNull(index.eligibleMarkAt(2_999L))
        assertEquals(second, index.eligibleMarkAt(3_000L))
        assertEquals(second, index.eligibleMarkAt(4_999L))
        assertNull(index.eligibleMarkAt(5_000L))
    }

    @Test
    fun `eligible mark lookup sorts unsorted marks and skips non eligible kinds`() {
        val late = mark(6_000L, 7_000L, label = "late")
        val chapter = mark(500L, 900L, kind = TimelineMarkKind.Chapter, source = TimelineMarkSource.ViewPoints)
        val early = mark(1_000L, 2_000L, label = "early")
        val index = TimelineMarkIndex.of(listOf(late, chapter, early))

        assertEquals(early, index.eligibleMarkAt(1_500L))
        assertNull(index.eligibleMarkAt(700L))
        assertEquals(late, index.eligibleMarkAt(6_500L))
    }

    @Test
    fun `eligible mark lookup prefers earliest start when marks overlap`() {
        val outer = mark(1_000L, 5_000L, label = "outer")
        val inner = mark(2_000L, 3_000L, label = "inner")
        val index = TimelineMarkIndex.of(listOf(outer, inner))

        assertEquals(outer, index.eligibleMarkAt(2_500L))
        assertEquals(outer, index.eligibleMarkAt(4_000L))
        assertNull(index.eligibleMarkAt(5_000L))
    }

    @Test
    fun `auto skip decision skips enabled mark once and respects protection window`() {
        val sponsor = mark(10_000L, 20_000L, label = "赞助")
        val next = mark(25_000L, 30_000L, label = "下一段")
        val index = TimelineMarkIndex.of(listOf(sponsor, next))
        val enabledKinds = setOf(TimelineMarkKind.Sponsor)

        val decision = decideAutoSkipAt(
            index = index,
            positionMs = 12_000L,
            enabledKinds = enabledKinds,
            state = AutoSkipState(),
            nowMs = 5_000L,
        )
        assertEquals(sponsor, decision?.mark)
        assertEquals(20_000L, decision?.targetPositionMs)
        assertEquals(5_000L, decision?.nextState?.lastSkipAtMs)
        assertTrue(AutoSkipPolicy.keyOf(sponsor) in (decision?.nextState?.skipped ?: emptySet()))

        val blockedByProtection = decideAutoSkipAt(
            index = index,
            positionMs = 26_000L,
            enabledKinds = enabledKinds,
            state = decision!!.nextState,
            nowMs = 6_000L,
        )
        assertNull(blockedByProtection)

        val afterWindow = decideAutoSkipAt(
            index = index,
            positionMs = 26_000L,
            enabledKinds = enabledKinds,
            state = decision.nextState,
            nowMs = 8_000L,
        )
        assertEquals(next, afterWindow?.mark)

        val alreadySkipped = decideAutoSkipAt(
            index = index,
            positionMs = 12_000L,
            enabledKinds = enabledKinds,
            state = decision.nextState,
            nowMs = 20_000L,
        )
        assertNull(alreadySkipped)
    }

    @Test
    fun `auto skip decision ignores disabled kinds and empty categories`() {
        val sponsor = mark(10_000L, 20_000L)
        val index = TimelineMarkIndex.of(listOf(sponsor))

        assertNull(
            decideAutoSkipAt(
                index = index,
                positionMs = 12_000L,
                enabledKinds = emptySet(),
                state = AutoSkipState(),
                nowMs = 0L,
            ),
        )
        assertNull(
            decideAutoSkipAt(
                index = index,
                positionMs = 12_000L,
                enabledKinds = setOf(TimelineMarkKind.Intro),
                state = AutoSkipState(),
                nowMs = 0L,
            ),
        )
    }

    @Test
    fun `prefetch boundary follows normal and fast playback thresholds`() {
        val segment = DanmakuProtocolConfig.SEGMENT_DURATION_MS
        assertFalse(
            isNearPrefetchBoundary(
                positionMs = segment - DanmakuProtocolConfig.PREFETCH_NEXT_REMAINING_MS - 1L,
                segmentIndex = 0,
                speed = 1f,
            ),
        )
        assertTrue(
            isNearPrefetchBoundary(
                positionMs = segment - DanmakuProtocolConfig.PREFETCH_NEXT_REMAINING_MS,
                segmentIndex = 0,
                speed = 1f,
            ),
        )
        assertFalse(
            isNearPrefetchBoundary(
                positionMs = segment - DanmakuProtocolConfig.PREFETCH_SECOND_REMAINING_MS - 1L,
                segmentIndex = 0,
                speed = DanmakuProtocolConfig.FAST_PLAYBACK_SPEED,
            ),
        )
        assertTrue(
            isNearPrefetchBoundary(
                positionMs = segment - DanmakuProtocolConfig.PREFETCH_SECOND_REMAINING_MS,
                segmentIndex = 0,
                speed = DanmakuProtocolConfig.FAST_PLAYBACK_SPEED,
            ),
        )
        assertFalse(isNearPrefetchBoundary(positionMs = segment, segmentIndex = 1, speed = 1f))
    }
}
