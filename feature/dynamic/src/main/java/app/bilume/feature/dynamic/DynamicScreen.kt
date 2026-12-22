package app.bilume.feature.dynamic

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bilume.core.common.AppError
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeMediumFlexibleTopAppBar
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.model.DynamicItem
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.flow.distinctUntilChanged

/** Reading width cap for the single-column dynamics feed (DESIGN.md §3). */
private val DynamicReadingWidth = 720.dp

/**
 * Public entry point of the dynamics feature.
 *
 * Collects [DynamicViewModel.uiState], shows [DynamicEffect]s as snackbars (or invokes
 * [onLoginClick] for login-required actions), and renders the adaptive single-column feed.
 *
 * @param onUserClick opens the user space for the given mid.
 * @param onVideoClick opens the video page for the given bvid.
 * @param onCommentClick opens comments for the given bvid; called only for video-backed items.
 * @param onLoginClick opens the login flow from the login guide or login-required action.
 */
@Composable
fun DynamicScreen(
    viewModel: DynamicViewModel,
    onUserClick: (Long) -> Unit,
    onVideoClick: (String) -> Unit,
    onCommentClick: (String) -> Unit,
    onLoginClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val currentOnLoginClick by rememberUpdatedState(onLoginClick)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is DynamicEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
                DynamicEffect.RequireLogin -> currentOnLoginClick()
            }
        }
    }
    DynamicScreenContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onRefresh = viewModel::refresh,
        onRetry = viewModel::retry,
        onRetryLoadMore = viewModel::retryLoadMore,
        onVisibleIndexChanged = viewModel::onVisibleIndexChanged,
        onUserClick = onUserClick,
        onVideoClick = onVideoClick,
        onCommentClick = onCommentClick,
        onLikeClick = viewModel::onLikeClick,
        onForwardClick = viewModel::onForwardClick,
        onFollowClick = viewModel::onFollowClick,
        onLoginClick = onLoginClick,
        modifier = modifier,
    )
}

@Composable
internal fun DynamicScreenContent(
    state: DynamicUiState,
    snackbarHostState: SnackbarHostState,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onVisibleIndexChanged: (Int) -> Unit,
    onUserClick: (Long) -> Unit,
    onVideoClick: (String) -> Unit,
    onCommentClick: (String) -> Unit,
    onLikeClick: (DynamicItem) -> Unit,
    onForwardClick: (DynamicItem) -> Unit,
    onFollowClick: (DynamicItem) -> Unit,
    onLoginClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val widthClass = currentBilumeWidthClass
    val horizontalPadding = widthClass.horizontalPadding
    val nowSec = remember { System.currentTimeMillis() / 1000L }
    var viewerImage by rememberSaveable { mutableStateOf<String?>(null) }
    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                BilumeMediumFlexibleTopAppBar(
                    title = "动态",
                    actions = {
                        BilumeIconButton(
                            icon = BilumeIcons.Refresh,
                            contentDescription = "刷新动态",
                            onClick = onRefresh,
                            enabled = !state.refreshing && !state.loginRequired,
                        )
                    },
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = horizontalPadding),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = DynamicReadingWidth)
                            .fillMaxWidth()
                            .fillMaxHeight(),
                    ) {
                        when {
                            state.loginRequired -> StatusPage(
                                state = StatusPageState.Empty(
                                    title = "登录后查看关注动态",
                                    description = "登录后会自动刷新关注动态",
                                    icon = BilumeIcons.AccountCircle,
                                    actionLabel = "去登录",
                                ),
                                onRetry = onLoginClick,
                                retryLabel = "去登录",
                                modifier = Modifier.fillMaxSize(),
                            )

                            !state.initialized && state.refreshError == null ->
                                DynamicFeedSkeleton(modifier = Modifier.fillMaxSize())

                            state.items.isEmpty() && state.refreshError != null -> FeedErrorContent(
                                error = state.refreshError,
                                onRetry = onRetry,
                                onLoginClick = onLoginClick,
                                modifier = Modifier.fillMaxSize(),
                            )

                            state.items.isEmpty() -> StatusPage(
                                state = StatusPageState.Empty(
                                    title = "还没有关注动态",
                                    description = "关注喜欢的 UP 主后，这里会显示他们的更新",
                                    icon = BilumeIcons.Inbox,
                                ),
                                modifier = Modifier.fillMaxSize(),
                            )

                            else -> DynamicFeedList(
                                state = state,
                                nowSec = nowSec,
                                onRefresh = onRefresh,
                                onRetryLoadMore = onRetryLoadMore,
                                onVisibleIndexChanged = onVisibleIndexChanged,
                                onUserClick = onUserClick,
                                onVideoClick = onVideoClick,
                                onCommentClick = onCommentClick,
                                onLikeClick = onLikeClick,
                                onForwardClick = onForwardClick,
                                onFollowClick = onFollowClick,
                                onImageClick = { url -> viewerImage = url },
                            )
                        }
                    }
                }
            }
            BilumeSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = horizontalPadding, vertical = 8.dp),
            )
        }
    }
    val imageUrl = viewerImage
    if (imageUrl != null) {
        DynamicImageViewer(
            url = imageUrl,
            onDismiss = { viewerImage = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DynamicFeedList(
    state: DynamicUiState,
    nowSec: Long,
    onRefresh: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onVisibleIndexChanged: (Int) -> Unit,
    onUserClick: (Long) -> Unit,
    onVideoClick: (String) -> Unit,
    onCommentClick: (String) -> Unit,
    onLikeClick: (DynamicItem) -> Unit,
    onForwardClick: (DynamicItem) -> Unit,
    onFollowClick: (DynamicItem) -> Unit,
    onImageClick: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { index ->
                if (index >= 0) onVisibleIndexChanged(index)
            }
    }
    PullToRefreshBox(
        isRefreshing = state.refreshing && state.items.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val refreshError = state.refreshError
            if (refreshError != null && state.items.isNotEmpty()) {
                item(key = "refresh-error", contentType = "banner") {
                    InlineErrorBanner(error = refreshError, onRetry = onRefresh)
                }
            }
            items(
                items = state.items,
                key = { card ->
                    card.item.id.ifBlank { "dynamic-${card.item.hashCode()}" }
                },
                contentType = { card -> card.item::class.simpleName ?: "dynamic" },
            ) { card ->
                DynamicCard(
                    card = card,
                    nowSec = nowSec,
                    onUserClick = onUserClick,
                    onVideoClick = onVideoClick,
                    onCommentClick = onCommentClick,
                    onLikeClick = onLikeClick,
                    onForwardClick = onForwardClick,
                    onFollowClick = onFollowClick,
                    onImageClick = onImageClick,
                )
            }
            when {
                state.loadMoreError != null -> item(key = "load-more-error", contentType = "footer") {
                    LoadMoreErrorFooter(
                        error = state.loadMoreError,
                        onRetry = onRetryLoadMore,
                    )
                }

                state.loadingMore -> item(key = "load-more-loading", contentType = "footer") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BilumeLoading()
                    }
                }

                state.endReached && state.items.isNotEmpty() -> item(key = "end", contentType = "footer") {
                    Text(
                        text = "没有更多动态了",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedErrorContent(
    error: AppError,
    onRetry: () -> Unit,
    onLoginClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val message = remember(error) { error.toUiMessage() }
    val loginNeeded = message.nextAction == UiNextAction.Login
    val status = when {
        error == AppError.NetworkUnavailable -> StatusPageState.Offline()
        loginNeeded -> StatusPageState.Error(
            title = message.title,
            description = message.description,
            icon = BilumeIcons.AccountCircle,
            canRetry = true,
        )

        else -> StatusPageState.Error(
            title = message.title,
            description = message.description,
            icon = BilumeIcons.Warning,
            canRetry = message.canRetry,
        )
    }
    StatusPage(
        state = status,
        modifier = modifier,
        onRetry = if (loginNeeded) onLoginClick else onRetry,
        retryLabel = if (loginNeeded) "去登录" else "重试",
    )
}

@Composable
private fun InlineErrorBanner(
    error: AppError,
    onRetry: () -> Unit,
) {
    val message = remember(error) { error.toUiMessage() }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BilumeIcon(
                icon = BilumeIcons.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${message.title}，${message.description}",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onRetry) {
                Text(text = "重试", style = MaterialTheme.typography.labelLargeEmphasized)
            }
        }
    }
}

@Composable
private fun LoadMoreErrorFooter(
    error: AppError,
    onRetry: () -> Unit,
) {
    val message = remember(error) { error.toUiMessage() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "${message.title}，${message.description}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = onRetry) {
            Text(text = "重试", style = MaterialTheme.typography.labelLargeEmphasized)
        }
    }
}

@Composable
private fun DynamicFeedSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(3) {
            DynamicCardSkeleton()
        }
    }
}

