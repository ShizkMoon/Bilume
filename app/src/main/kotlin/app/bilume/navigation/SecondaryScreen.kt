package app.bilume.navigation

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import app.bilume.AppContainer
import app.bilume.core.auth.AuthState
import app.bilume.core.danmaku.DanmakuConfig
import app.bilume.core.designsystem.BilumeMediaTheme
import app.bilume.core.designsystem.LocalSharedElementVisibilityScope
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
import app.bilume.core.navigation.DynamicRoute
import app.bilume.core.navigation.FavoritesRoute
import app.bilume.core.navigation.HistoryRoute
import app.bilume.core.navigation.HomeRoute
import app.bilume.core.navigation.LoginRoute
import app.bilume.core.navigation.MessageThreadRoute
import app.bilume.core.navigation.MessagesRoute
import app.bilume.core.navigation.ProfileRoute
import app.bilume.core.navigation.SearchRoute
import app.bilume.core.navigation.DownloadsRoute
import app.bilume.core.navigation.SettingsRoute
import app.bilume.core.navigation.UserSpaceRoute
import app.bilume.core.navigation.VideoRoute
import app.bilume.core.navigation.WatchLaterRoute
import app.bilume.feature.bangumi.AnimeDetailScreen
import app.bilume.feature.bangumi.AnimePlayerScreen
import app.bilume.feature.bangumi.AnimeUnifiedDetailScreen
import app.bilume.feature.bangumi.AnimeRulesScreen
import app.bilume.feature.bangumi.BangumiDetailScreen
import app.bilume.feature.bangumi.BiliAnimeDetailScreen
import app.bilume.feature.bangumi.EmbyAnimeDetailScreen
import app.bilume.feature.bangumi.EmbyAnimePlayerScreen
import app.bilume.feature.bangumi.LocalAnimePlayerEngineFactory
import app.bilume.feature.login.LoginScreen
import app.bilume.feature.messages.MessageThreadScreen
import app.bilume.feature.search.SearchScreen
import app.bilume.feature.search.SearchViewModel
import app.bilume.feature.profile.OfflineDownloadsScreen
import app.bilume.feature.settings.SettingsScreen
import app.bilume.feature.settings.SettingsViewModel
import app.bilume.feature.video.CommentThreadScreen
import app.bilume.feature.video.CommentThreadViewModel
import app.bilume.feature.video.VideoScreen
import app.bilume.feature.video.toDanmakuConfig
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
    isActive: Boolean = true,
) {
    val openVideo: (String, Long?, Int) -> Unit = { bvid, cid, page ->
        val videoRoute = safeVideoRoute(bvid, cid, page)
        if (videoRoute != null) onOpenRoute(videoRoute) else onShowMessage("视频链接无效")
    }
    val sharedBoundsVisibilityScope = LocalNavAnimatedContentScope.current
    val animePlayerEngineFactory = remember(container) {
        { container.media3PlayerFactory.create() }
    }
    CompositionLocalProvider(
        LocalSharedElementVisibilityScope provides sharedBoundsVisibilityScope,
        LocalAnimePlayerEngineFactory provides animePlayerEngineFactory,
    ) {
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

            is CommentRoute -> {
                val viewModel: CommentThreadViewModel = viewModel(
                    key = "route:comment:${route.oid}:${route.type}",
                    factory = CommentThreadViewModel.factory(
                        comments = container.videoDependencies.comments,
                        oid = route.oid,
                        type = route.type,
                        isLoggedIn = container.isLoggedIn,
                    ),
                )
                CommentThreadScreen(
                    viewModel = viewModel,
                    onBack = onBack,
                    onLogin = onOpenLogin,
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
                    onPlayOfflineVideo = { bvid, cid -> openVideo(bvid, cid, 1) },
                    isActive = isActive,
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

            is AnimeUnifiedDetailRoute -> AnimeUnifiedDetailScreen(
                repository = container.repositories.anime,
                title = route.title,
                year = route.year,
                bgmId = route.bgmId,
                biliSeasonId = route.biliSeasonId,
                embySeriesId = route.embySeriesId,
                onBack = onBack,
                onOpenRules = { onOpenRoute(AnimeRulesRoute) },
                onPlayKazumi = { request -> onOpenRoute(animePlayerRoute(request)) },
                onPlayBili = { bvid, cid -> openVideo(bvid, cid, 1) },
                onPlayEmby = { target -> onOpenRoute(animeEmbyPlayerRoute(target)) },
                modifier = modifier,
            )

            is AnimeDetailRoute -> AnimeDetailScreen(
                repository = container.repositories.anime,
                bgmId = route.bgmId,
                onBack = onBack,
                onOpenRules = { onOpenRoute(AnimeRulesRoute) },
                onPlay = { request -> onOpenRoute(animePlayerRoute(request)) },
                modifier = modifier,
            )

            is AnimeBiliDetailRoute -> BiliAnimeDetailScreen(
                repository = container.repositories.anime,
                seasonId = route.seasonId,
                onBack = onBack,
                onPlay = { bvid, cid -> openVideo(bvid, cid, 1) },
                modifier = modifier,
            )

            is AnimeEmbyDetailRoute -> EmbyAnimeDetailScreen(
                repository = container.repositories.anime,
                seriesId = route.seriesId,
                onBack = onBack,
                onPlay = { target -> onOpenRoute(animeEmbyPlayerRoute(target)) },
                modifier = modifier,
            )

            AnimeRulesRoute -> AnimeRulesScreen(
                repository = container.repositories.anime,
                onBack = onBack,
                modifier = modifier,
            )

            is AnimeEmbyPlayerRoute -> {
                AnimePlayerImmersiveEffect()
                BilumeMediaTheme {
                EmbyAnimePlayerScreen(
                    repository = container.repositories.anime,
                    subjectId = route.subjectId,
                    subjectTitle = route.subjectTitle,
                    episodeLabel = route.episodeLabel,
                    episodeSort = route.episodeSort,
                    episodeExternalId = route.episodeExternalId,
                    container = route.container,
                    onBack = onBack,
                    danmakuConfig = rememberPlayerDanmakuConfig(container),
                    modifier = modifier.fillMaxSize(),
                )
                }
            }

            is AnimePlayerRoute -> {
                AnimePlayerImmersiveEffect()
                BilumeMediaTheme {
                AnimePlayerScreen(
                    repository = container.repositories.anime,
                    subjectId = route.subjectId,
                    subjectTitle = route.subjectTitle,
                    episodeLabel = route.episodeLabel,
                    episodeSort = route.episodeSort,
                    ruleId = route.ruleId,
                    ruleName = route.ruleName,
                    matchedTitle = route.matchedTitle,
                    chapterTitle = route.chapterTitle,
                    pageUrl = route.pageUrl,
                    onBack = onBack,
                    danmakuConfig = rememberPlayerDanmakuConfig(container),
                    modifier = modifier.fillMaxSize(),
                )
                }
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
                        cacheUsageProvider = { container.repositories.cacheUsage() },
                    ),
                )
                SettingsScreen(
                    viewModel = viewModel,
                    onBack = onBack,
                    modifier = modifier,
                )
            }

            is DownloadsRoute -> OfflineDownloadsScreen(
                offlineDownloads = container.offlineDownloads,
                onBack = onBack,
                onPlayVideo = { bvid, cid ->
                    safeVideoRoute(bvid, cid = cid)?.let(onOpenRoute)
                },
                modifier = modifier,
            )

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

@Composable
private fun rememberPlayerDanmakuConfig(container: AppContainer): DanmakuConfig {
    val preferences by container.settingsRepository.preferences.collectAsStateWithLifecycle(
        initialValue = null,
    )
    return remember(preferences?.danmaku) {
        preferences?.danmaku?.toDanmakuConfig() ?: DanmakuConfig()
    }
}

/**
 * Hides the system bars while the full-screen anime player is shown and restores them on exit.
 *
 * The hidden bars use white icons so the transient swipe-in bars stay legible over the black
 * player surface; the previous appearance flags are restored before the bars reappear.
 */
@Composable
private fun AnimePlayerImmersiveEffect() {
    val activity = LocalActivity.current
    val view = LocalView.current
    val window = activity?.window
    DisposableEffect(window, view) {
        if (window == null) return@DisposableEffect onDispose { }
        val controller = WindowCompat.getInsetsController(window, view)
        val previousLightStatusBars = controller.isAppearanceLightStatusBars
        val previousLightNavigationBars = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.isAppearanceLightStatusBars = previousLightStatusBars
            controller.isAppearanceLightNavigationBars = previousLightNavigationBars
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
