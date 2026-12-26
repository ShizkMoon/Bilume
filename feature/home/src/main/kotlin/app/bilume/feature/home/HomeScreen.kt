package app.bilume.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import app.bilume.core.designsystem.BilumeInlineStateMessage
import app.bilume.core.designsystem.BilumeLinearProgressIndicator
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.common.AppError
import app.bilume.core.data.feed.FeedRepository
import app.bilume.core.data.feed.FeedTab
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeInlineStateMessage
import app.bilume.core.designsystem.BilumeLinearProgressIndicator
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.BilumeWidthTokens
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.designsystem.currentBilumeContentWidth
import app.bilume.core.designsystem.currentBilumeContentWidthClass
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.designsystem.rememberSkeletonVisible
import app.bilume.core.ui.CoverPrefetchEntry
import app.bilume.core.ui.DurationBadge
import app.bilume.core.ui.VideoCardData
import app.bilume.core.ui.SkeletonGrid
import app.bilume.core.ui.VideoCard
import app.bilume.core.ui.coverPrefetchEntry
import app.bilume.core.ui.enqueueCoverPrefetch
import app.bilume.core.ui.planCoverPrefetch
import app.bilume.core.ui.videoCardBoundsKey
import app.bilume.core.ui.videoCardCoverWidth
import app.bilume.core.ui.VideoCardLayout
import app.bilume.core.ui.VideoCover
import app.bilume.core.ui.toBilumeState
import kotlinx.coroutines.flow.distinctUntilChanged

private val ContinueWatchingCardCompactWidth: Dp = 300.dp
private val ContinueWatchingCardRegularWidth: Dp = 340.dp
private val ContinueWatchingThumbnailWidth: Dp = 128.dp
private val ContinueWatchingBadgeInset: Dp = 6.dp
private const val ContinueWatchingCoverAspectRatio: Float = 16f / 10f
private val HomeSearchPillHeight: Dp = 56.dp
private const val SearchPillLabel: String = "搜索视频、UP 主"
private const val MessagesNoUnreadLabel: String = "消息，无未读消息"
private const val MessagesUnreadOverflowLabel: String = "消息，99+ 条未读"

internal fun unreadBadgeText(unreadMessages: Int): String? = when {
    unreadMessages <= 0 -> null
    unreadMessages > 99 -> "99+"
    else -> unreadMessages.toString()
}

internal fun messageEntryContentDescription(unreadMessages: Int): String = when {
    unreadMessages <= 0 -> MessagesNoUnreadLabel
    unreadMessages > 99 -> MessagesUnreadOverflowLabel
    else -> "消息，$unreadMessages 条未读"
}

private const val KeyContinueWatching = "home:continue-watching"
private const val KeyRefreshError = "home:refresh-error"
private const val KeyFooter = "home:footer"
private const val KeyStatus = "home:status"
private const val KeyVideoPrefix = "home:video:"
private const val ContentTypeVideo = "home:video"
private const val ContentTypeSection = "home:section"
private const val ContentTypeFooter = "home:footer"
private const val ContentTypeStatus = "home:status"
private const val ContentTypeContinueCard = "home:continue-card"

/** 首页 Feed 区当前展示的结构状态，用于在骨架、错误、空态与内容之间淡入淡出。 */
private enum class FeedContentState { Loading, Error, Empty, Content }

/** 首页预取输入：最后可见项、列表项数量与当前封面条目。 */
private data class HomePrefetchInput(
    val lastVisibleIndex: Int,
    val itemCount: Int,
    val entries: List<CoverPrefetchEntry>,
)

/** 固定列数：Compact 1、Medium 2、Expanded 3、Large 4、XL 5，不使用自适应列数。 */
internal fun homeFeedColumns(widthClass: BilumeWidthClass): Int = when (widthClass) {
    BilumeWidthClass.Compact -> 1
    BilumeWidthClass.Medium -> 2
    BilumeWidthClass.Expanded -> 3
    BilumeWidthClass.Large -> 4
    BilumeWidthClass.XL -> 5
}

