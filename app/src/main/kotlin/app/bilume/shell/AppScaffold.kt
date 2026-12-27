package app.bilume.shell

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.bilume.R
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumePointerSourceRoot
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.LocalBilumeContentWidth
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.designsystem.rememberReduceMotion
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

/** Shell motion: Reduce Motion snaps rail/inset changes immediately instead of animating them. */
internal enum class ShellMotionPolicy {
    Snap,
    Animated,
}

internal fun shellMotionPolicy(reduceMotion: Boolean): ShellMotionPolicy =
    if (reduceMotion) ShellMotionPolicy.Snap else ShellMotionPolicy.Animated

internal fun <T> shellSpatialSpec(policy: ShellMotionPolicy): FiniteAnimationSpec<T> = when (policy) {
    ShellMotionPolicy.Snap -> snap()
    ShellMotionPolicy.Animated -> MotionScheme.expressive().defaultSpatialSpec()
}

internal fun <T> shellEffectsSpec(policy: ShellMotionPolicy): FiniteAnimationSpec<T> = when (policy) {
    ShellMotionPolicy.Snap -> snap()
    ShellMotionPolicy.Animated -> MotionScheme.expressive().fastEffectsSpec()
}

/**
 * Layout spec for safe-drawing inset padding. Padding values must never be negative, so this
 * spec uses a non-bouncy spring that cannot overshoot past its target (0.dp on inset removal).
 */
internal fun shellInsetSpec(policy: ShellMotionPolicy): FiniteAnimationSpec<Dp> = when (policy) {
    ShellMotionPolicy.Snap -> snap()
    ShellMotionPolicy.Animated -> spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
}

/** Clamps an animated inset padding value so spring overshoot can never pass a negative Dp. */
internal fun shellInsetPadding(animated: Dp): Dp = animated.coerceAtLeast(0.dp)

/** Sides that need safe-drawing inset padding around the content region. */
internal data class ShellInsetFlags(
    val start: Boolean,
    val top: Boolean,
    val end: Boolean,
    val bottom: Boolean,
)

