package app.bilume.feature.login

import androidx.compose.ui.unit.dp
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class LoginLayoutTest {

    @Test
    fun `two pane starts at 720dp so the brand panel keeps its room`() {
        assertFalse(loginUsesTwoPane(412.dp))
        assertFalse(loginUsesTwoPane(600.dp))
        assertFalse(loginUsesTwoPane(719.dp))
        assertTrue(loginUsesTwoPane(720.dp))
        assertTrue(loginUsesTwoPane(1120.dp))
    }
}