/** “继续观看”卡片宽度：Compact 300dp、宽屏 340dp，且不超过内容区可用宽度。 */
internal fun continueWatchingCardWidth(widthClass: BilumeWidthClass, contentWidth: Dp): Dp {
    val preferred = if (widthClass == BilumeWidthClass.Compact) {
        ContinueWatchingCardCompactWidth
    } else {
        ContinueWatchingCardRegularWidth
    }
    val available = (contentWidth - widthClass.horizontalPadding * 2).coerceAtLeast(0.dp)
    return minOf(preferred, available)
}

/** 观看进度裁剪到 0..1；非有限值按 0 处理，避免进度条越界。 */
internal fun continueWatchingProgress(progressFraction: Float): Float =
    if (progressFraction.isFinite()) progressFraction.coerceIn(0f, 1f) else 0f

/**
 * 首页 Feed 卡片的稳定 Lazy key。
 *
 * 优先使用非空视频 id；空 id 时用封面与标题的内容键，避免多个空 id 共享同一个 key；
 * 只有内容和 id 都为空时才退回下标。
 */
internal fun homeVideoFeedKey(card: VideoCardData, index: Int): String {
    val id = card.id.trim()
    if (id.isNotEmpty()) return "$KeyVideoPrefix$id"
    val contentKey = listOf(card.coverUrl.trim(), card.title.trim())
        .filter { it.isNotEmpty() }
        .joinToString("|")
    return if (contentKey.isNotEmpty()) {
        "$KeyVideoPrefix$contentKey"
    } else {
        "$KeyVideoPrefix#$index"
    }
}

/** 卡片共享边界 key；id 为空时返回 null，禁用该卡片的共享动画。 */
internal fun homeVideoBoundsKey(card: VideoCardData): Any? =
    card.id.trim().takeIf { it.isNotEmpty() }?.let(::videoCardBoundsKey)

/** 继续观看卡片 key：bvid:cid 组合，稳定区分同一视频的不同分 P。 */
internal fun continueWatchingItemKey(item: ContinueWatchingItem): String = "${item.bvid}:${item.cid}"

/** 时长毫秒转秒；非正数返回 0，角标不显示。 */
internal fun continueWatchingDurationSec(durationMs: Long): Long =
    if (durationMs > 0L) durationMs / 1000L else 0L

/** Feed Tab 的展示文案。 */
internal fun FeedTab.label(): String = when (this) {
    FeedTab.Recommend -> "推荐"
    FeedTab.Popular -> "热门"
}

/**
 * 首页公开入口（注入 [HomeViewModel]）。
 *
 * 收集 [HomeViewModel.uiState]；错误只由整页状态或行内状态渲染，不再经 snackbar 重复。
 *
 * @param onVideoClick 点击视频卡片，参数为 bvid。
 * @param onSearch 点击顶部搜索入口。
 * @param onMessages 点击顶部消息入口。
 * @param unreadMessages 消息未读数，用于顶栏入口的角标与无障碍描述。
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onVideoClick: (String) -> Unit,
    onSearch: () -> Unit,
    onMessages: () -> Unit,
    modifier: Modifier = Modifier,
    unreadMessages: Int = 0,
    onContinueWatchingClick: (String, Long?, Int) -> Unit = { bvid, _, _ -> onVideoClick(bvid) },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val onTabSelected = remember(viewModel) { viewModel::onTabSelected }
    val onRefresh = remember(viewModel) { viewModel::onRefresh }
    val onRetryRefresh = remember(viewModel) { viewModel::onRetryRefresh }
    val onRetryLoadMore = remember(viewModel) { viewModel::onRetryLoadMore }
    val onVisibleItemChanged = remember(viewModel) { viewModel::onVisibleItemChanged }
    HomeScreenContent(
        state = state,
        onVideoClick = onVideoClick,
        onContinueWatchingClick = onContinueWatchingClick,
        onSearch = onSearch,
        onMessages = onMessages,
        onTabSelected = onTabSelected,
        onRefresh = onRefresh,
        onRetryRefresh = onRetryRefresh,
        onRetryLoadMore = onRetryLoadMore,
        onVisibleItemChanged = onVisibleItemChanged,
        modifier = modifier,
        unreadMessages = unreadMessages,
    )
}

/**
 * 首页公开入口（由仓库构造 [HomeViewModel]）。
 *
 * [settingsRepository] 提供 Tab 顺序，[libraryRepository] 提供“继续观看”历史；都可为空。
 */
