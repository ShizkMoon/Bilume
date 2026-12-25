package app.bilume.theme

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import app.bilume.core.designsystem.BilumeColors
import app.bilume.core.designsystem.BilumeContrast
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LaunchAppearanceTest {
    private lateinit var context: Context

    @BeforeTest
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("bilume_appearance", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `default and persisted appearance round trip`() {
        assertEquals(BilumeAppThemeState(), LaunchAppearance.readThemeState(context))

        val stored = BilumeAppThemeState(
            darkTheme = true,
            dynamicColor = false,
            contrast = BilumeContrast.High,
        )
        LaunchAppearance.writeThemeState(context, stored)

        assertEquals(stored, LaunchAppearance.readThemeState(context))
    }

    @Test
    fun `explicit theme overrides system night while system mode follows it`() {
        val nightConfiguration = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                Configuration.UI_MODE_NIGHT_YES
        }
        val nightContext = context.createConfigurationContext(nightConfiguration)

        assertTrue(LaunchAppearance.isDark(nightContext, BilumeAppThemeState(darkTheme = null)))
        assertFalse(LaunchAppearance.isDark(nightContext, BilumeAppThemeState(darkTheme = false)))
        assertTrue(LaunchAppearance.isDark(context, BilumeAppThemeState(darkTheme = true)))
    }

    @Test
    fun `brand background matches launch color resources`() {
        val light = LaunchAppearance.resolveBackgroundColor(
            context,
            BilumeAppThemeState(darkTheme = false, dynamicColor = false),
        )
        val dark = LaunchAppearance.resolveBackgroundColor(
            context,
            BilumeAppThemeState(darkTheme = true, dynamicColor = false),
        )

        assertEquals(BilumeColors.lightScheme(BilumeContrast.Standard).background.toArgb(), light)
        assertEquals(BilumeColors.darkScheme(BilumeContrast.Standard).background.toArgb(), dark)
        assertEquals(0xFFFCF8F9.toInt(), light)
        assertEquals(0xFF130B0D.toInt(), dark)
    }
}
