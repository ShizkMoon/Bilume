package app.bilume.core.danmaku

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DanmakuFilterTest {

    private fun allows(danmaku: Danmaku, config: DanmakuConfig = DanmakuConfig()): Boolean =
        DanmakuFilter(config).allows(danmaku)

    @Test
    fun `default config allows regular modes and blocks advanced code and bas`() {
        assertTrue(allows(testDanmaku(1, mode = DanmakuMode.Scroll)))
        assertTrue(allows(testDanmaku(2, mode = DanmakuMode.Top)))
        assertTrue(allows(testDanmaku(3, mode = DanmakuMode.Bottom)))
        assertTrue(allows(testDanmaku(4, mode = DanmakuMode.Reverse)))
        assertFalse(allows(testDanmaku(5, mode = DanmakuMode.Advanced)))
        assertFalse(allows(testDanmaku(6, mode = DanmakuMode.Code)))
        assertFalse(allows(testDanmaku(7, mode = DanmakuMode.Bas)))
    }

    @Test
    fun `unknown mode is always filtered even when blockedModes is empty`() {
        val config = DanmakuConfig(blockedModes = emptySet())
        assertFalse(allows(testDanmaku(1, mode = DanmakuMode.Unknown), config))
        assertTrue(allows(testDanmaku(2, mode = DanmakuMode.Advanced), config))
    }

    @Test
    fun `blockedModes filters listed modes`() {
        val config = DanmakuConfig(blockedModes = setOf(DanmakuMode.Top, DanmakuMode.Reverse))
        assertFalse(allows(testDanmaku(1, mode = DanmakuMode.Top), config))
        assertFalse(allows(testDanmaku(2, mode = DanmakuMode.Reverse), config))
        assertTrue(allows(testDanmaku(3, mode = DanmakuMode.Scroll), config))
        assertTrue(allows(testDanmaku(4, mode = DanmakuMode.Bottom), config))
        assertTrue(allows(testDanmaku(5, mode = DanmakuMode.Advanced), config))
    }

    @Test
    fun `only allowed pools pass and default is pool zero`() {
        assertTrue(allows(testDanmaku(1, pool = 0)))
        assertFalse(allows(testDanmaku(2, pool = 1)))
        assertFalse(allows(testDanmaku(3, pool = 2)))
        assertFalse(allows(testDanmaku(4, pool = -1)))

        val config = DanmakuConfig(allowedPools = setOf(0, 2))
        assertTrue(allows(testDanmaku(5, pool = 2), config))
        assertFalse(allows(testDanmaku(6, pool = 1), config))
    }

    @Test
    fun `minWeight blocks lower weights`() {
        val config = DanmakuConfig(minWeight = 5)
        assertFalse(allows(testDanmaku(1, weight = 4), config))
        assertTrue(allows(testDanmaku(2, weight = 5), config))
        assertTrue(allows(testDanmaku(3, weight = 10), config))
    }

    @Test
    fun `keywords match case-insensitively as substrings`() {
        val config = DanmakuConfig(blockedKeywords = listOf("Spam", "   ", "广告"))
        val filter = DanmakuFilter(config)
        assertFalse(filter.allows(testDanmaku(1, content = "this is SPAM here")))
        assertFalse(filter.allows(testDanmaku(2, content = "超大广告弹幕")))
        assertTrue(filter.allows(testDanmaku(3, content = "normal text")))
        assertTrue(filter.allows(testDanmaku(4, content = "正常内容")))
    }

    @Test
    fun `keywords are truncated to the first 100 entries`() {
        val keywords = (0 until 100).map { "kw$it" } + "blocked-101"
        val filter = DanmakuFilter(DanmakuConfig(blockedKeywords = keywords))
        assertFalse(filter.allows(testDanmaku(1, content = "contains kw99")))
        assertTrue(filter.allows(testDanmaku(2, content = "contains blocked-101")))
    }

    @Test
    fun `invalid and oversized regexes are ignored and recorded`() {
        val longPattern = "a".repeat(DanmakuFilter.MAX_REGEX_LENGTH + 1)
        val filter = DanmakuFilter(
            DanmakuConfig(blockedRegex = listOf("bad[", "   ", longPattern, "o+ops")),
        )
        assertEquals(listOf("bad[", "   ", longPattern), filter.invalidPatterns)
        assertFalse(filter.allows(testDanmaku(1, content = "ooops")))
        assertTrue(filter.allows(testDanmaku(2, content = "bad[ literal is fine")))
    }

    @Test
    fun `regexes are truncated to the first 20 entries`() {
        val patterns = (0 until 20).map { "p$it" } + "blocked-20"
        val filter = DanmakuFilter(DanmakuConfig(blockedRegex = patterns))
        assertTrue(filter.invalidPatterns.isEmpty())
        assertFalse(filter.allows(testDanmaku(1, content = "xxp19xx")))
        assertTrue(filter.allows(testDanmaku(2, content = "blocked-20")))
    }

    @Test
    fun `blocked colors compare only the low 24 bits`() {
        val filter = DanmakuFilter(DanmakuConfig(blockedColors = setOf(0xFF123456.toInt())))
        assertFalse(filter.allows(testDanmaku(1, colorRgb = 0x123456)))
        assertFalse(filter.allows(testDanmaku(2, colorRgb = 0xFF123456.toInt())))
        assertTrue(filter.allows(testDanmaku(3, colorRgb = 0x123457)))
    }

    @Test
    fun `empty content is always filtered`() {
        assertFalse(allows(testDanmaku(1, content = "")))
        assertTrue(allows(testDanmaku(2, content = " ")))
    }

    @Test
    fun `prepare matches allows for keyword regex pool weight and caps`() {
        val config = DanmakuConfig(
            blockedKeywords = listOf("广告", "spam"),
            blockedRegex = listOf("\\d{4,}"),
            minWeight = 2,
            allowedPools = setOf(0, 1),
            blockedColors = setOf(0xFF0000),
        )
        val filter = DanmakuFilter(config)
        val items = listOf(
            testDanmaku(1, content = "普通弹幕", weight = 2),
            testDanmaku(2, content = "含SPAM内容"),
            testDanmaku(3, content = "号码12345"),
            testDanmaku(4, content = "权重低", weight = 1),
            testDanmaku(5, content = "池不对", pool = 2),
            testDanmaku(6, content = "红色", colorRgb = 0xFF0000),
            testDanmaku(7, content = "权重够", weight = 2, pool = 1),
        )
        val prepared = filter.prepare(items)
        assertEquals(items.size, prepared.size)
        for (index in items.indices) {
            assertEquals(filter.allows(items[index]), prepared[index], "index $index")
        }
        assertEquals(listOf(true, false, false, false, false, false, true), prepared.toList())

        val huge = DanmakuConfig(
            blockedKeywords = List(DanmakuFilter.MAX_KEYWORDS + 20) { "k$it" },
            blockedRegex = List(DanmakuFilter.MAX_REGEXES + 10) { "r$it" },
            blockedColors = (1..(DanmakuFilter.MAX_BLOCKED_COLORS + 20)).toSet(),
            allowedPools = (0..(DanmakuFilter.MAX_ALLOWED_POOLS + 5)).toSet(),
        )
        val bounded = DanmakuFilter(huge)
        assertTrue(bounded.prepare(listOf(testDanmaku(1, content = "safe"))).single())
    }
}
