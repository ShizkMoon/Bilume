package app.bilume.core.danmaku.ui

import android.content.Context
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComposeDanmakuTextMetricsTest {

    private class CountingSource(
        private val delegate: ComposeDanmakuTextMeasurer,
    ) : DanmakuTextLayoutSource {
        var layoutCalls: Int = 0
            private set
        var heightCalls: Int = 0
            private set
        var styleKey: Long = 1L

        override fun measureLayout(content: String, fontSizePx: Float): TextLayoutResult {
            layoutCalls++
            return delegate.measureLayout(content, fontSizePx)
        }

        override fun measureHeightPx(fontSizePx: Float): Float {
            heightCalls++
            return delegate.measureHeightPx(fontSizePx)
        }

        override fun styleKey(): Long = styleKey
    }

    private fun createSource(density: Density = Density(1f, 1f)): CountingSource {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val textMeasurer = TextMeasurer(
            createFontFamilyResolver(context),
            density,
            LayoutDirection.Ltr,
            0,
        )
        val measurer = ComposeDanmakuTextMeasurer(textMeasurer = textMeasurer, density = density)
        return CountingSource(measurer)
    }

    @Test
    fun `width and layout for the same content are measured once`() {
        val source = createSource()
        val metrics = ComposeDanmakuTextMetrics(source)
        metrics.beginFrame(12)

        val width = metrics.widthPx("弹幕测试", 32f)
        assertNotNull(width)
        assertEquals(1, source.layoutCalls)

        val layout = metrics.layoutFor("弹幕测试", 32f)
        assertNotNull(layout)
        assertEquals(1, source.layoutCalls)
        assertEquals(layout!!.size.width.toFloat(), width!!, 0.001f)
        assertEquals(1, metrics.layoutCacheSize)

        // 后续帧命中不再测量
        metrics.beginFrame(12)
        assertEquals(width, metrics.widthPx("弹幕测试", 32f))
        assertNotNull(metrics.layoutFor("弹幕测试", 32f))
        assertEquals(1, source.layoutCalls)
    }

    @Test
    fun `budget is checked before the first layout measurement`() {
        val source = createSource()
        val metrics = ComposeDanmakuTextMetrics(source)
        metrics.beginFrame(1)
        assertNotNull(metrics.widthPx("a", 16f))
        assertEquals(1, source.layoutCalls)
        assertNull(metrics.widthPx("b", 16f))
        assertNull(metrics.layoutFor("b", 16f))
        assertEquals(1, source.layoutCalls)

        metrics.beginFrame(1)
        assertNotNull(metrics.widthPx("b", 16f))
        assertEquals(2, source.layoutCalls)
        // 已缓存的条目不受新预算限制
        assertNotNull(metrics.layoutFor("a", 16f))
        assertEquals(2, source.layoutCalls)
    }

    @Test
    fun `style change invalidates layout and height caches on next frame`() {
        val source = createSource()
        val metrics = ComposeDanmakuTextMetrics(source)
        metrics.beginFrame(12)
        assertNotNull(metrics.widthPx("弹幕", 16f))
        assertTrue(metrics.heightPx(16f) > 0f)
        assertEquals(1, source.layoutCalls)
        assertEquals(1, source.heightCalls)

        metrics.beginFrame(12)
        assertNotNull(metrics.layoutFor("弹幕", 16f))
        assertTrue(metrics.heightPx(16f) > 0f)
        assertEquals(1, source.layoutCalls)
        assertEquals(1, source.heightCalls)

        source.styleKey = 2L
        metrics.beginFrame(12)
        assertNotNull(metrics.widthPx("弹幕", 16f))
        assertTrue(metrics.heightPx(16f) > 0f)
        assertEquals(2, source.layoutCalls)
        assertEquals(2, source.heightCalls)
    }

    @Test
    fun `layout cache is bounded lru across content and font sizes`() {
        val source = createSource()
        val metrics = ComposeDanmakuTextMetrics(source, maxEntries = 2)
        metrics.beginFrame(12)
        assertNotNull(metrics.widthPx("a", 16f))
        assertNotNull(metrics.widthPx("b", 16f))
        // 访问 a，使 b 成为最久未使用
        assertNotNull(metrics.layoutFor("a", 16f))
        assertNotNull(metrics.widthPx("c", 16f))
        assertEquals(2, metrics.layoutCacheSize)
        assertEquals(3, source.layoutCalls)

        metrics.beginFrame(12)
        assertNotNull(metrics.layoutFor("a", 16f))
        assertNotNull(metrics.layoutFor("c", 16f))
        assertEquals(3, source.layoutCalls)

        metrics.beginFrame(12)
        assertNotNull(metrics.layoutFor("b", 16f))
        assertEquals(4, source.layoutCalls)
    }

    @Test
    fun `invalid font sizes share the normalized cache entry`() {
        val source = createSource()
        val metrics = ComposeDanmakuTextMetrics(source)
        metrics.beginFrame(12)
        val width = metrics.widthPx("x", Float.NaN)
        assertNotNull(width)
        assertNotNull(metrics.widthPx("x", -4f))
        assertNotNull(metrics.layoutFor("x", Float.NaN))
        assertEquals(1, source.layoutCalls)
        // 行高同样按 1px 归一
        val height = metrics.heightPx(Float.NaN)
        assertEquals(height, metrics.heightPx(-4f), 0.001f)
        assertEquals(1, source.heightCalls)
    }

    @Test
    fun `overlong content is not retained in the layout cache`() {
        val source = createSource()
        val metrics = ComposeDanmakuTextMetrics(source)
        val longText = "a".repeat(app.bilume.core.danmaku.DanmakuDisplayLimits.MAX_CONTENT_CODE_POINTS + 1)
        metrics.beginFrame(12)
        assertNotNull(metrics.widthPx(longText, 16f))
        assertEquals(0, metrics.layoutCacheSize)
        metrics.beginFrame(12)
        assertNotNull(metrics.widthPx(longText, 16f))
        assertEquals(2, source.layoutCalls)
        assertEquals(0, metrics.layoutCacheSize)
    }

    @Test
    fun `clear removes cached layouts and heights`() {
        val source = createSource()
        val metrics = ComposeDanmakuTextMetrics(source)
        metrics.beginFrame(12)
        assertNotNull(metrics.widthPx("a", 16f))
        assertEquals(1, metrics.layoutCacheSize)
        metrics.clear()
        assertEquals(0, metrics.layoutCacheSize)
        metrics.beginFrame(12)
        assertNotNull(metrics.widthPx("a", 16f))
        assertEquals(2, source.layoutCalls)
    }
}
