package app.bilume.core.designsystem

import androidx.compose.ui.input.pointer.PointerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BilumePointerSourceTest {
    @Test
    fun `maps touch stylus mouse and unknown pointer types`() {
        assertEquals(BilumePointerSource.Touch, bilumePointerSourceFor(PointerType.Touch))
        assertEquals(BilumePointerSource.Stylus, bilumePointerSourceFor(PointerType.Stylus))
        assertEquals(BilumePointerSource.Stylus, bilumePointerSourceFor(PointerType.Eraser))
        assertEquals(BilumePointerSource.Mouse, bilumePointerSourceFor(PointerType.Mouse))
        assertEquals(BilumePointerSource.Unknown, bilumePointerSourceFor(PointerType.Unknown))
    }

    @Test
    fun `card hover color is gated to mouse and enabled`() {
        assertTrue(
            isBilumeCardHoverActive(
                enabled = true,
                pointerSource = BilumePointerSource.Mouse,
                hovered = true,
            ),
        )
        assertFalse(
            isBilumeCardHoverActive(
                enabled = false,
                pointerSource = BilumePointerSource.Mouse,
                hovered = true,
            ),
        )
        assertFalse(
            isBilumeCardHoverActive(
                enabled = true,
                pointerSource = BilumePointerSource.Touch,
                hovered = true,
            ),
        )
        assertFalse(
            isBilumeCardHoverActive(
                enabled = true,
                pointerSource = BilumePointerSource.Stylus,
                hovered = true,
            ),
        )
        assertFalse(
            isBilumeCardHoverActive(
                enabled = true,
                pointerSource = BilumePointerSource.Mouse,
                hovered = false,
            ),
        )
    }

    @Test
    fun `pane sheet skips partial expansion for footer keyboard and explicit flag`() {
        assertTrue(
            bilumePaneSheetSkipsPartialExpansion(
                requiresFullExpansion = true,
                hasFooter = false,
                keyboardInput = false,
            ),
        )
        assertTrue(
            bilumePaneSheetSkipsPartialExpansion(
                requiresFullExpansion = false,
                hasFooter = true,
                keyboardInput = false,
            ),
        )
        assertTrue(
            bilumePaneSheetSkipsPartialExpansion(
                requiresFullExpansion = false,
                hasFooter = false,
                keyboardInput = true,
            ),
        )
        assertFalse(
            bilumePaneSheetSkipsPartialExpansion(
                requiresFullExpansion = false,
                hasFooter = false,
                keyboardInput = false,
            ),
        )
    }
}
