package app.bilume.navigation

import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.navigation3.ui.NavDisplay
import app.bilume.AppContainer
import app.bilume.core.auth.AuthState
import app.bilume.core.navigation.BangumiDetailRoute
import app.bilume.core.navigation.BangumiRoute
import app.bilume.core.navigation.BilumeRoute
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
    NavDisplay(
        backStack = backStack,
        modifier = modifier.fillMaxSize(),
        onBack = onBack,
        entryDecorators = entryDecorators,
        entryProvider = entryProvider,
    )
}
