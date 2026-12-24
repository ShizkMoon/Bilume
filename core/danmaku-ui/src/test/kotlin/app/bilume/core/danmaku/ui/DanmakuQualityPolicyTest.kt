package app.bilume.core.danmaku.ui

import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.danmaku.DanmakuSession
import app.bilume.core.danmaku.DanmakuTextMetrics
import app.bilume.core.danmaku.DanmakuViewport
import app.bilume.core.danmaku.DanmakuWidthCache
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue

class DanmakuQualityPolicyTest {

    private val slow = DanmakuQualityPolicy.DEFAULT_SLOW_FRAME_NANOS
    private val fast = DanmakuQualityPolicy.DEFAULT_RECOVER_FRAME_NANOS / 2

    @Test
    fun `initial level keeps config and full measurement budget`() {
        val policy = DanmakuQualityPolicy()
        val config = DanmakuConfig(shadow = true)
        assertEquals(0, policy.level)
        assertEquals(12, policy.measurementBudget)
        assertSame(config, policy.effectiveConfig(config))
    }

    @Test
    fun `sustained slow frames degrade shadow and measurement budget stepwise`() {
        val policy = DanmakuQualityPolicy()
        val config = DanmakuConfig(shadow = true)
        val framesToDegrade = DanmakuQualityPolicy.DEFAULT_SLOW_FRAMES_TO_DEGRADE

        var now = 0L
        repeat(framesToDegrade - 1) {
            policy.recordFrame(slow, now)
            now += 16_000_000L
        }
        assertEquals(0, policy.level)

        policy.recordFrame(slow, now)
        now += 16_000_000L
        assertEquals(1, policy.level)
        assertEquals(8, policy.measurementBudget)
        val reduced = policy.effectiveConfig(config)
        assertFalse(reduced.shadow)
        assertSame(reduced, policy.effectiveConfig(config))

        repeat(framesToDegrade) {
            policy.recordFrame(slow, now)
            now += 16_000_000L
        }
        assertEquals(2, policy.level)
        assertEquals(4, policy.measurementBudget)

        repeat(framesToDegrade * 2) {
            policy.recordFrame(slow, now)
            now += 16_000_000L
        }
        assertEquals(DanmakuQualityPolicy.MAX_LEVEL, policy.level)
    }

    @Test
    fun `fast frames recover after holding period`() {
        val policy = DanmakuQualityPolicy()
        var now = 0L
        repeat(DanmakuQualityPolicy.DEFAULT_SLOW_FRAMES_TO_DEGRADE) {
            policy.recordFrame(slow, now)
            now += 16_000_000L
        }
        assertEquals(1, policy.level)

        val hold = DanmakuQualityPolicy.DEFAULT_RECOVER_HOLD_NANOS
        // 快帧保持不足 30s 不恢复。
        policy.recordFrame(fast, now)
        now += hold - 1_000_000L
        policy.recordFrame(fast, now)
        assertEquals(1, policy.level)

        // 中途出现一次非快帧，重新计时。
        policy.recordFrame(slow - 1L, now)
        now += hold
        policy.recordFrame(fast, now)
        assertEquals(1, policy.level)

        now += hold
        policy.recordFrame(fast, now)
        assertEquals(0, policy.level)
        assertEquals(12, policy.measurementBudget)
    }

    @Test
    fun `config without shadow is returned unchanged when degraded`() {
        val policy = DanmakuQualityPolicy()
        var now = 0L
        repeat(DanmakuQualityPolicy.DEFAULT_SLOW_FRAMES_TO_DEGRADE) {
            policy.recordFrame(slow, now)
            now += 16_000_000L
        }
        assertEquals(1, policy.level)
        val config = DanmakuConfig(shadow = false)
        assertSame(config, policy.effectiveConfig(config))
        assertFalse(config.shadow)
    }

    @Test
    fun `slow measurement samples degrade level and lower the active cap`() {
        val delegate = DanmakuWidthCache()
        val slowMetrics = object : DanmakuTextMetrics {
            override fun beginFrame(maxNewPerFrame: Int) = delegate.beginFrame(maxNewPerFrame)
            override fun widthPx(content: String, fontSizePx: Float): Float? {
                Thread.sleep(4L)
                return delegate.widthPx(content, fontSizePx)
            }
            override fun heightPx(fontSizePx: Float): Float = delegate.heightPx(fontSizePx)
            override fun clear() = delegate.clear()
        }
        val session = DanmakuSession(slowMetrics)
        val viewport = DanmakuViewport.full(1000, 1500, 1f)
        val config = DanmakuConfig(areaFraction = 1f, maxActive = 18)
        val items = (1..20).map { index ->
            Danmaku(index.toLong(), (index - 1) * 100, DanmakuMode.Scroll, "slow-$index")
        }
        session.loadSegment(0, items)
        val policy = DanmakuQualityPolicy()
        val frames = DanmakuQualityPolicy.DEFAULT_SLOW_FRAMES_TO_DEGRADE
        var now = 0L
        var time = 0L

        repeat(frames) {
            session.frameAt(time, viewport, config)
            assertTrue(session.lastFrameMeasurementNanos >= 4_000_000L)
            policy.recordFrame(fast, now)
            policy.recordMeasurement(session.lastFrameMeasurementNanos, now)
            session.setQualityLevel(policy.level)
            now += 16_000_000L
            time += 100L
        }

        assertEquals(1, policy.level)
        assertEquals(8, session.measurementBudget)
        assertEquals(13, session.activeCount)
        assertTrue(session.frameAt(time, viewport, config).activeCount <= 13)
    }
}
