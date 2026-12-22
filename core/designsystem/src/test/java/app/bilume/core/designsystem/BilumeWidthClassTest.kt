package app.bilume.core.designsystem

import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import org.junit.Assert.assertEquals
import org.junit.Test

class BilumeWidthClassTest {
    @Test
    fun `boundaries are left closed and right open`() {
        assertEquals(BilumeWidthClass.Compact, BilumeWidthClass.fromWidthDp(0))
        assertEquals(BilumeWidthClass.Compact, BilumeWidthClass.fromWidthDp(320))
        assertEquals(BilumeWidthClass.Compact, BilumeWidthClass.fromWidthDp(599))
        assertEquals(BilumeWidthClass.Medium, BilumeWidthClass.fromWidthDp(600))
        assertEquals(BilumeWidthClass.Medium, BilumeWidthClass.fromWidthDp(839))
        assertEquals(BilumeWidthClass.Expanded, BilumeWidthClass.fromWidthDp(840))
        assertEquals(BilumeWidthClass.Expanded, BilumeWidthClass.fromWidthDp(1199))
        assertEquals(BilumeWidthClass.Large, BilumeWidthClass.fromWidthDp(1200))
        assertEquals(BilumeWidthClass.Large, BilumeWidthClass.fromWidthDp(1599))
        assertEquals(BilumeWidthClass.XL, BilumeWidthClass.fromWidthDp(1600))
        assertEquals(BilumeWidthClass.XL, BilumeWidthClass.fromWidthDp(2560))
    }

    @Test
    fun `widths below zero stay compact`() {
        assertEquals(BilumeWidthClass.Compact, BilumeWidthClass.fromWidthDp(-1))
    }

    @Test
    fun `portrait landscape split screen and freeform windows use width only`() {
        // Portrait phone
        assertEquals(BilumeWidthClass.Compact, BilumeWidthClass.fromWidthDp(360))
        // Landscape phone
        assertEquals(BilumeWidthClass.Medium, BilumeWidthClass.fromWidthDp(800))
        // Split screen left/right on a tablet
        assertEquals(BilumeWidthClass.Medium, BilumeWidthClass.fromWidthDp(700))
        // Tablet portrait
        assertEquals(BilumeWidthClass.Expanded, BilumeWidthClass.fromWidthDp(840))
        // Tablet landscape
        assertEquals(BilumeWidthClass.Expanded, BilumeWidthClass.fromWidthDp(1180))
        // Desktop freeform window
        assertEquals(BilumeWidthClass.Large, BilumeWidthClass.fromWidthDp(1280))
        // Very wide desktop window
        assertEquals(BilumeWidthClass.XL, BilumeWidthClass.fromWidthDp(1920))
    }

    @Test
    fun `window size class buckets resolve to all five width classes`() {
        assertEquals(BilumeWidthClass.Compact, bilumeWidthClassFor(WindowSizeClass(0, 0)))
        assertEquals(BilumeWidthClass.Medium, bilumeWidthClassFor(WindowSizeClass(600, 480)))
        assertEquals(BilumeWidthClass.Expanded, bilumeWidthClassFor(WindowSizeClass(840, 480)))
        assertEquals(BilumeWidthClass.Large, bilumeWidthClassFor(WindowSizeClass(1200, 480)))
        assertEquals(BilumeWidthClass.XL, bilumeWidthClassFor(WindowSizeClass(1600, 480)))
        // Rotating a window swaps width and height; only width determines the class.
        assertEquals(BilumeWidthClass.Expanded, bilumeWidthClassFor(WindowSizeClass(840, 1600)))
        assertEquals(BilumeWidthClass.XL, bilumeWidthClassFor(WindowSizeClass(1600, 840)))
    }

    @Test
    fun `horizontal padding has two tiers`() {
        assertEquals(16.dp, BilumeWidthClass.Compact.horizontalPadding)
        assertEquals(24.dp, BilumeWidthClass.Medium.horizontalPadding)
        assertEquals(24.dp, BilumeWidthClass.Expanded.horizontalPadding)
        assertEquals(24.dp, BilumeWidthClass.Large.horizontalPadding)
        assertEquals(24.dp, BilumeWidthClass.XL.horizontalPadding)
    }
}
