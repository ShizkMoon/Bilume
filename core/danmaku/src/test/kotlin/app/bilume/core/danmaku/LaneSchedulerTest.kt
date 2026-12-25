package app.bilume.core.danmaku

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LaneSchedulerTest {

    private val cache = DanmakuWidthCache(StubTextMeasurer())

    private fun layout(
        widthPx: Int = 1000,
        heightPx: Int = 1200,
        config: DanmakuConfig = DanmakuConfig(areaFraction = 1f),
        density: Float = 1f,
    ): LaneLayout = LaneLayout.create(
        DanmakuViewport.full(widthPx, heightPx, density),
        config.sanitized(),
        cache,
    )

    private fun scheduler(target: LaneLayout): LaneScheduler = LaneScheduler().apply { updateLayout(target) }

    private fun scroll(id: Long, progressMs: Int = 0, mode: DanmakuMode = DanmakuMode.Scroll): Danmaku =
        testDanmaku(id, progressMs = progressMs, mode = mode, content = "x".repeat(10))

    private fun assertClose(expected: Float, actual: Float, tolerance: Float = 0.01f, message: String = "") {
        assertTrue(abs(expected - actual) <= tolerance, "$message expected=$expected actual=$actual")
    }

    @Test
    fun `layout derives lane count and height from viewport and config`() {
        val full = layout()
        // base 16px; 36 号最大字号 = 16 * 36/25 = 23.04px；行高 ceil(23.04*1.3)=30；轨道高 ceil(30+6)=36。
        assertClose(36f, full.laneHeightPx)
        assertEquals(33, full.laneCount)

        val small = layout(heightPx = 1500)
        assertEquals(LaneLayout.MAX_LANES, small.laneCount)

        val tiny = layout(heightPx = 100, config = DanmakuConfig(areaFraction = 0.25f))
        assertEquals(0, tiny.laneCount)

        val half = layout(heightPx = 1200, config = DanmakuConfig(areaFraction = 0.5f))
        assertEquals(16, half.laneCount)

        val scaled = layout(heightPx = 1200, density = 2f, config = DanmakuConfig(areaFraction = 1f))
        // 密度 2：基准 32px；最大字号 32*36/25=46.08；行高 ceil(59.904)=60；轨道高 ceil(60+12)=72。
        assertClose(72f, scaled.laneHeightPx)
        assertEquals(16, scaled.laneCount)
    }

    @Test
    fun `scroll moves right to left with speed (W+w) over 7000ms`() {
        val target = layout()
        val scheduler = scheduler(target)
        val item = scroll(1)
        assertTrue(scheduler.schedule(item, 0, 100f, 30f, 16f))
        val entry = scheduler.activeItems.single()
        assertEquals(ScrollDir.RightToLeft, entry.dir)
        assertEquals(0, entry.lane)
        assertEquals(7000L, entry.durationMs)
        assertEquals(7000L, entry.exitMs)
        assertClose(1100f / 7000f, entry.speedPxPerMs, 1e-5f)

        scheduler.updateFrame(0)
        assertClose(1000f, entry.x)
        assertClose(3f, entry.y)

        scheduler.updateFrame(3500)
        assertClose(450f, entry.x)
        assertClose(3f, entry.y)

        scheduler.updateFrame(6999)
        assertClose(-99.842f, entry.x, 0.05f)

        scheduler.sweep(6999)
        assertEquals(1, scheduler.activeCount)
        scheduler.sweep(7000)
        assertEquals(0, scheduler.activeCount)
    }

    @Test
    fun `reverse scroll mirrors the horizontal motion`() {
        val target = layout()
        val scheduler = scheduler(target)
        val item = scroll(1, mode = DanmakuMode.Reverse)
        assertTrue(scheduler.schedule(item, 0, 100f, 30f, 16f))
        val entry = scheduler.activeItems.single()
        assertEquals(ScrollDir.LeftToRight, entry.dir)
        scheduler.updateFrame(0)
        assertClose(-100f, entry.x)

        scheduler.updateFrame(0)
        assertClose(-100f, entry.x)
        scheduler.updateFrame(3500)
        assertClose(450f, entry.x)
        scheduler.updateFrame(6999)
        assertClose(999.842f, entry.x, 0.05f)
        scheduler.sweep(7000)
        assertEquals(0, scheduler.activeCount)
    }

    @Test
    fun `same lane scroll requires horizontal gap`() {
        val target = layout(heightPx = 160, config = DanmakuConfig(areaFraction = 0.25f))
        assertEquals(1, target.laneCount)
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))

        // clearance(t) = 1100/7000 * t - 100；t=674 时 5.914 < 6，t=675 时 6.071 >= 6。
        assertFalse(scheduler.schedule(scroll(2), 674, 100f, 30f, 16f))
        assertEquals(1, scheduler.activeCount)
        assertTrue(scheduler.schedule(scroll(2), 675, 100f, 30f, 16f))
        assertEquals(2, scheduler.activeCount)
    }

    @Test
    fun `same lane catch-up boundary passes at equality and fails beyond`() {
        val target = layout(heightPx = 160, config = DanmakuConfig(areaFraction = 0.25f))
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))

        // B 在 t=2000 宽 400：vB=1400/7000；clearance = 1100/7000*2000 - 100 = 214.2857；
        // (vB-vA)*(prev.exitMs-t0) = 300/7000*5000 = 214.2857，取等号通过。
        assertTrue(scheduler.schedule(scroll(2), 2000, 400f, 30f, 16f))
        assertEquals(2, scheduler.activeCount)

        val strict = scheduler(target)
        assertTrue(strict.schedule(scroll(1), 0, 100f, 30f, 16f))
        // 宽 401：vB=1401/7000，需要 215.0 > 214.2857，追尾风险拒绝。
        assertFalse(strict.schedule(scroll(2), 2000, 401f, 30f, 16f))
        assertEquals(1, strict.activeCount)
    }

    @Test
    fun `opposite direction never shares an occupied lane before exit`() {
        val target = layout(heightPx = 160, config = DanmakuConfig(areaFraction = 0.25f))
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))
        assertFalse(scheduler.schedule(scroll(2, mode = DanmakuMode.Reverse), 3000, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(scroll(2, mode = DanmakuMode.Reverse), 7000, 100f, 30f, 16f))
    }

    @Test
    fun `greedy assignment uses the lowest free lane`() {
        val target = layout()
        val scheduler = scheduler(target)
        // 同一时刻 30 条同宽弹幕：追尾检查使每条依次落到下一轨道。
        for (index in 0 until 10) {
            assertTrue(scheduler.schedule(scroll(index.toLong()), 0, 100f, 30f, 16f))
        }
        assertEquals((0 until 10).toList(), scheduler.activeItems.map { it.lane })
    }

    @Test
    fun `fixed top scans lanes upward and bottom scans downward`() {
        val target = layout(heightPx = 288, config = DanmakuConfig(areaFraction = 0.25f))
        assertEquals(2, target.laneCount)
        val scheduler = scheduler(target)

        assertTrue(scheduler.schedule(testDanmaku(1, mode = DanmakuMode.Bottom), 0, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(testDanmaku(2, mode = DanmakuMode.Bottom), 0, 100f, 30f, 16f))
        assertEquals(listOf(1, 0), scheduler.activeItems.map { it.lane })
        assertFalse(scheduler.schedule(testDanmaku(3, mode = DanmakuMode.Top), 0, 100f, 30f, 16f))

        scheduler.updateFrame(0)
        for (entry in scheduler.activeItems) {
            assertEquals(null, entry.dir)
            assertTrue(entry.isFixed)
            assertClose(450f, entry.x)
            assertEquals(1f, entry.alpha)
            assertEquals(4500L, entry.durationMs)
            assertEquals(4500L, entry.exitMs)
        }
        // 数组内顺序：先 Bottom1(lane 1) 后 Bottom2(lane 0)；垂直居中于 36px 轨道内。
        assertClose(39f, scheduler.activeItems[0].y)
        assertClose(3f, scheduler.activeItems[1].y)
    }

    @Test
    fun `fixed danmaku occupy the lane for 4500ms and block scrolling`() {
        val target = layout(heightPx = 160, config = DanmakuConfig(areaFraction = 0.25f))
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(testDanmaku(1, mode = DanmakuMode.Bottom), 0, 100f, 30f, 16f))

        assertFalse(scheduler.schedule(scroll(2), 4499, 100f, 30f, 16f))
        assertFalse(scheduler.schedule(scroll(3, mode = DanmakuMode.Reverse), 1000, 100f, 30f, 16f))
        scheduler.sweep(4500)
        assertEquals(0, scheduler.activeCount)
        assertTrue(scheduler.schedule(scroll(4), 4500, 100f, 30f, 16f))
    }

    @Test
    fun `scrolling danmaku blocks fixed danmaku until it exits`() {
        val target = layout(heightPx = 160, config = DanmakuConfig(areaFraction = 0.25f))
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))
        assertFalse(scheduler.schedule(testDanmaku(2, mode = DanmakuMode.Top), 3000, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(testDanmaku(2, mode = DanmakuMode.Top), 7000, 100f, 30f, 16f))
        assertEquals(2, scheduler.activeCount)
    }

    @Test
    fun `advanced code and bas degrade to top fixed and unknown is rejected`() {
        val target = layout()
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(testDanmaku(1, mode = DanmakuMode.Advanced), 0, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(testDanmaku(2, mode = DanmakuMode.Code), 0, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(testDanmaku(3, mode = DanmakuMode.Bas), 0, 100f, 30f, 16f))
        assertFalse(scheduler.schedule(testDanmaku(4, mode = DanmakuMode.Unknown), 0, 100f, 30f, 16f))
        assertEquals(listOf(0, 1, 2), scheduler.activeItems.map { it.lane })
        assertTrue(scheduler.activeItems.all { it.dir == null && it.durationMs == 4500L })
    }

    @Test
    fun `oversized scroll is scheduled as a single unbroken entry`() {
        val target = layout()
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(scroll(1), 0, 1500f, 30f, 16f))
        val entry = scheduler.activeItems.single()
        assertClose(1500f, entry.widthPx)
        assertClose(2500f / 7000f, entry.speedPxPerMs, 1e-4f)
        scheduler.updateFrame(0)
        assertClose(1000f, entry.x)
        scheduler.updateFrame(1000)
        assertClose(1000f - 2500f / 7f, entry.x, 0.05f)
    }

    @Test
    fun `speed and opacity come from layout snapshot`() {
        val fast = layout(config = DanmakuConfig(areaFraction = 1f, speed = 1.5f, opacity = 0.5f))
        assertEquals(4667L, fast.scrollDurationMs)
        val scheduler = scheduler(fast)
        assertTrue(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))
        val entry = scheduler.activeItems.single()
        assertEquals(4667L, entry.durationMs)
        assertClose(0.5f, entry.alpha)
        assertTrue(entry.shadow)
        scheduler.updateFrame(0)
        assertClose(0.5f, entry.alpha)
    }

    @Test
    fun `prune removes filtered entries and trimTo drops newest`() {
        val target = layout()
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(testDanmaku(1, content = "keep"), 0, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(testDanmaku(2, content = "spam"), 0, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(testDanmaku(3, content = "keep2"), 0, 100f, 30f, 16f))

        val removed = scheduler.prune(DanmakuFilter(DanmakuConfig(blockedKeywords = listOf("SPAM"))))
        assertEquals(1, removed)
        assertEquals(listOf(1L, 3L), scheduler.activeItems.map { it.danmaku.id })

        assertEquals(1, scheduler.trimTo(1))
        assertEquals(listOf(1L), scheduler.activeItems.map { it.danmaku.id })
        assertEquals(0, scheduler.trimTo(5))
    }

    @Test
    fun `recycled entries are reused from the pool`() {
        val target = layout()
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))
        val first = scheduler.activeItems.single()
        scheduler.sweep(7000)
        assertEquals(0, scheduler.activeCount)
        assertTrue(scheduler.schedule(scroll(2), 8000, 100f, 30f, 16f))
        assertSame(first, scheduler.activeItems.single())
    }

    @Test
    fun `reset clears active entries and all lane state`() {
        val target = layout(heightPx = 160, config = DanmakuConfig(areaFraction = 0.25f))
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(testDanmaku(2, mode = DanmakuMode.Top), 7000, 100f, 30f, 16f))
        scheduler.reset()
        assertEquals(0, scheduler.activeCount)
        assertTrue(scheduler.schedule(testDanmaku(3, mode = DanmakuMode.Bottom), 7000, 100f, 30f, 16f))
        assertNull(scheduler.activeItems.single().dir)
    }

    @Test
    fun `shrinking lane count trims only out of range entries and keeps others`() {
        val target = layout(heightPx = 120, config = DanmakuConfig(areaFraction = 1f))
        assertEquals(3, target.laneCount)
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(scroll(2), 0, 100f, 30f, 16f))
        assertTrue(scheduler.schedule(scroll(3), 0, 100f, 30f, 16f))
        assertEquals(listOf(0, 1, 2), scheduler.activeItems.map { it.lane })

        scheduler.updateLayout(target.copy(laneCount = 2))
        assertEquals(2, scheduler.activeCount)
        assertEquals(listOf(1L, 2L), scheduler.activeItems.map { it.danmaku.id })
        assertEquals(listOf(0, 1), scheduler.activeItems.map { it.lane })

        scheduler.updateLayout(target.copy(laneCount = 4))
        assertEquals(2, scheduler.activeCount)
        assertEquals(listOf(1L, 2L), scheduler.activeItems.map { it.danmaku.id })
        assertTrue(scheduler.trimToLaneCount(1) == 1)
        assertEquals(listOf(1L), scheduler.activeItems.map { it.danmaku.id })
    }

    @Test
    fun `updating geometry with same lane count keeps active entries`() {
        val target = layout()
        val scheduler = scheduler(target)
        assertTrue(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))
        val entry = scheduler.activeItems.single()

        scheduler.updateLayout(target.copy(laneHeightPx = 40f, opacity = 0.5f))
        assertEquals(1, scheduler.activeCount)
        assertSame(entry, scheduler.activeItems.single())
        scheduler.updateFrame(0)
        assertClose(0.5f, entry.alpha)
    }

    @Test
    fun `empty layout rejects every entry`() {
        val scheduler = scheduler(LaneLayout.EMPTY)
        assertFalse(scheduler.schedule(scroll(1), 0, 100f, 30f, 16f))
        assertEquals(0, scheduler.activeCount)
    }
}