@Composable
fun HomeScreen(
    feedRepository: FeedRepository,
    onVideoClick: (String) -> Unit,
    onSearch: () -> Unit,
    onMessages: () -> Unit,
    modifier: Modifier = Modifier,
    unreadMessages: Int = 0,
    settingsRepository: SettingsRepository? = null,
    libraryRepository: LibraryRepository? = null,
    onContinueWatchingClick: (String, Long?, Int) -> Unit = { bvid, _, _ -> onVideoClick(bvid) },
) {
    val viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            feedRepository = feedRepository,
            settingsRepository = settingsRepository,
            libraryRepository = libraryRepository,
        ),
    )
    HomeScreen(
        viewModel = viewModel,
        onVideoClick = onVideoClick,
        onSearch = onSearch,
        onMessages = onMessages,
        modifier = modifier,
        unreadMessages = unreadMessages,
        onContinueWatchingClick = onContinueWatchingClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreenContent(
    state: HomeUiState,
    onVideoClick: (String) -> Unit,
    onSearch: () -> Unit,
    onMessages: () -> Unit,
    onTabSelected: (FeedTab) -> Unit,
    onRefresh: (FeedTab) -> Unit,
    onRetryRefresh: (FeedTab) -> Unit,
    onRetryLoadMore: (FeedTab) -> Unit,
    onVisibleItemChanged: (FeedTab, Int) -> Unit,
    modifier: Modifier = Modifier,
    unreadMessages: Int = 0,
    onContinueWatchingClick: (String, Long?, Int) -> Unit = { bvid, _, _ -> onVideoClick(bvid) },
) {
    val selectedTab = state.selectedTab
    val saveableStateHolder = rememberSaveableStateHolder()
    val reduceMotion = rememberReduceMotion()
    val motionScheme = MaterialTheme.motionScheme

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            HomeTopBar(
                onSearch = onSearch,
                onMessages = onMessages,
                unreadMessages = unreadMessages,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            HomeTabRow(
                tabs = state.tabs,
                selectedTab = selectedTab,
                onTabSelected = onTabSelected,
            )
            AnimatedContent(
                targetState = selectedTab,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    if (reduceMotion) {
                        fadeIn(BilumeMotion.reducedFade()) togetherWith
                            fadeOut(BilumeMotion.reducedFade())
                    } else {
                        val forward = targetState.ordinal >= initialState.ordinal
                        val enter = slideInHorizontally(motionScheme.defaultSpatialSpec()) { width ->
                            if (forward) width / 4 else -width / 4
                        } + fadeIn(motionScheme.fastEffectsSpec())
                        val exit = slideOutHorizontally(motionScheme.defaultSpatialSpec()) { width ->
                            if (forward) -width / 4 else width / 4
                        } + fadeOut(motionScheme.fastEffectsSpec())
                        (enter togetherWith exit) using SizeTransform(clip = false)
                    }
                },
                contentKey = { it },
                label = "HomeTabContent",
            ) { tab ->
                saveableStateHolder.SaveableStateProvider(tab.key) {
                    val refresh = remember(tab, onRefresh) { { onRefresh(tab) } }
                    val retryRefresh = remember(tab, onRetryRefresh) { { onRetryRefresh(tab) } }
                    val retryLoadMore = remember(tab, onRetryLoadMore) { { onRetryLoadMore(tab) } }
                    val visibleItemChanged = remember(tab, onVisibleItemChanged) {
                        { lastVisibleIndex: Int -> onVisibleItemChanged(tab, lastVisibleIndex) }
                    }
                    TabFeed(
                        feed = state.feed(tab),
                        continueWatching = state.continueWatching,
                        onRefresh = refresh,
                        onRetryRefresh = retryRefresh,
                        onRetryLoadMore = retryLoadMore,
                        onVisibleItemChanged = visibleItemChanged,
                        onVideoClick = onVideoClick,
                        onContinueWatchingClick = onContinueWatchingClick,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

/**
 * 根页面紧凑顶栏：Material 3 小型 [TopAppBar]，左侧搜索胶囊、右侧消息入口。
 *
 * 搜索胶囊从标题槽起始端铺开，宽度不足 [BilumeWidthTokens.SearchFieldMax] 时占满可用空间；
 * 状态栏与横向刘海 insets 由顶栏默认 windowInsets 处理，颜色全部取自 MaterialTheme.colorScheme。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeTopBar(
    onSearch: () -> Unit,
    onMessages: () -> Unit,
    unreadMessages: Int = 0,
    modifier: Modifier = Modifier,
) {
    TopAppBar(
        modifier = modifier.fillMaxWidth(),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        title = {
            HomeSearchPill(
                onClick = onSearch,
                modifier = Modifier
                    .widthIn(max = BilumeWidthTokens.SearchFieldMax)
                    .fillMaxWidth(),
            )
        },
        actions = {
            HomeMessageAction(
                unreadMessages = unreadMessages,
                onMessages = onMessages,
            )
        },
    )
}

@Composable
private fun HomeMessageAction(
    unreadMessages: Int,
    onMessages: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val badgeText = unreadBadgeText(unreadMessages)
    BadgedBox(
        modifier = modifier,
        badge = {
            if (badgeText != null) {
                Badge {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        },
    ) {
        BilumeIconButton(
            icon = BilumeIcons.Chat,
            contentDescription = messageEntryContentDescription(unreadMessages),
            onClick = onMessages,
        )
    }
}

@Composable
internal fun HomeSearchPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressScale = BilumeMotion.pressScaleLayer(interactionSource = interactionSource)
    val focusRequester = remember { FocusRequester() }
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(HomeSearchPillHeight)
            .bilumeInitialFocus(focusRequester)
            .then(pressScale)
            .bilumeFocusBorder(CircleShape),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = BilumeSpacing.RegularHorizontal),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            BilumeIcon(
                icon = BilumeIcons.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = SearchPillLabel,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTabRow(
    tabs: List<FeedTab>,
    selectedTab: FeedTab,
    onTabSelected: (FeedTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)
    PrimaryTabRow(
        selectedTabIndex = selectedIndex,
        modifier = modifier.fillMaxWidth(),
    ) {
        tabs.forEach { tab ->
            val selected = tab == selectedTab
            Tab(
                selected = selected,
                onClick = { onTabSelected(tab) },
                modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = {
                    Text(
                        text = tab.label(),
                        style = if (selected) {
                            MaterialTheme.typography.titleSmallEmphasized
                        } else {
                            MaterialTheme.typography.titleSmall
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabFeed(
    feed: HomeFeedState,
    continueWatching: List<ContinueWatchingItem>,
    onRefresh: () -> Unit,
    onRetryRefresh: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onVisibleItemChanged: (Int) -> Unit,
    onVideoClick: (String) -> Unit,
    onContinueWatchingClick: (String, Long?, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val widthClass = currentBilumeContentWidthClass
    val columns = homeFeedColumns(widthClass)
    val horizontalPadding = widthClass.horizontalPadding
    val reduceMotion = rememberReduceMotion()
    val contentFade = BilumeMotion.effectsDefault<Float>()
    val contentState = when {
        feed.loading -> FeedContentState.Loading
        feed.fullError != null -> FeedContentState.Error
        feed.isEmpty -> FeedContentState.Empty
        else -> FeedContentState.Content
    }
    PullToRefreshBox(
        isRefreshing = feed.refreshing,
        onRefresh = onRefresh,
        modifier = modifier,
    ) {
        Crossfade(
            targetState = contentState,
            modifier = Modifier.fillMaxSize(),
            animationSpec = contentFade,
            label = "HomeFeedContent",
        ) { target ->
            when (target) {
                FeedContentState.Loading -> FeedSkeleton(
                    columns = columns,
                    horizontalPadding = horizontalPadding,
                    modifier = Modifier.fillMaxSize(),
                )

                FeedContentState.Error -> {
                    val fullError = feed.fullError
                    if (fullError != null) {
                        ScrollableStatus(
                            state = fullError.toBilumeState(),
                            onRetry = onRetryRefresh,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        FeedSkeleton(
                            columns = columns,
                            horizontalPadding = horizontalPadding,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                FeedContentState.Empty -> ScrollableStatus(
                    state = BilumeState.Empty(
                        title = "还没有内容",
                        description = "重新加载看看，或稍后再试",
                        actionLabel = "重新加载",
                    ),
                    onRetry = onRetryRefresh,
                    modifier = Modifier.fillMaxSize(),
                )

                FeedContentState.Content -> FeedGrid(
                    feed = feed,
                    columns = columns,
                    horizontalPadding = horizontalPadding,
                    continueWatching = continueWatching,
                    onRetryRefresh = onRetryRefresh,
                    onRetryLoadMore = onRetryLoadMore,
                    onVisibleItemChanged = onVisibleItemChanged,
                    onVideoClick = onVideoClick,
                    onContinueWatchingClick = onContinueWatchingClick,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun FeedSkeleton(
    columns: Int,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val visible = rememberSkeletonVisible(loading = true)
    val semanticsModifier = if (visible) {
        Modifier.semantics { contentDescription = "正在加载首页内容" }
    } else {
        Modifier
    }
    Box(
        modifier = modifier.then(semanticsModifier),
        contentAlignment = Alignment.TopCenter,
    ) {
        SkeletonGrid(
            columns = columns,
            rows = if (columns == 1) 6 else 3,
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.Browse)
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = BilumeSpacing.ListItemGap),
        )
    }
}

/**
 * 空态与整页错误放进可滚动容器，使 [PullToRefreshBox] 的下拉手势在无列表内容时仍可用。
 */
@Composable
private fun ScrollableStatus(
    state: BilumeState,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
        item(key = KeyStatus, contentType = ContentTypeStatus) {
            Box(modifier = Modifier.fillParentMaxSize()) {
                BilumeStateMessage(
                    state = state,
                    onRetry = onRetry,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun FeedGrid(
    feed: HomeFeedState,
    columns: Int,
    horizontalPadding: Dp,
    continueWatching: List<ContinueWatchingItem>,
    onRetryRefresh: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onVisibleItemChanged: (Int) -> Unit,
    onVideoClick: (String) -> Unit,
    onContinueWatchingClick: (String, Long?, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    val compact = columns == 1
    val cardLayout = if (compact) VideoCardLayout.List else VideoCardLayout.Grid
    val inlineError = feed.inlineError
    val loadMoreError = feed.loadMoreError
    val showContinueWatching = continueWatching.isNotEmpty()
    val leadingCount = (if (showContinueWatching) 1 else 0) + (if (inlineError != null) 1 else 0)
    val videoCount = feed.items.size
    val showFooter = feed.loadingMore || loadMoreError != null || (feed.end && videoCount > 0)
    val latestLeadingCount by rememberUpdatedState(leadingCount)
    val latestVideoCount by rememberUpdatedState(videoCount)

    LaunchedEffect(gridState) {
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            if (visible < latestLeadingCount || latestVideoCount == 0) {
                -1
            } else {
                (visible - latestLeadingCount).coerceAtMost(latestVideoCount - 1)
            }
        }
            .distinctUntilChanged()
            .collect { index -> if (index >= 0) onVisibleItemChanged(index) }
    }

    val density = LocalDensity.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coverTargetWidthPx = with(density) {
        videoCardCoverWidth(cardLayout).roundToPx()
    }.coerceAtLeast(1)
    val coverEntries = remember(feed.items, coverTargetWidthPx) {
        feed.items.mapIndexedNotNull { index, card ->
            coverPrefetchEntry(index, card.coverUrl, coverTargetWidthPx)
        }
    }
    val latestCoverEntries by rememberUpdatedState(coverEntries)
    val latestFeedItemCount by rememberUpdatedState(feed.items.size)
    val requestedPrefetchKeys = remember { mutableSetOf<String>() }

    LaunchedEffect(gridState, lifecycleOwner) {
        var previousItemCount = -1
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                val visible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                val leading = latestLeadingCount
                val count = latestFeedItemCount
                val index = if (visible < leading || count == 0) {
                    -1
                } else {
                    (visible - leading).coerceAtMost(count - 1)
                }
                HomePrefetchInput(index, count, latestCoverEntries)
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

    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier
                .widthIn(max = BilumeWidthTokens.Browse)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = BilumeSpacing.ListItemGap),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            if (showContinueWatching) {
                item(
                    key = KeyContinueWatching,
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = ContentTypeSection,
                ) {
                    ContinueWatchingSection(
                        items = continueWatching,
                        onContinueWatchingClick = onContinueWatchingClick,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (inlineError != null) {
                item(
                    key = KeyRefreshError,
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = ContentTypeSection,
                ) {
                    BilumeInlineStateMessage(
                        state = inlineError.toBilumeState(),
                        onRetry = onRetryRefresh,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            itemsIndexed(
                items = feed.items,
                key = { index, card -> homeVideoFeedKey(card, index) },
                contentType = { _, _ -> ContentTypeVideo },
            ) { _, card ->
                val boundsKey = homeVideoBoundsKey(card)
                VideoCard(
                    data = card,
                    onClick = onVideoClick,
                    layout = cardLayout,
                    sharedBoundsKey = boundsKey,
                )
            }
            if (showFooter) {
                item(
                    key = KeyFooter,
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = ContentTypeFooter,
                ) {
                    FeedFooter(
                        loadingMore = feed.loadingMore,
                        loadMoreError = loadMoreError,
                        end = feed.end && videoCount > 0,
                        onRetryLoadMore = onRetryLoadMore,
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingSection(
    items: List<ContinueWatchingItem>,
    onContinueWatchingClick: (String, Long?, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val widthClass = currentBilumeContentWidthClass
    val cardWidth = continueWatchingCardWidth(widthClass, currentBilumeContentWidth)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
        HomeSectionTitle(title = "继续观看")
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            items(
                items = items,
                key = { item -> continueWatchingItemKey(item) },
                contentType = { ContentTypeContinueCard },
            ) { item ->
                ContinueWatchingCard(
                    item = item,
                    onClick = onContinueWatchingClick,
                    modifier = Modifier.width(cardWidth),
                )
            }
        }
    }
}

@Composable
private fun HomeSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        modifier = modifier,
        style = MaterialTheme.typography.titleMediumEmphasized,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun ContinueWatchingCard(
    item: ContinueWatchingItem,
    onClick: (String, Long?, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val handleClick: () -> Unit = remember(item.bvid, item.cid, onClick) {
        { onClick(item.bvid, item.cid.takeIf { it > 0L }, 1) }
    }
    BilumeCard(
        onClick = handleClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        contentPadding = PaddingValues(BilumeSpacing.CardPadding),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(ContinueWatchingThumbnailWidth)
                    .aspectRatio(ContinueWatchingCoverAspectRatio),
            ) {
                VideoCover(
                    url = item.coverUrl,
                    modifier = Modifier.matchParentSize(),
                    shape = MaterialTheme.shapes.medium,
                )
                DurationBadge(
                    seconds = continueWatchingDurationSec(item.durationMs),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(ContinueWatchingBadgeInset),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(BilumeSpacing.FineGap),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.upName.ifBlank { "继续观看" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ContinueWatchingProgress(
                    progress = item.progressFraction,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * 继续观看进度使用 4dp 直线进度条；波浪进度只保留在媒体表现场景。
 */
@Composable
private fun ContinueWatchingProgress(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    BilumeLinearProgressIndicator(
        progress = { continueWatchingProgress(progress) },
        modifier = modifier
            .fillMaxWidth()
            .height(BilumeSpacing.FineGap)
            .clip(MaterialTheme.shapes.extraSmall),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.secondaryContainer,
    )
}

@Composable
private fun FeedFooter(
    loadingMore: Boolean,
    loadMoreError: AppError?,
    end: Boolean,
    onRetryLoadMore: () -> Unit,
) {
    when {
        loadingMore -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            contentAlignment = Alignment.Center,
        ) {
            BilumeLoading(
                modifier = Modifier.semantics { contentDescription = "正在加载更多" },
            )
        }

        loadMoreError != null -> BilumeInlineStateMessage(
            state = loadMoreError.toBilumeState(),
            onRetry = onRetryLoadMore,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = BilumeSpacing.FineGap),
        )

        end -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "没有更多了",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
