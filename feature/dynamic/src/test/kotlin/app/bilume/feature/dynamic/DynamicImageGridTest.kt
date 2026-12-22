package app.bilume.feature.dynamic

import kotlin.test.assertEquals
import org.junit.Test

class DynamicImageGridTest {

    @Test
    fun `column count follows the 1 2 3 4 9 layout`() {
        assertEquals(0, imageGridColumns(0))
        assertEquals(1, imageGridColumns(1))
        assertEquals(2, imageGridColumns(2))
        assertEquals(3, imageGridColumns(3))
        assertEquals(2, imageGridColumns(4))
        assertEquals(3, imageGridColumns(5))
        assertEquals(3, imageGridColumns(9))
    }

    @Test
    fun `displayed images cap at nine`() {
        val images = (1..12).map { "https://example.com/$it.jpg" }
        val displayed = displayedImages(images)
        assertEquals(9, displayed.size)
        assertEquals(images.take(9), displayed)
    }
}
