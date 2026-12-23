package app.bilume.feature.dynamic

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class DynamicTextTest {

    @Test
    fun `expand control stays hidden when collapsed text fits`() {
        assertFalse(expandControlVisible(expanded = false, collapsedHasOverflow = false))
    }

    @Test
    fun `expand control shows when collapsed text overflows or is expanded`() {
        assertTrue(expandControlVisible(expanded = false, collapsedHasOverflow = true))
        assertTrue(expandControlVisible(expanded = true, collapsedHasOverflow = false))
        assertTrue(expandControlVisible(expanded = true, collapsedHasOverflow = true))
    }

    @Test
    fun `expand control label follows expanded state`() {
        assertEquals("展开", expandControlLabel(expanded = false))
        assertEquals("收起", expandControlLabel(expanded = true))
    }
}
