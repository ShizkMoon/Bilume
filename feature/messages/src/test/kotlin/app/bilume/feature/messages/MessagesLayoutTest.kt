package app.bilume.feature.messages

import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeWidthTokens
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class MessagesLayoutTest {

    @Test
    fun `two pane starts at 760dp content width with room for the thread`() {
        assertFalse(usesTwoPaneMessages(759.dp, horizontalPadding = 24.dp))
        assertFalse(usesTwoPaneMessages(411.dp, horizontalPadding = 16.dp))
        assertTrue(usesTwoPaneMessages(760.dp, horizontalPadding = 24.dp))
        assertTrue(usesTwoPaneMessages(840.dp, horizontalPadding = 24.dp))
        assertTrue(usesTwoPaneMessages(1280.dp, horizontalPadding = 24.dp))
    }

    @Test
    fun `list pane scales from content width and caps at 360dp`() {
        val narrow = messagesListPaneWidth(760.dp)
        assertTrue(narrow.value in 258f..259f, "narrow=$narrow")
        assertEquals(BilumeWidthTokens.MessagesListPaneMax, messagesListPaneWidth(1280.dp))
        assertEquals(BilumeWidthTokens.MessagesListPaneMax, messagesListPaneWidth(1600.dp))
    }

    @Test
    fun `insufficient thread width falls back to single pane`() {
        assertFalse(usesTwoPaneMessages(760.dp, horizontalPadding = 200.dp))
    }
}
