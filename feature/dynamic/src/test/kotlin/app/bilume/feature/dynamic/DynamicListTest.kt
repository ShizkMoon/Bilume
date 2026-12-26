package app.bilume.feature.dynamic

import app.bilume.core.model.DynamicItem
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import org.junit.Test

class DynamicListTest {

    @Test
    fun `visible position discounts a refresh-error header`() {
        assertEquals(
            0,
            dynamicItemIndexForVisiblePosition(
                visibleIndex = 1,
                itemCount = 5,
                headerCount = 1,
            ),
        )
        assertEquals(
            3,
            dynamicItemIndexForVisiblePosition(
                visibleIndex = 4,
                itemCount = 5,
                headerCount = 1,
            ),
        )
    }

    @Test
    fun `header positions and empty lists do not trigger pagination`() {
        assertEquals(
            -1,
            dynamicItemIndexForVisiblePosition(
                visibleIndex = 0,
                itemCount = 5,
                headerCount = 1,
            ),
        )
        assertEquals(
            -1,
            dynamicItemIndexForVisiblePosition(
                visibleIndex = 2,
                itemCount = 0,
                headerCount = 0,
            ),
        )
    }

    @Test
    fun `blank ids fall back to unique indexed keys`() {
        val first = DynamicItem.Text(id = "", content = "同一条内容")
        val second = DynamicItem.Text(id = "", content = "同一条内容")

        assertNotEquals(dynamicItemKey(0, first), dynamicItemKey(1, second))
        assertEquals("text:none:0", dynamicItemKey(0, first))
    }

    @Test
    fun `duplicate ids stay unique across types and repeated rows`() {
        val text = DynamicItem.Text(id = "dup", content = "a")
        val image = DynamicItem.ImageText(id = "dup", content = "b")
        val duplicateText = DynamicItem.Text(id = "dup", content = "a")

        assertEquals("text:dup:0", dynamicItemKey(0, text))
        assertEquals("image:dup:0", dynamicItemKey(0, image))
        assertEquals("text:dup:1", dynamicItemKey(1, duplicateText))
        assertNotEquals(dynamicItemKey(0, text), dynamicItemKey(1, duplicateText))
        assertNotEquals(dynamicItemKey(0, text), dynamicItemKey(0, image))
    }

    @Test
    fun `footer positions clamp to the last dynamic item`() {
        assertEquals(
            4,
            dynamicItemIndexForVisiblePosition(
                visibleIndex = 7,
                itemCount = 5,
                headerCount = 1,
            ),
        )
    }
}