@Composable
private fun DynamicCardSkeleton() {
    BilumeCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BilumeSkeleton(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                BilumeSkeleton(
                    modifier = Modifier
                        .width(120.dp)
                        .height(14.dp),
                    shape = MaterialTheme.shapes.small,
                )
                Spacer(Modifier.height(6.dp))
                BilumeSkeleton(
                    modifier = Modifier
                        .width(64.dp)
                        .height(12.dp),
                    shape = MaterialTheme.shapes.small,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        BilumeSkeleton(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp),
            shape = MaterialTheme.shapes.small,
        )
        Spacer(Modifier.height(8.dp))
        BilumeSkeleton(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .height(14.dp),
            shape = MaterialTheme.shapes.small,
        )
        Spacer(Modifier.height(12.dp))
        BilumeSkeleton(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f),
            shape = MaterialTheme.shapes.medium,
        )
    }
}

@Composable
private fun DynamicImageViewer(
    url: String,
    onDismiss: () -> Unit,
) {
    val reduceMotion = rememberReduceMotion()
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = true
    val dismiss = { visibleState.targetState = false }
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        LaunchedEffect(visibleState.isIdle, visibleState.currentState) {
            if (visibleState.isIdle && !visibleState.currentState) onDismiss()
        }
        AnimatedVisibility(
            visibleState = visibleState,
            modifier = Modifier.fillMaxSize(),
            enter = if (reduceMotion) {
                fadeIn(tween(BilumeMotion.ReducedMotionFadeMillis))
            } else {
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                    scaleIn(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>(),
                        initialScale = 0.92f,
                    )
            },
            exit = if (reduceMotion) {
                fadeOut(tween(BilumeMotion.ReducedMotionFadeMillis))
            } else {
                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec<Float>()) +
                    scaleOut(
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
                        targetScale = 0.92f,
                    )
            },
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim)
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                val viewerWidth = maxWidth
                val viewerHeight = maxHeight
                DynamicRemoteImage(
                    url = url,
                    width = viewerWidth,
                    height = viewerHeight,
                    modifier = Modifier.fillMaxSize(),
                    contentDescription = "动态大图",
                    shape = RectangleShape,
                    contentScale = ContentScale.Fit,
                    onClick = dismiss,
                    onClickLabel = "关闭大图",
                )
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                ) {
                    BilumeIconButton(
                        icon = BilumeIcons.Close,
                        contentDescription = "关闭大图",
                        onClick = dismiss,
                    )
                }
            }
        }
    }
}