internal fun shellInsetFlags(
    fullBleedContent: Boolean,
    showRail: Boolean,
    showBottomBar: Boolean,
): ShellInsetFlags = ShellInsetFlags(
    start = !fullBleedContent && !showRail,
    top = !fullBleedContent,
    end = !fullBleedContent,
    bottom = !fullBleedContent && !showBottomBar,
)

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
    val reduceMotion = rememberReduceMotion()
    val motionPolicy = shellMotionPolicy(reduceMotion)
    val insetSpec = remember(motionPolicy) { shellInsetSpec(motionPolicy) }
    val chromeSpatialSpec = remember(motionPolicy) { shellSpatialSpec<IntSize>(motionPolicy) }
    val effectsSpec = remember(motionPolicy) { shellEffectsSpec<Float>(motionPolicy) }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val safeDrawing = WindowInsets.safeDrawing
    val safeLeft = with(density) { safeDrawing.getLeft(this, layoutDirection).toDp() }
    val safeTop = with(density) { safeDrawing.getTop(this).toDp() }
    val safeRight = with(density) { safeDrawing.getRight(this, layoutDirection).toDp() }
    val safeBottom = with(density) { safeDrawing.getBottom(this).toDp() }
    val insetFlags = shellInsetFlags(
        fullBleedContent = fullBleedContent,
        showRail = showRail,
        showBottomBar = showBottomBar,
    )
    val animatedStart by animateDpAsState(
        targetValue = if (insetFlags.start) safeLeft else 0.dp,
        animationSpec = insetSpec,
        label = "shellInsetStart",
    )
    val animatedTop by animateDpAsState(
        targetValue = if (insetFlags.top) safeTop else 0.dp,
        animationSpec = insetSpec,
        label = "shellInsetTop",
    )
    val animatedEnd by animateDpAsState(
        targetValue = if (insetFlags.end) safeRight else 0.dp,
        animationSpec = insetSpec,
        label = "shellInsetEnd",
    )
    val animatedBottom by animateDpAsState(
        targetValue = if (insetFlags.bottom) safeBottom else 0.dp,
        animationSpec = insetSpec,
        label = "shellInsetBottom",
    )
    val contentInsets = Modifier
        .padding(
            start = shellInsetPadding(animatedStart),
            top = shellInsetPadding(animatedTop),
            end = shellInsetPadding(animatedEnd),
            bottom = shellInsetPadding(animatedBottom),
        )
        .then(
            when {
                fullBleedContent -> Modifier
                !showNavigationChrome || showRail -> Modifier.consumeWindowInsets(WindowInsets.safeDrawing)
                else -> Modifier.consumeWindowInsets(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                )
            },
        )

    var railWidthPx by remember { mutableIntStateOf(0) }
    var bottomChromeHeightPx by remember { mutableIntStateOf(0) }
    val currentContent by rememberUpdatedState(content)
    val movableContent = remember { movableContentOf { currentContent() } }

    BilumePointerSourceRoot(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AnimatedVisibility(
                    visible = showRail,
                    enter = expandHorizontally(
                        animationSpec = chromeSpatialSpec,
                        expandFrom = Alignment.Start,
                        clip = false,
                    ) + fadeIn(animationSpec = effectsSpec),
                    exit = shrinkHorizontally(
                        animationSpec = chromeSpatialSpec,
                        shrinkTowards = Alignment.Start,
                        clip = false,
                    ) + fadeOut(animationSpec = effectsSpec),
                ) {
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
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(contentInsets),
                ) {
                    // Expose the measured content width after the rail and insets are consumed.
                    // Layout-time constraints avoid reading IME insets every frame in composition.
                    CompositionLocalProvider(LocalBilumeContentWidth provides maxWidth) {
                        movableContent()
                    }
                }
            }
            AnimatedVisibility(
                visible = showBottomBar,
                enter = expandVertically(
                    animationSpec = chromeSpatialSpec,
                    expandFrom = Alignment.Bottom,
                    clip = false,
                ) + fadeIn(animationSpec = effectsSpec),
                exit = shrinkVertically(
                    animationSpec = chromeSpatialSpec,
                    shrinkTowards = Alignment.Bottom,
                    clip = false,
                ) + fadeOut(animationSpec = effectsSpec),
            ) {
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
    // ShortNavigationBar 的 EqualWeightContentMeasurePolicy 只按直接子项等分；多个 item 需经
    // 一个 Row 包裹并各占 weight(1f)，直接发射多个子项在真机上只量出第一项（laneV 回归复测）。
    ShortNavigationBar(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth()) {
            NavigationDestination.navigationEntries.forEach { destination ->
                val selected = destination == selectedDestination
                val label = stringResource(destination.labelRes())
                ShortNavigationBarItem(
                    selected = selected,
                    onClick = { onSelectDestination(destination) },
                    icon = { NavigationItemIcon(destination, unreadMessages) },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.weight(1f).navigationItemFocusBorder(),
                )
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
    NavigationRail(modifier = modifier.fillMaxHeight()) {
        NavigationDestination.navigationEntries.forEach { destination ->
            val selected = destination == selectedDestination
            val label = stringResource(destination.labelRes())
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectDestination(destination) },
                icon = { NavigationItemIcon(destination, unreadMessages) },
                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                modifier = Modifier.navigationItemFocusBorder(),
            )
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
    WideNavigationRail(
        state = rememberWideNavigationRailState(initialValue = WideNavigationRailValue.Expanded),
        modifier = modifier.fillMaxHeight(),
    ) {
        NavigationDestination.navigationEntries.forEach { destination ->
            val selected = destination == selectedDestination
            val label = stringResource(destination.labelRes())
            WideNavigationRailItem(
                selected = selected,
                onClick = { onSelectDestination(destination) },
                icon = { NavigationItemIcon(destination, unreadMessages) },
                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                railExpanded = true,
                modifier = Modifier.navigationItemFocusBorder(),
            )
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
