package app.bilume.core.danmaku.ui

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame

class DanmakuOverlayLayoutTest {

    @Test
    fun `computeViewport maps container size and reserves bottom area`() {
        val viewport = DanmakuOverlayLayout.computeViewport(
            widthPx = 1080,
            heightPx = 1920,
            density = 2.75f,
            fontScale = 1.2f,
            bottomReservePx = 180.4f,
        )
        assertEquals(1080, viewport.widthPx)
        assertEquals(1920, viewport.heightPx)
        assertEquals(0, viewport.playableTopPx)
        assertEquals(1740, viewport.playableBottomPx)
        assertEquals(2.75f, viewport.density)
        assertEquals(1.2f, viewport.fontScale)
        assertEquals(1740, viewport.playableHeightPx)
    }

    @Test
    fun `computeViewport clamps negative, huge and invalid inputs`() {
        val negative = DanmakuOverlayLayout.computeViewport(
            widthPx = -10,
            heightPx = -20,
            density = Float.NaN,
            fontScale = 0f,
            bottomReservePx = -50f,
        )
        assertEquals(0, negative.widthPx)
        assertEquals(0, negative.heightPx)
        assertEquals(0, negative.playableTopPx)
        assertEquals(0, negative.playableBottomPx)
        assertEquals(1f, negative.density)
        assertEquals(1f, negative.fontScale)

        val reserveLargerThanHeight = DanmakuOverlayLayout.computeViewport(
            widthPx = 100,
            heightPx = 200,
            density = 1f,
            fontScale = 1f,
            bottomReservePx = 500f,
        )
        assertEquals(0, reserveLargerThanHeight.playableTopPx)
        assertEquals(0, reserveLargerThanHeight.playableBottomPx)

        val topBelowBottom = DanmakuOverlayLayout.computeViewport(
            widthPx = 100,
            heightPx = 200,
            density = 1f,
            fontScale = 1f,
            bottomReservePx = 100f,
            playableTopPx = 50,
        )
        assertEquals(50, topBelowBottom.playableTopPx)
        assertEquals(100, topBelowBottom.playableBottomPx)
    }

    @Test
    fun `singleLineContent replaces line breaks and tabs with spaces`() {
        assertEquals("第一行 第二行", DanmakuOverlayLayout.singleLineContent("第一行\n第二行"))
        assertEquals("a b c", DanmakuOverlayLayout.singleLineContent("a\r\nb\tc"))
    }

    @Test
    fun `singleLineContent returns same instance when no normalization is needed`() {
        val content = "普通弹幕 233"
        assertSame(content, DanmakuOverlayLayout.singleLineContent(content))
    }
}
