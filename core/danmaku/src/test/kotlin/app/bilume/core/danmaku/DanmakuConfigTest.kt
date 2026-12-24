package app.bilume.core.danmaku

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DanmakuConfigTest {

    @Test
    fun `defaults follow documented values`() {
        val config = DanmakuConfig()
        assertEquals(true, config.enabled)
        assertEquals(1f, config.opacity)
        assertEquals(1f, config.fontScale)
        assertEquals(1f, config.speed)
        assertEquals(0.75f, config.areaFraction)
        assertEquals(0, config.minWeight)
        assertEquals(setOf(0), config.allowedPools)
        assertEquals(setOf(DanmakuMode.Advanced, DanmakuMode.Code, DanmakuMode.Bas), config.blockedModes)
        assertEquals(300, config.maxActive)
        assertEquals(64, config.maxSpawnPerFrame)
        assertTrue(config.blockedKeywords.isEmpty())
        assertTrue(config.blockedRegex.isEmpty())
        assertTrue(config.blockedColors.isEmpty())
        assertSame(config, config.sanitized())
    }

    @Test
    fun `sanitized clamps out-of-range values`() {
        val dirty = DanmakuConfig(
            opacity = 0f,
            fontScale = 0.1f,
            speed = 99f,
            areaFraction = 0.01f,
            maxActive = -5,
            maxSpawnPerFrame = -1,
            minWeight = -3,
        )
        val clean = dirty.sanitized()
        assertEquals(DanmakuConfig.MIN_OPACITY, clean.opacity)
        assertEquals(DanmakuConfig.MIN_FONT_SCALE, clean.fontScale)
        assertEquals(DanmakuConfig.MAX_SPEED, clean.speed)
        assertEquals(DanmakuConfig.MIN_AREA_FRACTION, clean.areaFraction)
        assertEquals(0, clean.maxActive)
        assertEquals(0, clean.maxSpawnPerFrame)
        assertEquals(0, clean.minWeight)
        assertSame(clean, clean.sanitized())

        val high = DanmakuConfig(opacity = 5f, fontScale = 10f, speed = 0.01f, areaFraction = 2f).sanitized()
        assertEquals(1f, high.opacity)
        assertEquals(1.5f, high.fontScale)
        assertEquals(0.5f, high.speed)
        assertEquals(1f, high.areaFraction)
    }

    @Test
    fun `non finite values fall back to defaults`() {
        val nan = DanmakuConfig(
            opacity = Float.NaN,
            fontScale = Float.POSITIVE_INFINITY,
            speed = Float.NEGATIVE_INFINITY,
            areaFraction = Float.NaN,
        ).sanitized()
        assertEquals(1f, nan.opacity)
        assertEquals(1f, nan.fontScale)
        assertEquals(1f, nan.speed)
        assertEquals(DanmakuConfig.DEFAULT_AREA_FRACTION, nan.areaFraction)
    }

    @Test
    fun `argb conversion forces opaque alpha and masks rgb`() {
        assertEquals(0xFF112233.toInt(), Danmaku.argbOf(0x112233))
        assertEquals(0xFFFFFFFF.toInt(), Danmaku.argbOf(0xFFFFFF))
        assertEquals(0xFF112233.toInt(), Danmaku.argbOf(0xAA112233.toInt()))
        assertEquals(0xFF112233.toInt(), testDanmaku(1, colorRgb = 0x112233).colorArgb)
    }

    @Test
    fun `mode helper flags match categories`() {
        assertTrue(DanmakuMode.Scroll.isScroll)
        assertTrue(DanmakuMode.Reverse.isScroll)
        assertTrue(!DanmakuMode.Top.isScroll)
        assertTrue(DanmakuMode.Top.isFixed)
        assertTrue(DanmakuMode.Bottom.isFixed)
        assertTrue(!DanmakuMode.Reverse.isFixed)
        assertTrue(DanmakuMode.Advanced.isDegradedToFixedText)
        assertTrue(DanmakuMode.Code.isDegradedToFixedText)
        assertTrue(DanmakuMode.Bas.isDegradedToFixedText)
        assertTrue(!DanmakuMode.Top.isDegradedToFixedText)
        assertTrue(!DanmakuMode.Unknown.isScroll)
        assertTrue(!DanmakuMode.Unknown.isFixed)
    }

    @Test
    fun `protocol constants match the documented values`() {
        assertEquals(360_000L, DanmakuProtocolConfig.SEGMENT_DURATION_MS)
        assertEquals(1, DanmakuProtocolConfig.SEGMENT_BASE)
        assertEquals(6000, DanmakuProtocolConfig.MAX_SEGMENT_ENTRIES)
        assertEquals(0, DanmakuProtocolConfig.segmentCount(0L))
        assertEquals(1, DanmakuProtocolConfig.segmentCount(360_000L))
        assertEquals(2, DanmakuProtocolConfig.segmentCount(360_001L))
        assertEquals(60, DanmakuProtocolConfig.segmentCount(21_600_000L))
        assertEquals(0, DanmakuProtocolConfig.segmentCount(-1L))
        assertEquals(0, DanmakuProtocolConfig.segmentIndexAt(0L))
        assertEquals(0, DanmakuProtocolConfig.segmentIndexAt(359_999L))
        assertEquals(1, DanmakuProtocolConfig.segmentIndexAt(360_000L))
        assertEquals(0, DanmakuProtocolConfig.segmentIndexAt(-1L))
        assertEquals(1, DanmakuProtocolConfig.SEGMENT_BASE)
    }

    @Test
    fun `sanitize clamps caps and deduplicates bounded collections`() {
        val raw = DanmakuConfig(
            maxActive = 5_000,
            maxSpawnPerFrame = -1,
            minWeight = -3,
            blockedKeywords = List(150) { "dup" },
            blockedRegex = List(30) { "a+" },
            blockedColors = List(100) { 0xFF000000.toInt() or (it % 80) }.toSet(),
            allowedPools = (0 until 40).map { it }.toSet(),
        )
        val sanitized = raw.sanitized()

        assertEquals(DanmakuConfig.MAX_ACTIVE_LIMIT, sanitized.maxActive)
        assertEquals(0, sanitized.maxSpawnPerFrame)
        assertEquals(0, sanitized.minWeight)
        assertEquals(1, sanitized.blockedKeywords.size)
        assertEquals(1, sanitized.blockedRegex.size)
        assertEquals(DanmakuFilter.MAX_BLOCKED_COLORS, sanitized.blockedColors.size)
        assertEquals(DanmakuFilter.MAX_ALLOWED_POOLS, sanitized.allowedPools.size)
        assertTrue(sanitized.blockedColors.all { it and 0xFF000000.toInt() == 0 })
        assertSame(sanitized, sanitized.sanitized())
        val uniqueKeywords = DanmakuConfig(blockedKeywords = List(150) { "k$it" }).sanitized()
        assertEquals(DanmakuFilter.MAX_KEYWORDS, uniqueKeywords.blockedKeywords.size)
        val uniqueRegex = DanmakuConfig(blockedRegex = List(30) { "r$it" }).sanitized()
        assertEquals(DanmakuFilter.MAX_REGEXES, uniqueRegex.blockedRegex.size)

        val low = DanmakuConfig(maxActive = -10, maxSpawnPerFrame = 999).sanitized()
        assertEquals(0, low.maxActive)
        assertEquals(DanmakuConfig.MAX_SPAWN_PER_FRAME_LIMIT, low.maxSpawnPerFrame)
    }
}
