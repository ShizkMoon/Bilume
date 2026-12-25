package app.bilume.feature.profile

import androidx.compose.ui.unit.dp
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class ProfileLayoutTest {

    @Test
    fun `two pane requires a 300dp sidebar, 24dp gap, and 360dp content pane`() {
        assertFalse(profileTwoPaneFits(contentWidth = 731.dp, horizontalPadding = 24.dp))
        assertTrue(profileTwoPaneFits(contentWidth = 732.dp, horizontalPadding = 24.dp))
        assertTrue(profileTwoPaneFits(contentWidth = 900.dp, horizontalPadding = 24.dp))
        assertTrue(profileTwoPaneFits(contentWidth = 1600.dp, horizontalPadding = 24.dp))
    }

    @Test
    fun `profile two pane does not open when padding leaves too little room`() {
        assertFalse(profileTwoPaneFits(contentWidth = 760.dp, horizontalPadding = 100.dp))
    }
}
