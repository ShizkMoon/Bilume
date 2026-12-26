package app.bilume.navigation

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import app.bilume.AppContainer
import app.bilume.core.auth.AuthState
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumeSharedTransitionLayout
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.navigation.AnimeBiliDetailRoute
import app.bilume.core.navigation.AnimeDetailRoute
import app.bilume.core.navigation.AnimeEmbyDetailRoute
import app.bilume.core.navigation.AnimeEmbyPlayerRoute
import app.bilume.core.navigation.AnimePlayerRoute
import app.bilume.core.navigation.AnimeRulesRoute
import app.bilume.core.navigation.AnimeUnifiedDetailRoute
import app.bilume.core.navigation.BangumiDetailRoute
import app.bilume.core.navigation.BangumiRoute
import app.bilume.core.navigation.BilumeRoute
import app.bilume.core.navigation.CommentRoute
import app.bilume.core.navigation.DownloadsRoute
import app.bilume.core.navigation.DynamicRoute
import app.bilume.core.navigation.FavoritesRoute
import app.bilume.core.navigation.HistoryRoute
import app.bilume.core.navigation.HomeRoute
import app.bilume.core.navigation.LoginRoute
import app.bilume.core.navigation.MessageThreadRoute
import app.bilume.core.navigation.MessagesRoute
import app.bilume.core.navigation.NavigationDestination
import app.bilume.core.navigation.ProfileRoute
import app.bilume.core.navigation.RouteCodec
import app.bilume.core.navigation.SearchRoute
import app.bilume.core.navigation.SettingsRoute
import app.bilume.core.navigation.UserSpaceRoute
import app.bilume.core.navigation.VideoRoute
import app.bilume.core.navigation.WatchLaterRoute
import app.bilume.core.navigation.navigate
import app.bilume.core.navigation.popOrStay
import app.bilume.core.navigation.switchRoot

/**
 * Hosts NavDisplay for every BilumeRoute and wires feature callbacks to route navigation.
 *
 * Composed outside the navigation shell so width class changes swap only the chrome and never
 * rebuild the back stack or scene state.
 */
