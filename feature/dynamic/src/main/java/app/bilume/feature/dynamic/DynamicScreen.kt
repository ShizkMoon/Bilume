package app.bilume.feature.dynamic

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.bilume.core.common.AppError
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeInlineStateMessage
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.bilumeAnimateItem
import app.bilume.core.designsystem.bilumeContentWidthClass
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.designsystem.rememberSkeletonVisible
import app.bilume.core.model.CommentTarget
import app.bilume.core.model.DynamicItem
import app.bilume.core.ui.BiliImageUrl
import app.bilume.core.ui.CoverPrefetchEntry
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.coverPrefetchEntry
import app.bilume.core.ui.enqueueCoverPrefetch
import app.bilume.core.ui.planCoverPrefetch
import app.bilume.core.ui.sanitizeLinkUrl
import app.bilume.core.ui.toBilumeState
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Reading width cap for the single-column dynamics feed (DESIGN.md §3). */
/** Converts a lazy-list position to a dynamic-item index after discounting full-width headers. */
internal fun dynamicItemIndexForVisiblePosition(
    visibleIndex: Int,
    itemCount: Int,
    headerCount: Int,
): Int {
    if (itemCount <= 0 || visibleIndex < headerCount) return -1
    return (visibleIndex - headerCount).coerceAtMost(itemCount - 1)
}

/** Stable type discriminator used in lazy-list keys and test tags. */
internal fun dynamicItemTypeKey(item: DynamicItem): String = when (item) {
    is DynamicItem.Video -> "video"
    is DynamicItem.ImageText -> "image"
    is DynamicItem.Text -> "text"
    is DynamicItem.Forward -> "forward"
    is DynamicItem.Article -> "article"
    is DynamicItem.Unknown -> "unknown"
}

/**
 * Lazy-list key for a dynamic item: type, server id and list index.
 *
 * The type separates items that share an id across kinds, and the index keeps duplicate rows
 * from colliding when a page repeats the same id or has no id at all. Blank ids use a separate
 * namespace so a server id literally equal to [BLANK_ID_NAMESPACE] cannot collide with them.
 */
internal fun dynamicItemKey(index: Int, item: DynamicItem): String =
    if (item.id.isBlank()) {
        "$BLANK_ID_NAMESPACE:${dynamicItemTypeKey(item)}:$index"
    } else {
        "${dynamicItemTypeKey(item)}:${item.id}:$index"
    }

private const val BLANK_ID_NAMESPACE = "blank"

/**
 * Lazy-list keys for a whole page: non-blank ids use their occurrence ordinal within the same
 * type and id, so inserting a row before them keeps their keys stable. Blank ids fall back to the
 * list index.
 */
internal fun dynamicItemKeys(items: List<DynamicItem>): List<String> {
    val occurrences = HashMap<String, Int>()
    return items.mapIndexed { index, item ->
        if (item.id.isBlank()) {
            dynamicItemKey(index, item)
        } else {
            val bucket = "${dynamicItemTypeKey(item)}:${item.id}"
            val ordinal = occurrences.getOrDefault(bucket, 0)
            occurrences[bucket] = ordinal + 1
            dynamicItemKey(ordinal, item)
        }
    }
}

/**
 * Creates a click handler for external http/https URLs that never throws into the UI.
 *
 * Invalid schemes are rejected before opening; `UriHandler.openUri` failures surface
 * [failureMessage] through [snackbarHostState]. Non-suspending open failures are caught, while
 * coroutine cancellation is never intercepted.
 */
@Composable
internal fun rememberExternalLinkOpener(
    snackbarHostState: SnackbarHostState,
    failureMessage: String,
): (String) -> Unit {
    val uriHandler = LocalUriHandler.current
    val coroutineScope = rememberCoroutineScope()
    return remember(uriHandler, coroutineScope, snackbarHostState, failureMessage) {
        { raw ->
            val url = sanitizeLinkUrl(raw)
            if (url == null) {
                coroutineScope.launch { snackbarHostState.showSnackbar(failureMessage) }
            } else {
                val opened = runCatching { uriHandler.openUri(url) }
                if (opened.isFailure) {
                    coroutineScope.launch { snackbarHostState.showSnackbar(failureMessage) }
                }
            }
        }
    }
}

/** 动态预取输入：最后可见项、列表项数量与当前封面条目。 */
private data class DynamicPrefetchInput(
    val lastVisibleIndex: Int,
    val itemCount: Int,
    val entries: List<CoverPrefetchEntry>,
)

