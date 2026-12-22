package app.bilume.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeMotion
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeSurface
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.designsystem.rememberReduceMotion
import app.bilume.core.ui.DurationBadge
import app.bilume.core.ui.SkeletonGrid
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.VideoCard
import app.bilume.core.ui.VideoCardLayout
import app.bilume.core.ui.VideoCover
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.flow.distinctUntilChanged

private val FeedMaxWidth: Dp = 1280.dp
private val ContinueWatchingCardCompactWidth: Dp = 300.dp
private val ContinueWatchingCardRegularWidth: Dp = 340.dp
private val ContinueWatchingThumbnailWidth: Dp = 128.dp
private val ContinueWatchingBadgeInset: Dp = 6.dp
private const val ContinueWatchingCoverAspectRatio: Float = 16f / 10f
private val RefreshBannerMinHeight: Dp = 48.dp
private val HomeTopBarHeight: Dp = 64.dp
private val HomeSearchPillHeight: Dp = 56.dp
private val HomeSearchPillMaxWidth: Dp = 720.dp
private val HomeSearchPillHorizontalPadding: Dp = 24.dp
private val HomeSearchPillIconGap: Dp = 12.dp
private val HomeTopBarEndInset: Dp = 12.dp
private val ContinueWatchingProgressHeight: Dp = 10.dp
private const val SearchPillLabel: String = "搜索视频、UP 主"
private const val ProfileEntryLabel: String = "我的"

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

/** 固定列数：Compact 1、Medium 2、Expanded 3、Large 4、XL 5，不使用自适应列数。 */
internal fun homeFeedColumns(widthClass: BilumeWidthClass): Int = when (widthClass) {
    BilumeWidthClass.Compact -> 1
    BilumeWidthClass.Medium -> 2
    BilumeWidthClass.Expanded -> 3
    BilumeWidthClass.Large -> 4
    BilumeWidthClass.XL -> 5
}

/** “继续观看”卡片宽度：Compact 300dp、宽屏 340dp，且不超过内容区可用宽度。 */
internal fun continueWatchingCardWidth(widthClass: BilumeWidthClass, screenWidthDp: Int): Dp {
    val preferred = if (widthClass == BilumeWidthClass.Compact) {
        ContinueWatchingCardCompactWidth
    } else {
        ContinueWatchingCardRegularWidth
    }
    val available = (screenWidthDp - widthClass.horizontalPadding.value * 2).dp.coerceAtLeast(0.dp)
    return minOf(preferred, available)
}

/** 观看进度裁剪到 0..1；非有限值按 0 处理，避免进度条越界。 */
internal fun continueWatchingProgress(progressFraction: Float): Float =
    if (progressFraction.isFinite()) progressFraction.coerceIn(0f, 1f) else 0f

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
 * 收集 [HomeViewModel.uiState]，把 [HomeViewModel.messages] 作为可重试的 snackbar 展示。
 *
 * @param onVideoClick 点击视频卡片，参数为 bvid。
 * @param onSearch 点击顶部搜索入口。
 * @param onProfile 点击顶部头像入口。
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onVideoClick: (String) -> Unit,
    onSearch: () -> Unit,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.messages.collect { message ->
            val ui = message.error.toUiMessage()
            val result = snackbarHostState.showSnackbar(
                message = "${ui.title}，${ui.description}",
                actionLabel = if (ui.canRetry) "重试" else null,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed && ui.canRetry) {
                viewModel.onRetryRefresh(message.retryTab)
            }
        }
    }
    HomeScreenContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onVideoClick = onVideoClick,
        onSearch = onSearch,
        onProfile = onProfile,
        onTabSelected = viewModel::onTabSelected,
        onRefresh = viewModel::onRefresh,
        onRetryRefresh = viewModel::onRetryRefresh,
        onRetryLoadMore = viewModel::onRetryLoadMore,
        onVisibleItemChanged = viewModel::onVisibleItemChanged,
        modifier = modifier,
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
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
    settingsRepository: SettingsRepository? = null,
    libraryRepository: LibraryRepository? = null,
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
        onProfile = onProfile,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreenContent(
    state: HomeUiState,
    snackbarHostState: SnackbarHostState,
    onVideoClick: (String) -> Unit,
    onSearch: () -> Unit,
    onProfile: () -> Unit,
    onTabSelected: (FeedTab) -> Unit,
    onRefresh: (FeedTab) -> Unit,
    onRetryRefresh: (FeedTab) -> Unit,
    onRetryLoadMore: (FeedTab) -> Unit,
    onVisibleItemChanged: (FeedTab, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val widthClass = currentBilumeWidthClass
    val horizontalPadding = widthClass.horizontalPadding
    val selectedTab = state.selectedTab
    val saveableStateHolder = rememberSaveableStateHolder()
    val reduceMotion = rememberReduceMotion()
    val motionScheme = MaterialTheme.motionScheme

    BilumeSurface(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    HomeTopBar(
                        onSearch = onSearch,
                        onProfile = onProfile,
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
                                fadeIn(tween(BilumeMotion.ReducedMotionFadeMillis)) togetherWith
                                    fadeOut(tween(BilumeMotion.ReducedMotionFadeMillis))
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
                            TabFeed(
                                feed = state.feed(tab),
                                continueWatching = state.continueWatching,
                                onRefresh = { onRefresh(tab) },
                                onRetryRefresh = { onRetryRefresh(tab) },
                                onRetryLoadMore = { onRetryLoadMore(tab) },
                                onVisibleItemChanged = { lastVisibleIndex ->
                                    onVisibleItemChanged(tab, lastVisibleIndex)
                                },
                                onVideoClick = onVideoClick,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
            BilumeSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = horizontalPadding, vertical = 12.dp),
            )
        }
    }
}