@Composable
fun BilumeNavDisplay(
    backStack: NavBackStack<NavKey>,
    container: AppContainer,
    authState: AuthState,
    onShowMessage: (String) -> Unit,
    unreadMessages: Int = 0,
    modifier: Modifier = Modifier,
) {
    val onBack: () -> Unit = remember(backStack) { { backStack.popOrStay() } }
    val onOpenRoute: (BilumeRoute) -> Unit = remember(backStack) {
        { route -> backStack.navigate(route) }
    }
    val onSelectDestination: (NavigationDestination) -> Unit = remember(backStack) {
        { destination -> backStack.switchRoot(destination) }
    }
    val onOpenLogin: () -> Unit = remember(backStack) {
        {
            val current = backStack.lastOrNull() as? BilumeRoute
            if (current !is LoginRoute) {
                backStack.navigate(LoginRoute(returnTo = loginReturnTo(current)))
            }
        }
    }
    val onLoggedIn: (LoginRoute) -> Unit = remember(backStack) {
        { loginRoute ->
            if (backStack.lastOrNull() is LoginRoute) backStack.popOrStay()
            val returnTo = loginRoute.returnTo
            if (returnTo != null) {
                val destination = NavigationDestination.fromRouteKey(returnTo)
                if (destination != null) {
                    if (backStack.firstOrNull() != destination.route) {
                        backStack.switchRoot(destination)
                    }
                } else {
                    val target = RouteCodec.decode(returnTo)
                    if (target != null && backStack.lastOrNull() != target) {
                        val root = NavigationDestination.fromRoute(target)
                        if (root != null) {
                            if (backStack.firstOrNull() != root.route) backStack.switchRoot(root)
                        } else {
                            backStack.navigate(target)
                        }
                    }
                }
            }
        }
    }
    val currentAuthState by rememberUpdatedState(authState)
    val currentOnShowMessage by rememberUpdatedState(onShowMessage)
    val currentUnreadMessages by rememberUpdatedState(unreadMessages)
    val entryDecorators = listOf<NavEntryDecorator<NavKey>>(
        rememberSaveableStateHolderNavEntryDecorator(),
        rememberViewModelStoreNavEntryDecorator(),
    )

    val entryProvider = remember(backStack, container, onBack, onOpenRoute, onSelectDestination, onOpenLogin, onLoggedIn) {
        entryProvider<NavKey> {
            entry<HomeRoute> {
                RootScreen(
                    destination = NavigationDestination.HOME,
                    container = container,
                    onSelectDestination = onSelectDestination,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onShowMessage = currentOnShowMessage,
                    unreadMessages = currentUnreadMessages,
                )
            }
            entry<BangumiRoute> {
                RootScreen(
                    destination = NavigationDestination.BANGUMI,
                    container = container,
                    onSelectDestination = onSelectDestination,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<DynamicRoute> {
                RootScreen(
                    destination = NavigationDestination.DYNAMIC,
                    container = container,
                    onSelectDestination = onSelectDestination,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<MessagesRoute> {
                RootScreen(
                    destination = NavigationDestination.MESSAGES,
                    container = container,
                    onSelectDestination = onSelectDestination,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<ProfileRoute> {
                RootScreen(
                    destination = NavigationDestination.PROFILE,
                    container = container,
                    onSelectDestination = onSelectDestination,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onShowMessage = currentOnShowMessage,
                )
            }

            entry<SearchRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<VideoRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                    isActive = backStack.lastOrNull() == route,
                )
            }
            entry<CommentRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                    isActive = backStack.lastOrNull() == route,
                )
            }
            entry<BangumiDetailRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<AnimeUnifiedDetailRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<AnimeDetailRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<AnimeBiliDetailRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<AnimeRulesRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<AnimeEmbyDetailRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<AnimeEmbyPlayerRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<AnimePlayerRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<MessageThreadRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<UserSpaceRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<HistoryRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<FavoritesRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<WatchLaterRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<DownloadsRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<SettingsRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
            entry<LoginRoute> { route ->
                SecondaryScreen(
                    route = route,
                    container = container,
                    authState = currentAuthState,
                    onBack = onBack,
                    onOpenRoute = onOpenRoute,
                    onOpenLogin = onOpenLogin,
                    onLoggedIn = onLoggedIn,
                    onShowMessage = currentOnShowMessage,
                )
            }
        }
    }
    // Messages has no navigation-chrome entry, so hardware/predictive back on its root returns
    // to home instead of leaving the app. NavDisplay only handles back when the stack has a
    // previous entry, so this root-level handler covers both guests and signed-in users.
    val messagesRootActive = backStack.size == 1 && backStack.firstOrNull() is MessagesRoute
    PredictiveBackHandler(enabled = messagesRootActive) { progress ->
        progress.collect { }
        if (backStack.size == 1 && backStack.firstOrNull() is MessagesRoute) {
            backStack.switchRoot(NavigationDestination.HOME)
        }
    }
    // Platform-level scene transitions use the standard motion scheme, not the expressive theme
    // default: the expressive spatial spring (damping 0.8) overshoots, and DESIGN.md forbids
    // bouncy springs for large transitions ("大转场不用 bouncy spring"). Effects specs are
    // identical in both schemes, so fades are unaffected.
    val motion = MotionScheme.standard()
    val reduceMotion = rememberReduceMotion()
    val transitionSpec: SceneTransitionScope.() -> ContentTransform = {
        when {
            reduceMotion -> reducedMotionFade()
            // With no entries below the target, the target is the only root entry: the back
            // stack was replaced by a root switch, not pushed.
            targetState.previousEntries.isEmpty() -> rootSwitchFade(motion)
            else -> sharedAxisX(motion, enterFromStart = false)
        }
    }
    val popTransitionSpec: SceneTransitionScope.() -> ContentTransform = {
        if (reduceMotion) reducedMotionFade() else sharedAxisX(motion, enterFromStart = true)
    }
    val predictivePopTransitionSpec: SceneTransitionScope.(swipeEdge: Int) -> ContentTransform = { swipeEdge ->
        if (reduceMotion) {
            reducedMotionFade()
        } else {
            sharedAxisX(
                motion = motion,
                enterFromStart = when (swipeEdge) {
                    NavigationEvent.EDGE_RIGHT -> false
                    else -> true
                },
            )
        }
    }
    BilumeSharedTransitionLayout(modifier = modifier.fillMaxSize()) {
        NavDisplay(
            backStack = backStack,
            modifier = Modifier.fillMaxSize(),
            onBack = onBack,
            entryDecorators = entryDecorators,
            transitionSpec = transitionSpec,
            popTransitionSpec = popTransitionSpec,
            predictivePopTransitionSpec = predictivePopTransitionSpec,
            entryProvider = entryProvider,
        )
    }
}

private typealias SceneTransitionScope = AnimatedContentTransitionScope<Scene<NavKey>>

/** Reduce Motion keeps only a 150ms cross-fade with no movement or scaling. */
private fun reducedMotionFade(): ContentTransform =
    fadeIn(BilumeMotion.reducedFade()) togetherWith
        fadeOut(BilumeMotion.reducedFade())

/** Fade-through for root-to-root switches: the old root fades out fast, the new one fades in. */
private fun rootSwitchFade(motion: MotionScheme): ContentTransform =
    fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())

/**
 * Shared-axis X with a quarter-width offset and a fade, never a full-width slide.
 *
 * @param enterFromStart true when the new content enters from the leading edge (back and
 * left-edge predictive pop); false when it enters from the trailing edge (push and right-edge
 * predictive pop).
 */
private fun SceneTransitionScope.sharedAxisX(
    motion: MotionScheme,
    enterFromStart: Boolean,
): ContentTransform {
    val enter = slideInHorizontally(motion.defaultSpatialSpec()) { width ->
        if (enterFromStart) -width / 4 else width / 4
    } + fadeIn(motion.fastEffectsSpec())
    val exit = slideOutHorizontally(motion.defaultSpatialSpec()) { width ->
        if (enterFromStart) width / 4 else -width / 4
    } + fadeOut(motion.fastEffectsSpec())
    return (enter togetherWith exit) using SizeTransform(clip = false)
}
