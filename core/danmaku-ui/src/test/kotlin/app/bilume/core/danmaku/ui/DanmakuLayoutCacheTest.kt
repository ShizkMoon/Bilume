package app.bilume.core.danmaku.ui

import app.bilume.core.danmaku.DanmakuDisplayLimits
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class DanmakuLayoutCacheTest {

    private class FakeMeasurer {
        var calls = 0
        fun measure(content: String, fontSizePx: Float): String {
            calls++
            return "$content@$fontSizePx"
        }
    }

    @Test
    fun `cache hit does not measure again`() {
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(measure = measurer::measure)
        cache.beginFrame()
        val first = cache.getOrMeasure("弹幕", 16f)
        val second = cache.getOrMeasure("弹幕", 16f)
        assertEquals("弹幕@16.0", first)
        assertEquals(first, second)
        assertEquals(1, measurer.calls)
        assertEquals(1, cache.size)
    }

    @Test
    fun `same content with different font size uses separate entries`() {
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(measure = measurer::measure)
        cache.beginFrame()
        assertEquals("弹幕@16.0", cache.getOrMeasure("弹幕", 16f))
        assertEquals("弹幕@36.0", cache.getOrMeasure("弹幕", 36f))
        assertEquals(2, measurer.calls)
        assertEquals(2, cache.size)
    }

    @Test
    fun `per frame budget defers measurements until next frame`() {
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(defaultMaxNewPerFrame = 2, measure = measurer::measure)
        cache.beginFrame()
        assertNotNull(cache.getOrMeasure("a", 16f))
        assertNotNull(cache.getOrMeasure("b", 16f))
        assertNull(cache.getOrMeasure("c", 16f))
        assertEquals(2, measurer.calls)
        assertEquals(2, cache.size)

        cache.beginFrame()
        assertNotNull(cache.getOrMeasure("c", 16f))
        assertEquals(3, measurer.calls)
        assertEquals(3, cache.size)
    }

    @Test
    fun `beginFrame accepts a reduced budget for degraded quality`() {
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(defaultMaxNewPerFrame = 12, measure = measurer::measure)
        cache.beginFrame(maxNewPerFrame = 1)
        assertNotNull(cache.getOrMeasure("a", 16f))
        assertNull(cache.getOrMeasure("b", 16f))
        assertEquals(1, measurer.calls)

        cache.beginFrame()
        assertNotNull(cache.getOrMeasure("b", 16f))
        assertEquals(2, measurer.calls)
    }

    @Test
    fun `lru evicts least recently used content when over capacity`() {
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(maxEntries = 2, measure = measurer::measure)
        cache.beginFrame()
        cache.getOrMeasure("a", 16f)
        cache.getOrMeasure("b", 16f)
        // 访问 a，使 b 成为最久未使用。
        cache.getOrMeasure("a", 16f)
        cache.getOrMeasure("c", 16f)
        assertEquals(2, cache.size)
        assertEquals(3, measurer.calls)

        cache.beginFrame()
        assertNotNull(cache.getOrMeasure("a", 16f))
        assertNotNull(cache.getOrMeasure("c", 16f))
        assertEquals(3, measurer.calls)

        cache.beginFrame()
        assertNotNull(cache.getOrMeasure("b", 16f))
        assertEquals(4, measurer.calls)
    }

    @Test
    fun `clear removes all entries`() {
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(measure = measurer::measure)
        cache.beginFrame()
        cache.getOrMeasure("a", 16f)
        assertTrue(cache.size == 1)
        cache.clear()
        assertEquals(0, cache.size)
        cache.beginFrame()
        cache.getOrMeasure("a", 16f)
        assertEquals(2, measurer.calls)
    }

    @Test
    fun `default capacity covers a full segment window`() {
        assertTrue(DanmakuLayoutCache.DEFAULT_MAX_ENTRIES >= 4096)
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(measure = measurer::measure)
        for (batch in 0 until 20) {
            cache.beginFrame()
            for (slot in 0 until 10) {
                val index = batch * 10 + slot
                assertNotNull(cache.getOrMeasure("t$index", 16f))
            }
        }
        assertEquals(200, cache.size)
        assertEquals(200, measurer.calls)
    }

    @Test
    fun `beginFrame caps a larger requested budget at the configured limit`() {
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(defaultMaxNewPerFrame = 2, measure = measurer::measure)
        cache.beginFrame(maxNewPerFrame = 100)
        assertNotNull(cache.getOrMeasure("a", 16f))
        assertNotNull(cache.getOrMeasure("b", 16f))
        assertNull(cache.getOrMeasure("c", 16f))
        assertEquals(2, measurer.calls)
    }

    @Test
    fun `overlong content bypasses cache but still returns a measurement`() {
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(measure = measurer::measure)
        val longText = "x".repeat(DanmakuDisplayLimits.MAX_CONTENT_CODE_POINTS + 1)
        cache.beginFrame()
        val first = cache.getOrMeasure(longText, 16f)
        assertNotNull(first)
        assertEquals(0, cache.size)
        cache.beginFrame()
        cache.getOrMeasure(longText, 16f)
        assertEquals(2, measurer.calls)
        assertEquals(0, cache.size)

        cache.getOrMeasure("ok", 16f)
        cache.getOrMeasure("ok", 16f)
        assertEquals(1, cache.size)
        assertEquals(3, measurer.calls)
    }

    @Test
    fun `invalid font sizes are normalized`() {
        val measurer = FakeMeasurer()
        val cache = DanmakuLayoutCache(measure = measurer::measure)
        cache.beginFrame()
        assertEquals("x@1.0", cache.getOrMeasure("x", Float.NaN))
        assertEquals("x@1.0", cache.getOrMeasure("x", -4f))
        assertEquals(1, measurer.calls)
    }
}
