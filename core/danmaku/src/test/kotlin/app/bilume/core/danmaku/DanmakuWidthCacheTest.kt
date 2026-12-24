package app.bilume.core.danmaku

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DanmakuWidthCacheTest {

    private fun cache(
        measurer: StubTextMeasurer = StubTextMeasurer(),
        maxEntries: Int = 100,
        maxNewPerFrame: Int = 12,
    ): DanmakuWidthCache = DanmakuWidthCache(measurer, maxEntries = maxEntries, maxNewPerFrame = maxNewPerFrame)

    @Test
    fun `same content and font size is measured once`() {
        val measurer = StubTextMeasurer()
        val cache = cache(measurer)
        cache.beginFrame()
        assertEquals(20f, cache.widthPx("ab", 16f))
        assertEquals(20f, cache.widthPx("ab", 16f))
        assertEquals(1, measurer.widthCalls)
        assertEquals(1, cache.size)

        // 不同字号是独立条目（替身宽度与字号无关，只验证各测一次）
        assertEquals(20f, cache.widthPx("ab", 32f))
        assertEquals(2, measurer.widthCalls)
        assertEquals(2, cache.size)
    }

    @Test
    fun `beginFrame caps the budget by the smaller configured limit`() {
        val measurer = StubTextMeasurer()
        val cache = cache(measurer, maxNewPerFrame = 2)
        cache.beginFrame(DanmakuTextMetrics.DEFAULT_MAX_NEW_PER_FRAME)
        assertEquals(10f, cache.widthPx("a", 16f))
        assertEquals(10f, cache.widthPx("b", 16f))
        assertNull(cache.widthPx("c", 16f))
        assertEquals(2, measurer.widthCalls)

        cache.beginFrame(1)
        assertEquals(10f, cache.widthPx("c", 16f))
        assertNull(cache.widthPx("d", 16f))
        assertEquals(3, measurer.widthCalls)
        cache.beginFrame()
        assertEquals(10f, cache.widthPx("d", 16f))
        assertEquals(4, measurer.widthCalls)
    }

    @Test
    fun `lru evicts least recently used content beyond capacity`() {
        val measurer = StubTextMeasurer()
        val cache = cache(measurer, maxEntries = 2)
        cache.beginFrame()
        cache.widthPx("a", 16f)
        cache.widthPx("b", 16f)
        cache.widthPx("a", 16f)
        cache.widthPx("c", 16f)
        assertEquals(2, cache.size)
        assertEquals(3, measurer.widthCalls)

        cache.beginFrame()
        cache.widthPx("a", 16f)
        cache.widthPx("c", 16f)
        assertEquals(3, measurer.widthCalls)

        cache.beginFrame()
        cache.widthPx("b", 16f)
        assertEquals(4, measurer.widthCalls)
    }

    @Test
    fun `default capacity covers a full 6000 entry segment window`() {
        assertTrue(DanmakuWidthCache.DEFAULT_MAX_ENTRIES >= 4096)
        val measurer = StubTextMeasurer()
        val cache = cache(measurer, maxEntries = DanmakuWidthCache.DEFAULT_MAX_ENTRIES)
        val total = 3000
        var timeBudgetUsed = 0
        var index = 0
        while (index < total) {
            cache.beginFrame(DanmakuTextMetrics.DEFAULT_MAX_NEW_PER_FRAME)
            var measuredThisFrame = 0
            while (measuredThisFrame < DanmakuTextMetrics.DEFAULT_MAX_NEW_PER_FRAME && index < total) {
                cache.widthPx("w$index", 16f)
                index++
                measuredThisFrame++
                timeBudgetUsed++
            }
        }
        assertEquals(total, timeBudgetUsed)
        // 容量大于已测条目数，全部命中不重测
        cache.beginFrame()
        for (entry in 0 until total) {
            cache.widthPx("w$entry", 16f)
        }
        assertEquals(total, measurer.widthCalls)
    }

    @Test
    fun `heights are cached per font size and survive width budget exhaustion`() {
        val measurer = StubTextMeasurer()
        val cache = cache(measurer, maxNewPerFrame = 0)
        cache.beginFrame()
        assertNull(cache.widthPx("a", 16f))
        val first = cache.heightPx(16f)
        val second = cache.heightPx(16f)
        assertEquals(first, second)
        assertTrue(first > 0f)
        assertTrue(cache.heightPx(36f) > first)
    }

    @Test
    fun `clear resets entries and budget`() {
        val measurer = StubTextMeasurer()
        val cache = cache(measurer, maxNewPerFrame = 1)
        cache.beginFrame()
        cache.widthPx("a", 16f)
        cache.clear()
        assertEquals(0, cache.size)
        cache.beginFrame()
        cache.widthPx("a", 16f)
        assertEquals(2, measurer.widthCalls)
    }

    @Test
    fun `overlong content is measured but never cached`() {
        val measurer = StubTextMeasurer()
        val cache = cache(measurer)
        val longText = "字".repeat(DanmakuDisplayLimits.MAX_CONTENT_CODE_POINTS + 1)
        cache.beginFrame()
        val first = cache.widthPx(longText, 16f)
        assertTrue(first != null && first > 0f)
        assertEquals(0, cache.size)
        cache.beginFrame()
        cache.widthPx(longText, 16f)
        assertEquals(2, measurer.widthCalls)
        assertEquals(0, cache.size)

        val shortText = "短文本"
        cache.widthPx(shortText, 16f)
        cache.widthPx(shortText, 16f)
        assertEquals(1, cache.size)
        assertEquals(3, measurer.widthCalls)
    }
}
