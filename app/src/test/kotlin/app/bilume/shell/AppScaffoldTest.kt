package app.bilume.shell

import app.bilume.core.designsystem.BilumeWidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppScaffoldTest {
    @Test
    fun `compact uses the short navigation bar regardless of pane mode`() {
        assertEquals(
            AppNavigationShell.BottomBarShort,
            appNavigationShell(BilumeWidthClass.Compact, AppPaneMode.SinglePane),
        )
        assertEquals(
            AppNavigationShell.BottomBarShort,
            appNavigationShell(BilumeWidthClass.Compact, AppPaneMode.TwoPane),
        )
    }

    @Test
    fun `medium single pane uses the collapsed rail`() {
        assertEquals(
            AppNavigationShell.RailCollapsed,
            appNavigationShell(BilumeWidthClass.Medium, AppPaneMode.SinglePane),
        )
    }

    @Test
    fun `medium two pane uses the standard bottom bar`() {
        assertEquals(
            AppNavigationShell.BottomBar,
            appNavigationShell(BilumeWidthClass.Medium, AppPaneMode.TwoPane),
        )
    }

    @Test
    fun `expanded large and xl use the expanded rail`() {
        assertEquals(
            AppNavigationShell.RailExpanded,
            appNavigationShell(BilumeWidthClass.Expanded, AppPaneMode.SinglePane),
        )
        assertEquals(
            AppNavigationShell.RailExpanded,
            appNavigationShell(BilumeWidthClass.Large, AppPaneMode.TwoPane),
        )
        assertEquals(
            AppNavigationShell.RailExpanded,
            appNavigationShell(BilumeWidthClass.XL, AppPaneMode.SinglePane),
        )
    }

    @Test
    fun `navigation chrome shows only on a single root destination`() {
        assertTrue(shouldShowNavigationChrome(backStackSize = 1, hasPendingShortLink = false))
        assertFalse(shouldShowNavigationChrome(backStackSize = 2, hasPendingShortLink = false))
        assertFalse(shouldShowNavigationChrome(backStackSize = 3, hasPendingShortLink = false))
    }

    @Test
    fun `navigation chrome hides while the short link overlay is open`() {
        assertFalse(shouldShowNavigationChrome(backStackSize = 1, hasPendingShortLink = true))
        assertFalse(shouldShowNavigationChrome(backStackSize = 2, hasPendingShortLink = true))
    }
}
