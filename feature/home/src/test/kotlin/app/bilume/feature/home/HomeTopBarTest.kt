package app.bilume.feature.home

import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class HomeTopBarTest {
    @Test
    fun `unread badge text is hidden at zero and caps at 99 plus`() {
        assertNull(unreadBadgeText(0))
        assertNull(unreadBadgeText(-1))
        assertEquals("1", unreadBadgeText(1))
        assertEquals("99", unreadBadgeText(99))
        assertEquals("99+", unreadBadgeText(100))
    }

    @Test
    fun `message entry content description carries unread count`() {
        assertEquals("消息，无未读消息", messageEntryContentDescription(0))
        assertEquals("消息，3 条未读", messageEntryContentDescription(3))
        assertEquals("消息，99 条未读", messageEntryContentDescription(99))
        assertEquals("消息，99+ 条未读", messageEntryContentDescription(120))
    }
}
