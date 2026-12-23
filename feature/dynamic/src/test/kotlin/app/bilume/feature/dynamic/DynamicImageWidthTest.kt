package app.bilume.feature.dynamic

import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeWidthClass
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class DynamicImageWidthTest {

    @Test
    fun `content width follows width class padding and reading width cap`() {
        assertEquals(296.dp, dynamicContentWidthDp(360, BilumeWidthClass.Compact))
        assertEquals(620.dp, dynamicContentWidthDp(700, BilumeWidthClass.Medium))
        assertEquals(688.dp, dynamicContentWidthDp(900, BilumeWidthClass.Expanded))
        assertEquals(688.dp, dynamicContentWidthDp(1280, BilumeWidthClass.Large))
        assertEquals(688.dp, dynamicContentWidthDp(1600, BilumeWidthClass.XL))
    }

    @Test
    fun `wide screen nine grid cell stays near at most 227dp`() {
        val contentWidth = dynamicContentWidthDp(1280, BilumeWidthClass.Large)
        val cell = (contentWidth - BilumeSpacing.FineGap * 2) / 3
        assertEquals(688.dp, contentWidth)
        assertTrue(cell.value in 226f..227f, "cell=$cell")
    }
}
