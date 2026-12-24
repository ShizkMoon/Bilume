package app.bilume.feature.messages

import app.bilume.core.designsystem.BilumeWidthClass
import kotlin.test.assertEquals
import org.junit.Test

class MessagesLayoutTest {

    @Test
    fun `compact and medium widths use a single pane`() {
        assertEquals(false, usesTwoPaneMessages(BilumeWidthClass.Compact))
        assertEquals(false, usesTwoPaneMessages(BilumeWidthClass.Medium))
    }

    @Test
    fun `expanded and wider widths use two panes`() {
        assertEquals(true, usesTwoPaneMessages(BilumeWidthClass.Expanded))
        assertEquals(true, usesTwoPaneMessages(BilumeWidthClass.Large))
        assertEquals(true, usesTwoPaneMessages(BilumeWidthClass.XL))
    }
}
