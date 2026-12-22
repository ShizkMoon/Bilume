package app.bilume.core.danmaku.ui

import app.bilume.core.danmaku.DanmakuConfig
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame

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
}
