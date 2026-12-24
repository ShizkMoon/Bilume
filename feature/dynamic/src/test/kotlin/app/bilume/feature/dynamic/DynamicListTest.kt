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
        assertEquals("d1", dynamicItemKey(0, DynamicItem.Text(id = "d1")))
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
