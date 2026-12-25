package app.bilume.shell

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.bilume.core.designsystem.BilumeWidthClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AppScaffoldTest {
    @Test
    fun `compact uses the short navigation bar`() {
        assertEquals(
            AppNavigationShell.BottomBarShort,
            appNavigationShell(BilumeWidthClass.Compact),
        )
    }

    @Test
    fun `medium uses the collapsed rail`() {
        assertEquals(
            AppNavigationShell.RailCollapsed,
            appNavigationShell(BilumeWidthClass.Medium),
        )
    }

    @Test
    fun `expanded large and xl use the expanded rail`() {
        assertEquals(
            AppNavigationShell.RailExpanded,
            appNavigationShell(BilumeWidthClass.Expanded),
        )
        assertEquals(
            AppNavigationShell.RailExpanded,
            appNavigationShell(BilumeWidthClass.Large),
        )
        assertEquals(
            AppNavigationShell.RailExpanded,
            appNavigationShell(BilumeWidthClass.XL),
        )
    }

    @Test
    fun `snackbar chrome offset never goes below zero`() {
        assertEquals(0, snackbarChromeOffsetPx(chromeHeightPx = 0, insetBottomPx = 0))
        assertEquals(0, snackbarChromeOffsetPx(chromeHeightPx = 40, insetBottomPx = 48))
        assertEquals(32, snackbarChromeOffsetPx(chromeHeightPx = 80, insetBottomPx = 48))
        assertEquals(80, snackbarChromeOffsetPx(chromeHeightPx = 80, insetBottomPx = 0))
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

    @Test
    fun `negative inset overshoot clamps to zero while normal insets stay unchanged`() {
        assertEquals(0.dp, shellInsetPadding((-16).dp))
        assertEquals(0.dp, shellInsetPadding((-0.5f).dp))
        assertEquals(0.dp, shellInsetPadding(0.dp))
        assertEquals(24.dp, shellInsetPadding(24.dp))
        assertEquals(48.dp, shellInsetPadding(48.dp))
    }

    @Test
    fun `inset motion spec cannot overshoot and reduce motion snaps`() {
        assertIs<SnapSpec<Dp>>(
            shellInsetSpec(ShellMotionPolicy.Snap),
        )
        val animated = assertIs<SpringSpec<Dp>>(
            shellInsetSpec(ShellMotionPolicy.Animated),
        )
        assertEquals(Spring.DampingRatioNoBouncy, animated.dampingRatio)
    }

    @Test
    fun `reduce motion snaps shell motion while default motion animates`() {
        assertEquals(ShellMotionPolicy.Snap, shellMotionPolicy(reduceMotion = true))
        assertEquals(ShellMotionPolicy.Animated, shellMotionPolicy(reduceMotion = false))
    }

    @Test
    fun `shell inset flags keep content clear of system bars except in full bleed`() {
        assertEquals(
            ShellInsetFlags(start = true, top = true, end = true, bottom = true),
            shellInsetFlags(fullBleedContent = false, showRail = false, showBottomBar = false),
        )
        assertEquals(
            ShellInsetFlags(start = false, top = true, end = true, bottom = true),
            shellInsetFlags(fullBleedContent = false, showRail = true, showBottomBar = false),
        )
        assertEquals(
            ShellInsetFlags(start = true, top = true, end = true, bottom = false),
            shellInsetFlags(fullBleedContent = false, showRail = false, showBottomBar = true),
        )
        assertEquals(
            ShellInsetFlags(start = false, top = false, end = false, bottom = false),
            shellInsetFlags(fullBleedContent = true, showRail = false, showBottomBar = false),
        )
    }

}