/**
 * 紧凑内容优先头部：左侧“我的”头像入口，右侧全宽搜索胶囊，不再显示大标题。
 *
 * 状态栏与横向刘海 insets 由 [TopAppBar] 默认 windowInsets 处理；外层已消费时不会重复留白。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeTopBar(
    onSearch: () -> Unit,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TopAppBar(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = HomeTopBarHeight),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surface,
        ),
        navigationIcon = {
            BilumeIconButton(
                icon = BilumeIcons.AccountCircle,
                contentDescription = ProfileEntryLabel,
                onClick = onProfile,
                tonal = true,
            )
        },
        title = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterStart,
            ) {
                HomeSearchPill(
                    onClick = onSearch,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .widthIn(max = HomeSearchPillMaxWidth)
                        .fillMaxWidth(),
                )
            }
        },
        actions = {
            Spacer(Modifier.width(HomeTopBarEndInset))
        },
    )
}

@Composable
internal fun HomeSearchPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressScale = BilumeMotion.pressScaleLayer(interactionSource = interactionSource)
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(HomeSearchPillHeight)
            .then(pressScale)
            .semantics {
                role = Role.Button
                contentDescription = SearchPillLabel
            },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        interactionSource = interactionSource,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = HomeSearchPillHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HomeSearchPillIconGap),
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
    modifier: Modifier = Modifier,
) {
    val widthClass = currentBilumeWidthClass
    val columns = homeFeedColumns(widthClass)
    val horizontalPadding = widthClass.horizontalPadding
    val reduceMotion = rememberReduceMotion()
    val contentFade: FiniteAnimationSpec<Float> = if (reduceMotion) {
        tween(BilumeMotion.ReducedMotionFadeMillis)
    } else {
        MaterialTheme.motionScheme.defaultEffectsSpec()
    }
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
                            state = fullError.toStatusPageState(),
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
                    state = StatusPageState.Empty(
                        title = "还没有内容",
                        description = "下拉刷新或稍后再试",
                    ),
                    onRetry = null,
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
    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        SkeletonGrid(
            columns = columns,
            rows = if (columns == 1) 6 else 3,
            modifier = Modifier
                .widthIn(max = FeedMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
        )
    }
}

/**
 * 空态与整页错误放进可滚动容器，使 [PullToRefreshBox] 的下拉手势在无列表内容时仍可用。
 */
@Composable
private fun ScrollableStatus(
    state: StatusPageState,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
        item(key = KeyStatus, contentType = ContentTypeStatus) {
            Box(modifier = Modifier.fillParentMaxSize()) {
                StatusPage(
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
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    val compact = columns == 1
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

    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier
                .widthIn(max = FeedMaxWidth)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 12.dp),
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
                        onVideoClick = onVideoClick,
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
                    RefreshErrorBanner(
                        error = inlineError,
                        onRetry = onRetryRefresh,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            itemsIndexed(
                items = feed.items,
                key = { index, card -> card.id.ifBlank { "$KeyVideoPrefix$index" } },
                contentType = { _, _ -> ContentTypeVideo },
            ) { _, card ->
                VideoCard(
                    data = card,
                    onClick = onVideoClick,
                    layout = if (compact) VideoCardLayout.List else VideoCardLayout.Grid,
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
    onVideoClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val widthClass = currentBilumeWidthClass
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val cardWidth = continueWatchingCardWidth(widthClass, screenWidthDp)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HomeSectionTitle(title = "继续观看")
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            items(
                items = items,
                key = { item -> item.bvid },
                contentType = { ContentTypeContinueCard },
            ) { item ->
                ContinueWatchingCard(
                    item = item,
                    onClick = onVideoClick,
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
    onClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BilumeCard(
        onClick = { onClick(item.bvid) },
        modifier = modifier,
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
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
 * 继续观看进度：Expressive 波浪进度，Reduce Motion 时退回静态线性进度。
 *
 * 两种形态共用 10dp 高度容器，切换时卡片不跳位。
 */
@Composable
private fun ContinueWatchingProgress(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = rememberReduceMotion()
    val clamped = continueWatchingProgress(progress)
    Box(
        modifier = modifier.height(ContinueWatchingProgressHeight),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (reduceMotion) {
            LinearProgressIndicator(
                progress = { clamped },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(MaterialTheme.shapes.extraSmall),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        } else {
            LinearWavyProgressIndicator(
                progress = { clamped },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

@Composable
private fun RefreshErrorBanner(
    error: AppError,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val message = error.toUiMessage()
    BilumeCard(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = BilumeSpacing.CardPadding, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RefreshBannerMinHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${message.title}，${message.description}",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (message.canRetry) {
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onRetry) {
                    Text(text = "重试", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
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

        loadMoreError != null -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "加载更多失败",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onRetryLoadMore) {
                Text(text = "重试", style = MaterialTheme.typography.labelLarge)
            }
        }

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

private fun AppError.toStatusPageState(): StatusPageState {
    val message = toUiMessage()
    return if (this == AppError.NetworkUnavailable) {
        StatusPageState.Offline(
            title = message.title,
            description = message.description,
            canRetry = message.canRetry,
        )
    } else {
        StatusPageState.Error(
            title = message.title,
            description = message.description,
            canRetry = message.canRetry,
        )
    }
}
