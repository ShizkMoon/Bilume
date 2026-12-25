package app.bilume.theme

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import app.bilume.BilumeRootStage
import app.bilume.BilumeRootState
import app.bilume.core.designsystem.BilumeColors
import app.bilume.core.designsystem.BilumeContrast
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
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

    @Test
    fun `launch background ignores dynamic color for both light and dark`() {
        val lightDynamic = LaunchAppearance.resolveBackgroundColor(
            context,
            BilumeAppThemeState(darkTheme = false, dynamicColor = true),
        )
        val lightBrand = LaunchAppearance.resolveBackgroundColor(
            context,
            BilumeAppThemeState(darkTheme = false, dynamicColor = false),
        )
        val darkDynamic = LaunchAppearance.resolveBackgroundColor(
            context,
            BilumeAppThemeState(darkTheme = true, dynamicColor = true),
        )
        val darkBrand = LaunchAppearance.resolveBackgroundColor(
            context,
            BilumeAppThemeState(darkTheme = true, dynamicColor = false),
        )

        assertEquals(lightBrand, lightDynamic)
        assertEquals(darkBrand, darkDynamic)
        assertEquals(BilumeColors.lightScheme(BilumeContrast.Standard).background.toArgb(), lightDynamic)
        assertEquals(BilumeColors.darkScheme(BilumeContrast.Standard).background.toArgb(), darkDynamic)
    }

    @Test
    fun `forced theme overrides system night for launch background`() {
        val nightConfiguration = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                Configuration.UI_MODE_NIGHT_YES
        }
        val nightContext = context.createConfigurationContext(nightConfiguration)
        val dayConfiguration = Configuration(context.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                Configuration.UI_MODE_NIGHT_NO
        }
        val dayContext = context.createConfigurationContext(dayConfiguration)

        val forcedLightAtNight = LaunchAppearance.resolveBackgroundColor(
            nightContext,
            BilumeAppThemeState(darkTheme = false, dynamicColor = true),
        )
        val forcedDarkInDay = LaunchAppearance.resolveBackgroundColor(
            dayContext,
            BilumeAppThemeState(darkTheme = true, dynamicColor = true),
        )
        val systemNight = LaunchAppearance.resolveBackgroundColor(
            nightContext,
            BilumeAppThemeState(darkTheme = null, dynamicColor = true),
        )

        assertEquals(BilumeColors.lightScheme(BilumeContrast.Standard).background.toArgb(), forcedLightAtNight)
        assertEquals(BilumeColors.darkScheme(BilumeContrast.Standard).background.toArgb(), forcedDarkInDay)
        assertEquals(BilumeColors.darkScheme(BilumeContrast.Standard).background.toArgb(), systemNight)
    }

    @Test
    fun `root stage switches keep the passed launch frame latch`() {
        val root = BilumeRootState()
        val latch = root.launchFrame
        assertFalse(latch.firstFramePassed)
        assertEquals(BilumeRootStage.Bootstrap, root.stage(ready = false))

        latch.markFirstFramePassed()
        listOf(true, false, true).forEach { ready ->
            root.stage(ready)
            assertSame(latch, root.launchFrame)
            assertTrue(root.launchFrame.firstFramePassed)
        }
        assertEquals(BilumeRootStage.Ready, root.stage(ready = true))
    }

}
