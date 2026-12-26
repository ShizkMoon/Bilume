package app.bilume.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import app.bilume.AppContainer
import app.bilume.core.designsystem.LocalSharedElementVisibilityScope
import app.bilume.core.navigation.AnimeRulesRoute
import app.bilume.core.navigation.BilumeRoute
import app.bilume.core.navigation.DownloadsRoute
import app.bilume.core.navigation.FavoritesRoute
import app.bilume.core.navigation.HistoryRoute
import app.bilume.core.navigation.NavigationDestination
import app.bilume.core.navigation.SearchRoute
import app.bilume.core.navigation.SettingsRoute
import app.bilume.core.navigation.UserSpaceRoute
import app.bilume.core.navigation.WatchLaterRoute
import app.bilume.core.navigation.CommentRoute
import app.bilume.core.navigation.VideoRoute
import app.bilume.feature.bangumi.AnimeHomeScreen
import app.bilume.feature.dynamic.DynamicScreen
import app.bilume.feature.dynamic.DynamicViewModel
import app.bilume.feature.home.HomeScreen
import app.bilume.feature.messages.MessagesScreen
import app.bilume.feature.profile.ProfileScreen
import app.bilume.feature.profile.ProfileViewModel

private const val FavoritesMediaIdMaxLength = 128

/**
 * Validates the favorite folder id with the same rules as [FavoritesRoute] before constructing it,
 * so malformed shelf ids surface as a message instead of throwing during navigation.
 */
internal fun safeFavoritesRoute(mediaId: String?): FavoritesRoute? {
    if (mediaId == null) return FavoritesRoute()
    if (
        mediaId.isEmpty() ||
        mediaId.length > FavoritesMediaIdMaxLength ||
        mediaId != mediaId.trim() ||
        mediaId.any { it.isISOControl() || it.isWhitespace() }
    ) {
        return null
    }
    return runCatching { FavoritesRoute(mediaId) }.getOrNull()
}

/** Content for the five root destinations. */
@Composable
fun RootScreen(
    destination: NavigationDestination,
    container: AppContainer,
    onSelectDestination: (NavigationDestination) -> Unit,
    onOpenRoute: (BilumeRoute) -> Unit,
    onOpenLogin: () -> Unit,
    onShowMessage: (String) -> Unit,
    unreadMessages: Int = 0,
    modifier: Modifier = Modifier,
) {
    val openVideo: (String) -> Unit = { bvid ->
        val route = safeVideoRoute(bvid)
        if (route != null) onOpenRoute(route) else onShowMessage("视频链接无效")
    }
    val openVideoAt: (String, Long?, Int) -> Unit = { bvid, cid, page ->
        val route = safeVideoRoute(bvid, cid = cid, page = page)
        if (route != null) onOpenRoute(route) else onShowMessage("视频链接无效")
    }
    val openVideoComments: (String) -> Unit = { bvid ->
        val route = safeVideoRoute(bvid)?.copy(initialTab = VideoRoute.TAB_COMMENTS)
        if (route != null) onOpenRoute(route) else onShowMessage("视频链接无效")
    }
    val openFavoriteFolder: (String) -> Unit = { mediaId ->
        val route = safeFavoritesRoute(mediaId)
        if (route != null) onOpenRoute(route) else onShowMessage("收藏夹链接无效")
    }
    val sharedBoundsVisibilityScope = LocalNavAnimatedContentScope.current
    CompositionLocalProvider(LocalSharedElementVisibilityScope provides sharedBoundsVisibilityScope) {
        when (destination) {
            NavigationDestination.HOME -> HomeScreen(
                feedRepository = container.repositories.feed,
                onVideoClick = openVideo,
                onContinueWatchingClick = openVideoAt,
                onSearch = { onOpenRoute(SearchRoute) },
                onMessages = { onSelectDestination(NavigationDestination.MESSAGES) },
                unreadMessages = unreadMessages,
                modifier = modifier,
                settingsRepository = container.settingsRepository,
                libraryRepository = container.repositories.library,
            )

            NavigationDestination.BANGUMI -> AnimeHomeScreen(
                repository = container.repositories.anime,
                onOpenDetail = { card ->
                    val route = animeUnifiedDetailRoute(card)
                    if (route != null) {
                        onOpenRoute(route)
                    } else {
                        onShowMessage("无法打开该番剧")
                    }
                },
                onOpenRules = { onOpenRoute(AnimeRulesRoute) },
                onOpenSources = { onOpenRoute(AnimeRulesRoute) },
                modifier = modifier,
            )

            NavigationDestination.DYNAMIC -> {
                val viewModel: DynamicViewModel = viewModel(
                    key = "root:dynamic",
                    factory = DynamicViewModel.factory(
                        dynamicRepository = container.repositories.dynamic,
                        actionRepository = container.repositories.action,
                        isLoggedIn = { container.isLoggedIn.value },
                        commentSent = container.repositories.comment.sentComments,
                    ),
                )
                val loggedIn by container.isLoggedIn.collectAsStateWithLifecycle()
                LaunchedEffect(loggedIn) {
                    viewModel.onLoginStateChanged(loggedIn)
                }
                DynamicScreen(
                    viewModel = viewModel,
                    onUserClick = { mid -> if (mid > 0L) onOpenRoute(UserSpaceRoute(mid)) },
                    onVideoClick = openVideo,
                    onCommentClick = { target ->
                        if (target.oid > 0L && target.type > 0) {
                            onOpenRoute(CommentRoute(oid = target.oid, type = target.type))
                        }
                    },
                    onLoginClick = onOpenLogin,
                    onSearchClick = { onOpenRoute(SearchRoute) },
                    modifier = modifier,
                )
            }

            NavigationDestination.MESSAGES -> MessagesScreen(
                repository = container.repositories.message,
                authState = container.authState,
                onLogin = onOpenLogin,
                onConversationClick = { sessionId ->
                    val route = messageThreadRoute(sessionId)
                    if (route != null) onOpenRoute(route) else onShowMessage("无法打开该会话")
                },
                onOpenSearch = { onOpenRoute(SearchRoute) },
                modifier = modifier,
            )

            NavigationDestination.PROFILE -> {
                val viewModel: ProfileViewModel = viewModel(
                    key = "root:profile",
                    factory = ProfileViewModel.factory(
                        authRepository = container.authRepository,
                        userRepository = container.repositories.user,
                        libraryRepository = container.repositories.library,
                        actionRepository = container.repositories.action,
                        offlineDownloads = container.offlineDownloads,
                    ),
                )
                ProfileScreen(
                    viewModel = viewModel,
                    onVideoClick = openVideoAt,
                    onOpenSettings = { onOpenRoute(SettingsRoute) },
                    onOpenDownloads = { onOpenRoute(DownloadsRoute) },
                    onOpenOffline = { onOpenRoute(DownloadsRoute) },
                    onOpenHistory = { onOpenRoute(HistoryRoute) },
                    onOpenWatchLater = { onOpenRoute(WatchLaterRoute) },
                    onOpenFavorites = { onOpenRoute(FavoritesRoute()) },
                    onOpenFavFolder = openFavoriteFolder,
                    onOpenMessages = { onSelectDestination(NavigationDestination.MESSAGES) },
                    onOpenUserSpace = { mid -> if (mid > 0L) onOpenRoute(UserSpaceRoute(mid)) },
                    onOpenFollowings = { onShowMessage("关注列表暂未接入") },
                    onOpenCoinLog = { onShowMessage("硬币记录暂未接入") },
                    onLogin = onOpenLogin,
                    modifier = modifier,
                )
            }
        }
    }
}
