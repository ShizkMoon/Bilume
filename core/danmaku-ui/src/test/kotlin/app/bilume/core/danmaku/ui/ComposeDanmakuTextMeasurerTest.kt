package app.bilume.core.danmaku.ui

import android.content.Context
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnitType
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComposeDanmakuTextMeasurerTest {

    private fun createMeasurer(density: Density = Density(1f, 1f)): ComposeDanmakuTextMeasurer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val textMeasurer = TextMeasurer(
            createFontFamilyResolver(context),
            density,
            LayoutDirection.Ltr,
            0,
        )
        return ComposeDanmakuTextMeasurer(textMeasurer = textMeasurer, density = density)
    }

    @Test
    fun `measures positive width and height with default system font`() {
        val measurer = createMeasurer(Density(2f, 1f))
        val width = measurer.measureWidthPx("弹幕测试", 32f)
        val height = measurer.measureHeightPx(32f)
        assertTrue(width > 0f)
        assertTrue(height > 0f)
    }

    @Test
    fun `converts pixel font size to sp with viewport density and font scale`() {
        val density = Density(density = 2f, fontScale = 1.5f)
        val measurer = createMeasurer(density)
        val layout = measurer.measureLayout("弹幕", 48f)
        val fontSize = layout.layoutInput.style.fontSize
        assertEquals(TextUnitType.Sp, fontSize.type)
        // 48px / (2 * 1.5) = 16sp；TextMeasurer 以同一 density 测量后仍为 48px。
        assertEquals(16f, fontSize.value, 0.001f)
        assertEquals(FontFamily.Default, layout.layoutInput.style.fontFamily)
    }

    @Test
    fun `newline content stays single line`() {
        val measurer = createMeasurer()
        val layout = measurer.measureLayout("第一行\n第二行", 16f)
        assertEquals(1, layout.lineCount)
        assertTrue(layout.size.height > 0)
    }

    @Test
    fun `height is positive across supported font sizes`() {
        val measurer = createMeasurer()
        assertTrue(measurer.measureHeightPx(16f) > 0f)
        assertTrue(measurer.measureHeightPx(36f) > 0f)
    }

    @Test
    fun `invalid font size falls back without crashing`() {
        val measurer = createMeasurer()
        assertTrue(measurer.measureWidthPx("弹幕", Float.NaN) > 0f)
        assertTrue(measurer.measureHeightPx(-4f) > 0f)
    }
}