/**
 * Public entry point of the dynamics feature.
 *
 * Collects [DynamicViewModel.uiState], shows [DynamicEffect]s as snackbars (or invokes
 * [onLoginClick] for login-required actions), and renders the adaptive single-column feed.
 *
 * @param onUserClick opens the user space for the given mid.
 * @param onVideoClick opens the video page for the given bvid.
 * @param onCommentClick opens the shared comment sheet for the item's comment target (oid/type).
 * @param onLoginClick opens the login flow from the login guide or login-required action.
 */
@Composable
fun DynamicScreen(
    viewModel: DynamicViewModel,
    onUserClick: (Long) -> Unit,
    onVideoClick: (String) -> Unit,
    onCommentClick: (CommentTarget) -> Unit,
    onLoginClick: () -> Unit,
    modifier: Modifier = Modifier,
    onSearchClick: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val currentOnLoginClick by rememberUpdatedState(onLoginClick)
    val onRefresh = remember(viewModel) { viewModel::refresh }
    val onRetry = remember(viewModel) { viewModel::retry }
    val onRetryLoadMore = remember(viewModel) { viewModel::retryLoadMore }
    val onVisibleIndexChanged = remember(viewModel) { viewModel::onVisibleIndexChanged }
    val onLikeClick = remember(viewModel) { viewModel::onLikeClick }
    val onForwardClick = remember(viewModel) { viewModel::onForwardClick }
    val onFollowClick = remember(viewModel) { viewModel::onFollowClick }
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
        onRefresh = onRefresh,
        onRetry = onRetry,
        onRetryLoadMore = onRetryLoadMore,
        onVisibleIndexChanged = onVisibleIndexChanged,
        onUserClick = onUserClick,
        onVideoClick = onVideoClick,
        onCommentClick = onCommentClick,
        onLikeClick = onLikeClick,
        onForwardClick = onForwardClick,
        onFollowClick = onFollowClick,
        onLoginClick = onLoginClick,
        modifier = modifier,
        onSearchClick = onSearchClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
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
    onCommentClick: (CommentTarget) -> Unit,
    onLikeClick: (DynamicItem) -> Unit,
    onForwardClick: (DynamicItem) -> Unit,
    onFollowClick: (DynamicItem) -> Unit,
    onLoginClick: () -> Unit,
    modifier: Modifier = Modifier,
    onSearchClick: (() -> Unit)? = null,
    onArticleClick: ((String) -> Unit)? = null,
    onLinkClick: ((String) -> Unit)? = null,
) {
    val widthClass = bilumeContentWidthClass(currentBilumeContentWidth)
    val horizontalPadding = widthClass.horizontalPadding
    val nowSec = remember { System.currentTimeMillis() / 1000L }
    val defaultArticleOpener = rememberExternalLinkOpener(
        snackbarHostState = snackbarHostState,
        failureMessage = "无法打开文章链接",
    )
    val defaultLinkOpener = rememberExternalLinkOpener(
        snackbarHostState = snackbarHostState,
        failureMessage = "无法打开链接",
    )
    val articleClick = onArticleClick ?: defaultArticleOpener
    val linkClick = onLinkClick ?: defaultLinkOpener
    val viewerImageState = rememberSaveable { mutableStateOf<String?>(null) }
    val viewerImage = viewerImageState.value
    val handleImageClick: (String) -> Unit = remember(viewerImageState) {
        { raw ->
            val url = raw.trim()
            if (url.isNotEmpty() && BiliImageUrl.normalize(url) != null) {
                viewerImageState.value = url
            }
        }
    }
    val dismissViewer: () -> Unit = remember(viewerImageState) {
        { viewerImageState.value = null }
    }
    val initialFocusRequester = remember { FocusRequester() }
    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                CenterAlignedTopAppBar(
                    title = { Text("动态") },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    actions = {
                        IconButton(
                            onClick = onRefresh,
                            enabled = !state.refreshing && !state.loginRequired,
                        ) {
                            Icon(
                                imageVector = BilumeIcons.Refresh,
                                contentDescription = "刷新动态",
                            )
                        }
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
                            .widthIn(max = BilumeWidthTokens.Reading)
                            .fillMaxWidth()
                            .fillMaxHeight(),
                    ) {
                        when {
                            state.loginRequired -> BilumeStateMessage(
                                state = BilumeState.Empty(
                                    title = "登录后查看关注动态",
                                    description = "登录后会自动刷新关注动态",
                                    icon = BilumeIcons.AccountCircle,
                                    actionLabel = "去登录",
                                ),
                                onRetry = onLoginClick,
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

                            state.items.isEmpty() -> BilumeStateMessage(
                                state = BilumeState.Empty(
                                    title = "还没有关注动态",
                                    description = "关注喜欢的 UP 主后，这里会显示他们的更新",
                                    icon = BilumeIcons.Inbox,
                                    actionLabel = if (onSearchClick != null) "去搜索" else null,
                                ),
                                onRetry = onSearchClick,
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
                                onImageClick = handleImageClick,
                                onArticleClick = articleClick,
                                onLinkClick = linkClick,
                                initialFocusRequester = initialFocusRequester,
                            )
                        }
                    }
                }
            }
            BilumeSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = horizontalPadding, vertical = BilumeSpacing.CompactGap),
            )
        }
    }
    val imageUrl = viewerImage
    if (imageUrl != null) {
        DynamicImageViewer(
            url = imageUrl,
            onDismiss = dismissViewer,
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
    onCommentClick: (CommentTarget) -> Unit,
    onLikeClick: (DynamicItem) -> Unit,
    onForwardClick: (DynamicItem) -> Unit,
    onFollowClick: (DynamicItem) -> Unit,
    onImageClick: (String) -> Unit,
    initialFocusRequester: FocusRequester,
    onArticleClick: (String) -> Unit = {},
    onLinkClick: (String) -> Unit = {},
) {
    val listState = rememberLazyListState()
    val itemKeys = remember(state.items) { dynamicItemKeys(state.items.map { it.item }) }
    val refreshError = state.refreshError
    val headerCount = if (refreshError != null && state.items.isNotEmpty()) 1 else 0
    val latestHeaderCount by rememberUpdatedState(headerCount)
    val latestItemCount by rememberUpdatedState(state.items.size)
    LaunchedEffect(listState) {
        snapshotFlow {
            val visible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            dynamicItemIndexForVisiblePosition(
                visibleIndex = visible,
                itemCount = latestItemCount,
                headerCount = latestHeaderCount,
            )
        }
            .distinctUntilChanged()
            .collect { index ->
                if (index >= 0) onVisibleIndexChanged(index)
            }
    }

    val density = LocalDensity.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val topCoverWidth = dynamicContentWidth()
    val nestedCoverWidth = dynamicContentWidth(extraInset = DynamicContentNestedInset)
    val topWidthPx = with(density) { topCoverWidth.roundToPx() }.coerceAtLeast(1)
    val nestedWidthPx = with(density) { nestedCoverWidth.roundToPx() }.coerceAtLeast(1)
    val coverEntries = remember(state.items, topWidthPx, nestedWidthPx) {
        buildList {
            state.items.forEachIndexed { index, card ->
                card.coverSlots().forEach { slot ->
                    coverPrefetchEntry(
                        itemIndex = index,
                        rawUrl = slot.url,
                        targetWidthPx = if (slot.nested) nestedWidthPx else topWidthPx,
                    )?.let(::add)
                }
            }
        }
    }
    val latestCoverEntries by rememberUpdatedState(coverEntries)
    val requestedPrefetchKeys = remember { mutableSetOf<String>() }
    LaunchedEffect(listState, lifecycleOwner) {
        var previousItemCount = -1
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                val visible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                val itemIndex = dynamicItemIndexForVisiblePosition(
                    visibleIndex = visible,
                    itemCount = latestItemCount,
                    headerCount = latestHeaderCount,
                )
                DynamicPrefetchInput(itemIndex, latestItemCount, latestCoverEntries)
            }.collect { input ->
                val previous = if (previousItemCount < 0) input.itemCount else previousItemCount
                if (input.itemCount < previous) requestedPrefetchKeys.clear()
                val plan = planCoverPrefetch(
                    entries = input.entries,
                    itemCount = input.itemCount,
                    lastVisibleIndex = input.lastVisibleIndex,
                    previousItemCount = previous,
                    requestedKeys = requestedPrefetchKeys,
                )
                previousItemCount = input.itemCount
                if (plan.isNotEmpty()) {
                    plan.forEach { requestedPrefetchKeys += it.key }
                    enqueueCoverPrefetch(context, plan)
                }
            }
        }
    }
    PullToRefreshBox(
        isRefreshing = state.refreshing && state.items.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("dynamic-feed"),
            contentPadding = PaddingValues(
                top = BilumeSpacing.CompactGap,
                bottom = BilumeSpacing.SectionGap,
            ),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            if (refreshError != null && state.items.isNotEmpty()) {
                item(key = "refresh-error", contentType = "banner") {
                    BilumeInlineStateMessage(
                        state = refreshError.toBilumeState(),
                        onRetry = onRefresh,
                    )
                }
            }
            itemsIndexed(
                items = state.items,
                key = { index, card -> itemKeys.getOrElse(index) { dynamicItemKey(index, card.item) } },
                contentType = { _, card -> card.item::class.simpleName ?: "dynamic" },
            ) { index, card ->
                val itemKey = itemKeys.getOrElse(index) { dynamicItemKey(index, card.item) }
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
                    onArticleClick = onArticleClick,
                    onLinkClick = onLinkClick,
                    modifier = bilumeAnimateItem().testTag("dynamic-card-$itemKey"),
                    initialFocusRequester = initialFocusRequester.takeIf { index == 0 },
                )
            }
            when {
                state.loadMoreError != null -> item(key = "load-more-error", contentType = "footer") {
                    BilumeInlineStateMessage(
                        state = state.loadMoreError.toBilumeState(),
                        onRetry = onRetryLoadMore,
                    )
                }

                state.loadingMore -> item(key = "load-more-loading", contentType = "footer") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(BilumeSpacing.CardPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        BilumeLoading(
                            modifier = Modifier.semantics { contentDescription = "正在加载更多" },
                        )
                    }
                }

                state.endReached && state.items.isNotEmpty() -> item(key = "end", contentType = "footer") {
                    Text(
                        text = "没有更多动态了",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(BilumeSpacing.CardPadding),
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
    val mappedState = remember(error) { error.toBilumeState() }
    val state = if (loginNeeded && mappedState is BilumeState.Error) {
        mappedState.copy(icon = BilumeIcons.AccountCircle, canRetry = true)
    } else {
        mappedState
    }
    BilumeStateMessage(
        state = state,
        modifier = modifier,
        onRetry = if (loginNeeded) onLoginClick else onRetry,
        retryLabel = if (loginNeeded) "去登录" else "重试",
    )
}

@Composable
private fun DynamicFeedSkeleton(modifier: Modifier = Modifier) {
    val visible = rememberSkeletonVisible(loading = true)
    val semanticsModifier = if (visible) {
        Modifier.semantics { contentDescription = "正在加载动态" }
    } else {
        Modifier
    }
    Column(
        modifier = modifier
            .padding(top = BilumeSpacing.CompactGap)
            .then(semanticsModifier)
            .graphicsLayer { alpha = if (visible) 1f else 0f },
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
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
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BilumeSkeleton(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
            )
            Spacer(Modifier.width(BilumeSpacing.ListItemGap))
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
                        .height(10.dp),
                    shape = MaterialTheme.shapes.small,
                )
            }
        }
        Spacer(Modifier.height(BilumeSpacing.ListItemGap))
        BilumeSkeleton(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp),
            shape = MaterialTheme.shapes.small,
        )
        Spacer(Modifier.height(BilumeSpacing.CompactGap))
        BilumeSkeleton(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .height(14.dp),
            shape = MaterialTheme.shapes.small,
        )
        Spacer(Modifier.height(BilumeSpacing.ListItemGap))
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
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    // Re-key the transition on url so a new image always starts from its own enter animation.
    val visibleState = remember(url) { MutableTransitionState(false) }
    LaunchedEffect(visibleState) {
        visibleState.targetState = true
    }
    val dismiss: () -> Unit = remember(visibleState) {
        { visibleState.targetState = false }
    }
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        LaunchedEffect(visibleState.isIdle, visibleState.currentState) {
            if (visibleState.isIdle && !visibleState.currentState) currentOnDismiss()
        }
        AnimatedVisibility(
            visibleState = visibleState,
            modifier = Modifier.fillMaxSize(),
            enter = if (reduceMotion) {
                fadeIn(BilumeMotion.reducedFade())
            } else {
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                    scaleIn(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>(),
                        initialScale = 0.92f,
                    )
            },
            exit = if (reduceMotion) {
                fadeOut(BilumeMotion.reducedFade())
            } else {
                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec<Float>()) +
                    scaleOut(
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
                        targetScale = 0.92f,
                    )
            },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("dynamic-image-viewer")
                    .background(MaterialTheme.colorScheme.scrim)
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                DynamicRemoteImage(
                    url = url,
                    modifier = Modifier.fillMaxSize(),
                    contentDescription = "动态大图",
                    shape = RectangleShape,
                    contentScale = ContentScale.Fit,
                    onClick = dismiss,
                    onClickLabel = "关闭大图",
                )
                FilledTonalIconButton(
                    onClick = dismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(BilumeSpacing.CompactGap),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    ),
                ) {
                    Icon(
                        imageVector = BilumeIcons.Close,
                        contentDescription = "关闭大图",
                    )
                }
            }
        }
    }
}
