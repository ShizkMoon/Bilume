package app.bilume.core.designsystem

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class BilumeWidthTokensTest {

    @Test
    fun `shared content tokens keep the documented width ladder`() {
        assertEquals(720.dp, BilumeWidthTokens.Reading)
        assertEquals(840.dp, BilumeWidthTokens.List)
        assertEquals(1280.dp, BilumeWidthTokens.Browse)
        assertEquals(1120.dp, BilumeWidthTokens.Auth)
    }

    @Test
    fun `content width maps to the same five width classes`() {
        assertEquals(BilumeWidthClass.Compact, bilumeContentWidthClass(599.dp))
        assertEquals(BilumeWidthClass.Medium, bilumeContentWidthClass(600.dp))
        assertEquals(BilumeWidthClass.Expanded, bilumeContentWidthClass(840.dp))
        assertEquals(BilumeWidthClass.Large, bilumeContentWidthClass(1200.dp))
        assertEquals(BilumeWidthClass.XL, bilumeContentWidthClass(1600.dp))
    }

    @Test
    fun `content width class prefers content width and falls back outside scaffold`() {
        assertEquals(BilumeWidthClass.Medium, bilumeContentWidthClass(760.dp, BilumeWidthClass.Expanded))
        assertEquals(BilumeWidthClass.Expanded, bilumeContentWidthClass(Dp.Infinity, BilumeWidthClass.Expanded))
    }

    @Test
    fun `two pane fits only when the secondary pane minimum remains`() {
        assertFalse(
            bilumeTwoPaneFits(
                759.dp,
                primaryPaneWidth = 300.dp,
                secondaryPaneMinWidth = 360.dp,
                gap = 100.dp,
            ),
        )
        assertTrue(
            bilumeTwoPaneFits(
                760.dp,
                primaryPaneWidth = 300.dp,
                secondaryPaneMinWidth = 360.dp,
                gap = 100.dp,
            ),
        )
        assertTrue(bilumeTwoPaneFits(300.dp, primaryPaneWidth = 300.dp, secondaryPaneMinWidth = 0.dp))
    }

    @Test
    fun `side pane defaults clamp between 320 and 460`() {
        assertEquals(320.dp, bilumeSidePaneWidth(600.dp))
        assertEquals(420.dp, bilumeSidePaneWidth(1000.dp))
        assertEquals(460.dp, bilumeSidePaneWidth(1400.dp))
    }
}
