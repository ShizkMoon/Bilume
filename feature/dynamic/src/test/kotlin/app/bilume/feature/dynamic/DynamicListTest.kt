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
        assertEquals("blank:text:0", dynamicItemKey(0, first))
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
    fun `keys stay stable for existing items when a row is inserted before them`() {
        val first = DynamicItem.Text(id = "a", content = "a")
        val second = DynamicItem.Video(id = "b", content = "b")
        val inserted = DynamicItem.Text(id = "z", content = "z")

        val before = dynamicItemKeys(listOf(first, second))
        val after = dynamicItemKeys(listOf(inserted, first, second))

        assertEquals(listOf("text:a:0", "video:b:0"), before)
        assertEquals(listOf("text:z:0", "text:a:0", "video:b:0"), after)
        assertEquals(before[0], after[1])
        assertEquals(before[1], after[2])
    }

    @Test
    fun `repeated non-blank ids use occurrence ordinals while blank ids fall back to index`() {
        val duplicate = DynamicItem.Text(id = "dup", content = "a")
        val blank = DynamicItem.Text(id = "", content = "b")

        assertEquals(
            listOf("text:dup:0", "text:dup:1", "blank:text:2"),
            dynamicItemKeys(listOf(duplicate, duplicate.copy(), blank)),
        )
    }

    @Test
    fun `blank ids do not collide with the literal none id`() {
        val blank = DynamicItem.Text(id = "", content = "blank")
        val none = DynamicItem.Text(id = "none", content = "none")
        val keys = dynamicItemKeys(listOf(blank, none, blank.copy()))

        assertEquals(listOf("blank:text:0", "text:none:0", "blank:text:2"), keys)
        assertEquals(keys.size, keys.toSet().size)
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
