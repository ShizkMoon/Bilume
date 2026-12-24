package app.bilume.feature.messages

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class MessageThreadScrollTest {

    @Test
    fun `follows the latest bubble only when the list is already at its end`() {
        assertTrue(shouldFollowLatestBubble(canScrollForward = false))
        assertFalse(shouldFollowLatestBubble(canScrollForward = true))
    }
}
