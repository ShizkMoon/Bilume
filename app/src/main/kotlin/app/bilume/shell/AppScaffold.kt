package app.bilume.shell

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import app.bilume.R
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.navigation.NavigationDestination

/** Navigation chrome selected for the current window width and pane mode. */
enum class AppNavigationShell {
    BottomBarShort,
    BottomBar,
    RailCollapsed,
    RailExpanded,
}

/**
 * Maps window width class and [paneMode] to the navigation chrome.
 *
 * Compact uses the short bottom bar. Medium uses the collapsed rail for a single pane and the
 * standard bottom bar when a feature takes over with two panes in a short window. Expanded,
 * Large, and XL use the expanded rail.
 */
fun appNavigationShell(
    widthClass: BilumeWidthClass,
    paneMode: AppPaneMode = AppPaneMode.SinglePane,
): AppNavigationShell = when (widthClass) {
    BilumeWidthClass.Compact -> AppNavigationShell.BottomBarShort
    BilumeWidthClass.Medium -> when (paneMode) {
        AppPaneMode.SinglePane -> AppNavigationShell.RailCollapsed
        AppPaneMode.TwoPane -> AppNavigationShell.BottomBar
    }
    BilumeWidthClass.Expanded,
    BilumeWidthClass.Large,
    BilumeWidthClass.XL,
    -> AppNavigationShell.RailExpanded
}

/**
 * Returns true when the navigation chrome belongs on screen: only a single root destination
 * (back stack size 1) without the short-link overlay shows the bottom bar or rail.
 */
internal fun shouldShowNavigationChrome(
    backStackSize: Int,
    hasPendingShortLink: Boolean,
): Boolean = backStackSize == 1 && !hasPendingShortLink

/**
 * Adaptive navigation shell around [content].
 *
 * [content] stays in the same composition slot for every [AppNavigationShell], so a width
 * class change swaps only the navigation chrome and keeps the scene inside [content] alive.
 *
 * When [showNavigationChrome] is false, no bar or rail is composed and no space is reserved
 * for it. The content area pads and consumes all safe-drawing insets so its controls stay
 * clear of the system gesture bars.
 */
@Composable
fun AppScaffold(
    selectedDestination: NavigationDestination,
    onSelectDestination: (NavigationDestination) -> Unit,
    modifier: Modifier = Modifier,
    widthClass: BilumeWidthClass = currentBilumeWidthClass,
    paneMode: AppPaneMode = LocalAppPaneModeState.current?.paneMode ?: AppPaneMode.SinglePane,
    unreadMessages: Int = 0,
    showNavigationChrome: Boolean = true,
    content: @Composable () -> Unit,
) {
    val shell = appNavigationShell(widthClass, paneMode)
    val showRail = showNavigationChrome &&
        (shell == AppNavigationShell.RailCollapsed || shell == AppNavigationShell.RailExpanded)
    val showBottomBar = showNavigationChrome && !showRail
    val contentInsets = when {
        !showNavigationChrome -> Modifier
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                ),
            )
            .consumeWindowInsets(WindowInsets.safeDrawing)
        showRail -> Modifier
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom,
                ),
            )
            .consumeWindowInsets(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Start),
            )
        else -> Modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(
                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
            ),
        )
    }
    Column(modifier = modifier.fillMaxSize()) {
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (showRail) {
                when (shell) {
                    AppNavigationShell.BottomBarShort,
                    AppNavigationShell.BottomBar,
                    -> Unit
                    AppNavigationShell.RailCollapsed -> CollapsedRail(
                        selectedDestination = selectedDestination,
                        onSelectDestination = onSelectDestination,
                        unreadMessages = unreadMessages,
                    )
                    AppNavigationShell.RailExpanded -> ExpandedRail(
                        selectedDestination = selectedDestination,
                        onSelectDestination = onSelectDestination,
                        unreadMessages = unreadMessages,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(contentInsets),
            ) {
                content()
            }
        }
        if (showBottomBar) {
            when (shell) {
                AppNavigationShell.RailCollapsed,
                AppNavigationShell.RailExpanded,
                -> Unit
                AppNavigationShell.BottomBarShort -> ShortBar(
                    selectedDestination = selectedDestination,
                    onSelectDestination = onSelectDestination,
                    unreadMessages = unreadMessages,
                )
                AppNavigationShell.BottomBar -> BottomBar(
                    selectedDestination = selectedDestination,
                    onSelectDestination = onSelectDestination,
                    unreadMessages = unreadMessages,
                )
            }
        }
    }
}

