package app.bilume.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import app.bilume.AppContainer
import app.bilume.core.auth.AuthState
import app.bilume.core.designsystem.LocalSharedElementVisibilityScope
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
import app.bilume.core.navigation.ProfileRoute
import app.bilume.core.navigation.SearchRoute
import app.bilume.core.navigation.SettingsRoute
import app.bilume.core.navigation.UserSpaceRoute
import app.bilume.core.navigation.VideoRoute
import app.bilume.core.navigation.WatchLaterRoute
import app.bilume.feature.bangumi.BangumiDetailScreen
import app.bilume.feature.login.LoginScreen
import app.bilume.feature.messages.MessageThreadScreen
import app.bilume.feature.search.SearchScreen
import app.bilume.feature.search.SearchViewModel
import app.bilume.feature.settings.SettingsScreen
import app.bilume.feature.settings.SettingsViewModel
import app.bilume.feature.video.VideoScreen
import app.bilume.screen.FavoritesScreen
import app.bilume.screen.HistoryScreen
import app.bilume.screen.UserSpaceScreen
import app.bilume.screen.WatchLaterScreen
import app.bilume.shell.AppPaneMode
import app.bilume.shell.LocalAppPaneModeState
import kotlinx.coroutines.launch

/** Dispatches every secondary route to its real feature or minimal app screen. */
@Composable
fun SecondaryScreen(
    route: BilumeRoute,
    container: AppContainer,
    authState: AuthState,
    onBack: () -> Unit,
    onOpenRoute: (BilumeRoute) -> Unit,
    onOpenLogin: () -> Unit,
    onLoggedIn: (LoginRoute) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val openVideo: (String, Long?, Int) -> Unit = { bvid, cid, page ->
        val videoRoute = safeVideoRoute(bvid, cid, page)
        if (videoRoute != null) onOpenRoute(videoRoute) else onShowMessage("视频链接无效")
    }
    val sharedBoundsVisibilityScope = LocalNavAnimatedContentScope.current
    CompositionLocalProvider(LocalSharedElementVisibilityScope provides sharedBoundsVisibilityScope) {
        when (route) {
            is SearchRoute -> {
                val viewModel: SearchViewModel = viewModel(
                    key = "route:search",
                    factory = SearchViewModel.factory(repository = container.repositories.search),
                )
                SearchScreen(
                    viewModel = viewModel,
                    onBack = onBack,
                    onVideoClick = { bvid -> openVideo(bvid, null, 1) },
                    onUserClick = { mid -> if (mid > 0L) onOpenRoute(UserSpaceRoute(mid)) },
                    modifier = modifier,
                )
            }

            is VideoRoute -> {
                val paneModeState = LocalAppPaneModeState.current
                VideoScreen(
                    route = route,
                    dependencies = container.videoDependencies,
                    onBack = onBack,
                    modifier = modifier,
                    onLogin = onOpenLogin,
                    onUserClick = { mid -> if (mid > 0L) onOpenRoute(UserSpaceRoute(mid)) },
                    onTwoPaneChange = { twoPane ->
                        paneModeState?.paneMode = if (twoPane) AppPaneMode.TwoPane else AppPaneMode.SinglePane
                    },
                    onOpenVideo = { bvid -> openVideo(bvid, null, 1) },
                )
            }

            is BangumiDetailRoute -> {
                val scope = rememberCoroutineScope()
                BangumiDetailScreen(
                    repository = container.repositories.pgc,
                    seasonId = route.seasonId,
                    epId = route.epId,
                    onBack = onBack,
                    onPlay = { epId ->
                        scope.launch {
                            val videoRoute = resolveEpisodeVideoRoute(
                                repository = container.repositories.pgc,
                                seasonId = route.seasonId,
                                epId = epId,
                            )
                            if (videoRoute != null) {
                                onOpenRoute(videoRoute)
                            } else {
                                onShowMessage("暂时无法播放该剧集")
                            }
                        }
                    },
                    onOpenSearch = { onOpenRoute(SearchRoute) },
                    modifier = modifier,
                )
            }

            is MessageThreadRoute -> MessageThreadScreen(
                repository = container.repositories.message,
                sessionId = route.sessionId,
                authState = container.authState,
                onBack = onBack,
                onLogin = onOpenLogin,
                onOpenSearch = { onOpenRoute(SearchRoute) },
                modifier = modifier,
            )

            is UserSpaceRoute -> UserSpaceScreen(
                mid = route.mid,
                userRepository = container.repositories.user,
                onBack = onBack,
                onOpenVideo = { bvid, cid -> openVideo(bvid, cid, 1) },
                modifier = modifier,
            )

            is HistoryRoute -> HistoryScreen(
                libraryRepository = container.repositories.library,
                authState = authState,
                onBack = onBack,
                onLogin = onOpenLogin,
                onOpenVideo = { bvid, cid -> openVideo(bvid, cid, 1) },
                onShowMessage = onShowMessage,
                modifier = modifier,
            )

            is FavoritesRoute -> FavoritesScreen(
                routeMediaId = route.mediaId,
                libraryRepository = container.repositories.library,
                authState = authState,
                onBack = onBack,
                onLogin = onOpenLogin,
                onOpenVideo = { bvid -> openVideo(bvid, null, 1) },
                onShowMessage = onShowMessage,
                modifier = modifier,
            )

            is WatchLaterRoute -> WatchLaterScreen(
                libraryRepository = container.repositories.library,
                authState = authState,
                onBack = onBack,
                onLogin = onOpenLogin,
                onOpenVideo = { bvid -> openVideo(bvid, null, 1) },
                onShowMessage = onShowMessage,
                modifier = modifier,
            )

            is SettingsRoute -> {
                val viewModel: SettingsViewModel = viewModel(
                    key = "route:settings",
                    factory = SettingsViewModel.factory(
                        repository = container.settingsRepository,
                        clearCache = { target -> container.repositories.clear(target) },
                    ),
                )
                SettingsScreen(
                    viewModel = viewModel,
                    onBack = onBack,
                    modifier = modifier,
                )
            }

            is LoginRoute -> LoginScreen(
                authRepository = container.authRepository,
                onBack = onBack,
                onLoggedIn = { onLoggedIn(route) },
                modifier = modifier,
            )

            HomeRoute,
            BangumiRoute,
            DynamicRoute,
            MessagesRoute,
            ProfileRoute,
            -> Unit
        }
    }
}
