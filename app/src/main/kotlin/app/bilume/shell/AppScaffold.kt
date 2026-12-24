package app.bilume.shell

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.bilume.R
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumeSharedTransitionLayout
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeSharedBounds
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.navigation.NavigationDestination

/** Navigation chrome selected for the current window width. */
enum class AppNavigationShell {
    BottomBarShort,
    RailCollapsed,
    RailExpanded,
}

/**
 * Maps the window width class to the navigation chrome.
 *
 * Compact uses the short bottom bar, Medium uses the collapsed rail, and Expanded, Large, and XL
 * use the expanded rail.
 *
 * There is intentionally no Medium two-pane bottom-bar branch. Pane mode only becomes
 * [AppPaneMode.TwoPane] on the video detail route, which is always a secondary destination, and
 * secondary destinations hide the chrome through [shouldShowNavigationChrome] (DESIGN.md: "二级页
 * 或短链覆盖时隐藏底栏/Rail"). A two-pane window therefore never coincides with visible chrome,
 * so the branch could never render and is removed instead of keeping dead shell state.
 */
fun appNavigationShell(widthClass: BilumeWidthClass): AppNavigationShell = when (widthClass) {
    BilumeWidthClass.Compact -> AppNavigationShell.BottomBarShort
    BilumeWidthClass.Medium -> AppNavigationShell.RailCollapsed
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
 * Extra bottom offset in pixels for the root snackbar host.
 *
 * The host already avoids the navigation bars and IME through window insets, so only the part of
 * the measured navigation chrome that rises above those insets needs an additional offset. The
 * result is `max(0, chromeHeight - inset)`, which places the snackbar exactly above whichever is
 * higher: the chrome or the system inset.
 */
internal fun snackbarChromeOffsetPx(chromeHeightPx: Int, insetBottomPx: Int): Int =
    (chromeHeightPx - insetBottomPx).coerceAtLeast(0)

/**
 * Adaptive navigation shell around [content].
 *
 * [content] is composed through `movableContentOf`, so a width class change swaps only the
 * navigation chrome; the scene inside [content] keeps its composition identity, scroll state, and
 * running animations instead of remounting when the chrome type or visibility changes.
 *
 * When [showNavigationChrome] is false, no bar or rail is composed and no space is reserved
 * for it. The content area pads and consumes all safe-drawing insets so its controls stay
 * clear of the system gesture bars.
 *
 * When [fullBleedContent] is true, the content area applies no safe-drawing inset padding and
 * spans the whole window, including the status bar, cutout and navigation bar regions. Chrome
 * visibility and the snackbar host keep their own inset handling.
 *
 * The root snackbar is hosted here, outside the inset-consuming content area, so it can avoid the
 * navigation bars and IME directly. Its bottom offset follows the measured bottom chrome height
 * and it is horizontally centered in the content region beside the rail.
 */
@Composable
fun AppScaffold(
    selectedDestination: NavigationDestination,
    onSelectDestination: (NavigationDestination) -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    widthClass: BilumeWidthClass = currentBilumeWidthClass,
    unreadMessages: Int = 0,
    showNavigationChrome: Boolean = true,
    fullBleedContent: Boolean = false,
    content: @Composable () -> Unit,
) {
    val shell = appNavigationShell(widthClass)
    val showRail = showNavigationChrome &&
        (shell == AppNavigationShell.RailCollapsed || shell == AppNavigationShell.RailExpanded)
    val showBottomBar = showNavigationChrome && !showRail
    val contentInsets = when {
        fullBleedContent -> Modifier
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

    var railWidthPx by remember { mutableIntStateOf(0) }
    var bottomChromeHeightPx by remember { mutableIntStateOf(0) }
    val currentContent by rememberUpdatedState(content)
    val movableContent = remember { movableContentOf { currentContent() } }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (showRail) {
                    when (shell) {
                        AppNavigationShell.BottomBarShort -> Unit
                        AppNavigationShell.RailCollapsed -> CollapsedRail(
                            selectedDestination = selectedDestination,
                            onSelectDestination = onSelectDestination,
                            unreadMessages = unreadMessages,
                            modifier = Modifier.onSizeChanged { railWidthPx = it.width },
                        )
                        AppNavigationShell.RailExpanded -> ExpandedRail(
                            selectedDestination = selectedDestination,
                            onSelectDestination = onSelectDestination,
                            unreadMessages = unreadMessages,
                            modifier = Modifier.onSizeChanged { railWidthPx = it.width },
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(contentInsets),
                ) {
                    movableContent()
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
                        modifier = Modifier.onSizeChanged { bottomChromeHeightPx = it.height },
                    )
                }
            }
        }

        val density = LocalDensity.current
        val railWidth = if (showRail) with(density) { railWidthPx.toDp() } else 0.dp
        val navigationBarInsets = WindowInsets.navigationBars
        val imeInsets = WindowInsets.ime
        Box(modifier = Modifier.fillMaxSize().padding(start = railWidth)) {
            BilumeSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset {
                        // 无 snackbar 时不读取 IME/导航栏 insets，避免输入法动画驱动无谓的 layout。
                        if (snackbarHostState.currentSnackbarData == null) {
                            return@offset IntOffset.Zero
                        }
                        val insetBottomPx = maxOf(
                            navigationBarInsets.getBottom(this),
                            imeInsets.getBottom(this),
                        )
                        val chromeHeightPx = if (showBottomBar) bottomChromeHeightPx else 0
                        IntOffset(0, -snackbarChromeOffsetPx(chromeHeightPx, insetBottomPx))
                    },
            )
        }
    }
}

