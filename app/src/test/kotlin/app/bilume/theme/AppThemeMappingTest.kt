package app.bilume.theme

import app.bilume.core.datastore.AppearancePreferences
import app.bilume.core.datastore.ContrastLevel
import app.bilume.core.datastore.ThemeMode
import app.bilume.core.designsystem.BilumeContrast
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppThemeMappingTest {
    @Test
    fun `default appearance follows system theme with dynamic color`() {
        val state = AppearancePreferences().toBilumeAppThemeState()
        assertNull(state.darkTheme)
        assertTrue(state.dynamicColor)
        assertEquals(BilumeContrast.Standard, state.contrast)
    }

    @Test
    fun `stored appearance maps theme mode dynamic color and contrast`() {
        val state = AppearancePreferences(
            themeMode = ThemeMode.Dark,
            dynamicColor = false,
            contrast = ContrastLevel.High,
        ).toBilumeAppThemeState()
        assertEquals(true, state.darkTheme)
        assertFalse(state.dynamicColor)
        assertEquals(BilumeContrast.High, state.contrast)
    }
}