@Composable
private fun ShortBar(
    selectedDestination: NavigationDestination,
    onSelectDestination: (NavigationDestination) -> Unit,
    unreadMessages: Int,
) {
    ShortNavigationBar(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            NavigationDestination.entries.forEach { destination ->
                val label = stringResource(destination.labelRes())
                ShortNavigationBarItem(
                    selected = destination == selectedDestination,
                    onClick = { onSelectDestination(destination) },
                    icon = { NavigationItemIcon(destination, unreadMessages) },
                    label = { Text(label, style = MaterialTheme.typography.labelMediumEmphasized) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun BottomBar(
    selectedDestination: NavigationDestination,
    onSelectDestination: (NavigationDestination) -> Unit,
    unreadMessages: Int,
) {
    NavigationBar(modifier = Modifier.fillMaxWidth()) {
        NavigationDestination.entries.forEach { destination ->
            val label = stringResource(destination.labelRes())
            NavigationBarItem(
                selected = destination == selectedDestination,
                onClick = { onSelectDestination(destination) },
                icon = { NavigationItemIcon(destination, unreadMessages) },
                label = { Text(label, style = MaterialTheme.typography.labelMediumEmphasized) },
            )
        }
    }
}

@Composable
private fun CollapsedRail(
    selectedDestination: NavigationDestination,
    onSelectDestination: (NavigationDestination) -> Unit,
    unreadMessages: Int,
) {
    NavigationRail(modifier = Modifier.fillMaxHeight()) {
        NavigationDestination.entries.forEach { destination ->
            val label = stringResource(destination.labelRes())
            NavigationRailItem(
                selected = destination == selectedDestination,
                onClick = { onSelectDestination(destination) },
                icon = { NavigationItemIcon(destination, unreadMessages) },
                label = { Text(label, style = MaterialTheme.typography.labelMediumEmphasized) },
            )
        }
    }
}

@Composable
private fun ExpandedRail(
    selectedDestination: NavigationDestination,
    onSelectDestination: (NavigationDestination) -> Unit,
    unreadMessages: Int,
) {
    WideNavigationRail(
        state = rememberWideNavigationRailState(initialValue = WideNavigationRailValue.Expanded),
        modifier = Modifier.fillMaxHeight(),
    ) {
        NavigationDestination.entries.forEach { destination ->
            val label = stringResource(destination.labelRes())
            WideNavigationRailItem(
                selected = destination == selectedDestination,
                onClick = { onSelectDestination(destination) },
                icon = { NavigationItemIcon(destination, unreadMessages) },
                label = { Text(label, style = MaterialTheme.typography.labelMediumEmphasized) },
                railExpanded = true,
            )
        }
    }
}

@Composable
private fun NavigationItemIcon(
    destination: NavigationDestination,
    unreadMessages: Int,
) {
    val icon = destination.icon()
    val showBadge = destination == NavigationDestination.MESSAGES && unreadMessages > 0
    if (showBadge) {
        BadgedBox(
            badge = {
                Badge {
                    Text(
                        text = if (unreadMessages > 99) "99+" else unreadMessages.toString(),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            },
        ) {
            Icon(imageVector = icon, contentDescription = null)
        }
    } else {
        Icon(imageVector = icon, contentDescription = null)
    }
}

@StringRes
private fun NavigationDestination.labelRes(): Int = when (this) {
    NavigationDestination.HOME -> R.string.nav_home
    NavigationDestination.BANGUMI -> R.string.nav_bangumi
    NavigationDestination.DYNAMIC -> R.string.nav_dynamic
    NavigationDestination.MESSAGES -> R.string.nav_messages
    NavigationDestination.PROFILE -> R.string.nav_profile
}

private fun NavigationDestination.icon(): ImageVector = when (iconKey) {
    "Home" -> BilumeIcons.Home
    "OndemandVideo" -> BilumeIcons.OndemandVideo
    "Explore" -> BilumeIcons.Explore
    "Chat" -> BilumeIcons.Chat
    "Person" -> BilumeIcons.Person
    else -> BilumeIcons.Info
}