@Composable
private fun ShortBar(
    selectedDestination: NavigationDestination,
    onSelectDestination: (NavigationDestination) -> Unit,
    unreadMessages: Int,
    modifier: Modifier = Modifier,
) {
    // ShortNavigationBar 的 EqualWeightContentMeasurePolicy 只按直接子项等分；5 个 item 需经
    // 一个 Row 包裹并各占 weight(1f)，直接发射 5 个子项在真机上只量出第一项（laneV 回归复测）。
    BilumeSharedTransitionLayout(modifier = modifier.fillMaxWidth()) {
        ShortNavigationBar(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth()) {
                NavigationDestination.entries.forEach { destination ->
                    val selected = destination == selectedDestination
                    val label = stringResource(destination.labelRes())
                    ShortNavigationBarItem(
                        selected = selected,
                        onClick = { onSelectDestination(destination) },
                        icon = { NavigationItemIconWithIndicator(destination, unreadMessages, selected) },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.weight(1f).navigationItemFocusBorder(),
                        colors = ShortNavigationBarItemDefaults.colors(
                            selectedIndicatorColor = Color.Transparent,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun CollapsedRail(
    selectedDestination: NavigationDestination,
    onSelectDestination: (NavigationDestination) -> Unit,
    unreadMessages: Int,
    modifier: Modifier = Modifier,
) {
    BilumeSharedTransitionLayout(modifier = modifier.fillMaxHeight()) {
        NavigationRail(modifier = Modifier.fillMaxHeight()) {
            NavigationDestination.entries.forEach { destination ->
                val selected = destination == selectedDestination
                val label = stringResource(destination.labelRes())
                NavigationRailItem(
                    selected = selected,
                    onClick = { onSelectDestination(destination) },
                    icon = { NavigationItemIconWithIndicator(destination, unreadMessages, selected) },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.navigationItemFocusBorder(),
                    colors = NavigationRailItemDefaults.colors(indicatorColor = Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun ExpandedRail(
    selectedDestination: NavigationDestination,
    onSelectDestination: (NavigationDestination) -> Unit,
    unreadMessages: Int,
    modifier: Modifier = Modifier,
) {
    BilumeSharedTransitionLayout(modifier = modifier.fillMaxHeight()) {
        WideNavigationRail(
            state = rememberWideNavigationRailState(initialValue = WideNavigationRailValue.Expanded),
            modifier = Modifier.fillMaxHeight(),
        ) {
            NavigationDestination.entries.forEach { destination ->
                val selected = destination == selectedDestination
                val label = stringResource(destination.labelRes())
                WideNavigationRailItem(
                    selected = selected,
                    onClick = { onSelectDestination(destination) },
                    icon = { NavigationItemIconWithIndicator(destination, unreadMessages, selected) },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    railExpanded = true,
                    modifier = Modifier.navigationItemFocusBorder(),
                    colors = WideNavigationRailItemDefaults.colors(
                        selectedIndicatorColor = Color.Transparent,
                    ),
                )
            }
        }
    }
}

/**
 * Visible keyboard focus ring for navigation items: a 2dp `primary` outline inset inside the
 * item bounds, drawn only while the item holds focus. Layout size and touch targets are
 * unchanged.
 */
@Composable
private fun Modifier.navigationItemFocusBorder(): Modifier =
    bilumeFocusBorder(shape = MaterialTheme.shapes.medium)

/**
 * Navigation icon with a sliding shared-bounds pill behind it.
 *
 * The M3 item indicator is drawn transparent; this pill follows selection through
 * [bilumeSharedBounds], so the same visual pill travels across destinations instead of
 * cross-fading two stationary pills. The custom layout reserves only the 24dp icon slot so the
 * 56x32dp pill can overflow symmetrically without changing navigation layout metrics.
 */
@Composable
private fun NavigationItemIconWithIndicator(
    destination: NavigationDestination,
    unreadMessages: Int,
    selected: Boolean,
) {
    val reduceMotion = rememberReduceMotion()
    val transitionState = remember { MutableTransitionState(selected) }
    transitionState.targetState = selected
    val iconSizePx = with(LocalDensity.current) { 24.dp.roundToPx() }
    Box(
        modifier = Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(Constraints())
            val width = iconSizePx.coerceIn(constraints.minWidth, constraints.maxWidth)
            val height = iconSizePx.coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(width, height) {
                placeable.place((width - placeable.width) / 2, (height - placeable.height) / 2)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        val fadeSpec = if (reduceMotion) {
            BilumeMotion.reducedFade<Float>()
        } else {
            BilumeMotion.effectsFast<Float>()
        }
        AnimatedVisibility(
            visibleState = transitionState,
            enter = fadeIn(fadeSpec),
            exit = fadeOut(fadeSpec),
        ) {
            Box(
                modifier = Modifier
                    .requiredSize(56.dp, 32.dp)
                    .bilumeSharedBounds(key = "nav-indicator-pill", animatedVisibilityScope = this)
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            )
        }
        NavigationItemIcon(destination, unreadMessages)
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
