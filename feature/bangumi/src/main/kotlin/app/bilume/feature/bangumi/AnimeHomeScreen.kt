package app.bilume.feature.bangumi

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.FollowedAnime
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeInlineStateMessage
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.bilumeFocusBorder
import app.bilume.core.designsystem.currentBilumeContentWidthClass
import app.bilume.core.designsystem.rememberSkeletonVisible
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.UnifiedAnimeCard
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

private val AnimeContentMaxWidth = 1280.dp
internal const val AnimeGridCoverAspectRatio = 16f / 10f

internal fun distinctUnifiedCardsByKey(cards: List<UnifiedAnimeCard>): List<UnifiedAnimeCard> =
    cards.distinctBy { it.key }

/** 按内容宽度档返回番剧网格的固定列数：Compact 1、Medium 2、Expanded 及以上 3。 */
internal fun animeGridColumns(widthClass: BilumeWidthClass): Int = when (widthClass) {
    BilumeWidthClass.Compact -> 1
    BilumeWidthClass.Medium -> 2
    BilumeWidthClass.Expanded, BilumeWidthClass.Large, BilumeWidthClass.XL -> 3
}

/** 按内容宽度（dp）返回番剧网格的固定列数。 */
internal fun animeGridColumnsForWidth(contentWidthDp: Int): Int =
    animeGridColumns(BilumeWidthClass.fromWidthDp(contentWidthDp))

private val AnimeListCoverWidth = 56.dp
private val AnimeListCoverHeight = 78.dp

/**
 * 统一番剧首页：实现搜索、跨来源发现、追番与放送时间表。
 *
 * 状态由 [AnimeHomeViewModel] 持有；本页只渲染与转发事件。
 *
 * @param repository 番剧仓库。
 * @param onOpenDetail 点击番剧条目时回调，携带聚合后的来源 ID。
 * @param onOpenRules 打开播放源规则页。
 * @param onOpenSources 打开番剧源与弹幕配置页；默认与 [onOpenRules] 相同。
 * @param modifier 页面布局修饰符。
 * @param viewModel 首页状态持有者；默认按仓库创建。
 */
@Composable
fun AnimeHomeScreen(
    repository: AnimeRepository,
    onOpenDetail: (UnifiedAnimeCard) -> Unit,
    onOpenRules: () -> Unit,
    onOpenSources: () -> Unit = onOpenRules,
    modifier: Modifier = Modifier,
    viewModel: AnimeHomeViewModel = viewModel(factory = AnimeHomeViewModel.factory(repository)),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AnimeHomeContent(
        state = state,
        onQueryChange = viewModel::onQueryChange,
        onClearQuery = viewModel::clearQuery,
        onSubmitSearch = viewModel::submitSearch,
        onRetrySearch = viewModel::retrySearch,
        onSelectTab = viewModel::selectTab,
        onSelectWeekday = viewModel::selectWeekday,
        onRetryCalendar = viewModel::retryCalendar,
        onRetryCatalog = viewModel::retryCatalog,
        onLoadMoreCatalog = viewModel::loadMoreCatalog,
        onOpenDetail = onOpenDetail,
        onOpenRules = onOpenRules,
        onOpenSources = onOpenSources,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnimeHomeContent(
    state: AnimeHomeUiState,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmitSearch: () -> Unit,
    onRetrySearch: () -> Unit,
    onSelectTab: (AnimeHomeTab) -> Unit,
    onSelectWeekday: (Int) -> Unit,
    onRetryCalendar: () -> Unit,
    onRetryCatalog: () -> Unit,
    onLoadMoreCatalog: () -> Unit,
    onOpenDetail: (UnifiedAnimeCard) -> Unit,
    onOpenRules: () -> Unit,
    onOpenSources: () -> Unit = onOpenRules,
    modifier: Modifier = Modifier,
) {
    val widthClass = currentBilumeContentWidthClass
    val horizontalPadding = widthClass.horizontalPadding
    val gridColumns = animeGridColumns(widthClass)
    val searching = state.query.isNotBlank() && state.searchPhase != AnimeSearchPhase.Idle
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("番剧") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                actions = {
                    IconButton(onClick = onOpenSources) {
                        Icon(
                            imageVector = BilumeIcons.Tune,
                            contentDescription = "番剧源与弹幕",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = AnimeContentMaxWidth)
                    .fillMaxWidth()
                    .fillMaxHeight(),
            ) {
                AnimeSearchField(
                    query = state.query,
                    horizontalPadding = horizontalPadding,
                    onQueryChange = onQueryChange,
                    onClearQuery = onClearQuery,
                    onSubmitSearch = onSubmitSearch,
                )
                if (searching) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        SearchContent(
                            phase = state.searchPhase,
                            horizontalPadding = horizontalPadding,
                            columns = gridColumns,
                            onOpenDetail = onOpenDetail,
                            onRetrySearch = onRetrySearch,
                            onClearQuery = onClearQuery,
                        )
                    }
                } else {
                    AnimeHomeTabRow(
                        selectedTab = state.selectedTab,
                        onSelectTab = onSelectTab,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        when (state.selectedTab) {
                            AnimeHomeTab.DISCOVER -> DiscoverTab(
                                phase = state.catalogPhase,
                                horizontalPadding = horizontalPadding,
                                columns = gridColumns,
                                onOpenDetail = onOpenDetail,
                                onRetryCatalog = onRetryCatalog,
                                onLoadMoreCatalog = onLoadMoreCatalog,
                            )

                            AnimeHomeTab.FOLLOW -> FollowTab(
                                followed = state.followed,
                                horizontalPadding = horizontalPadding,
                                columns = gridColumns,
                                onOpenDetail = onOpenDetail,
                                onDiscover = { onSelectTab(AnimeHomeTab.DISCOVER) },
                            )

                            AnimeHomeTab.SCHEDULE -> ScheduleTab(
                                calendarPhase = state.calendarPhase,
                                horizontalPadding = horizontalPadding,
                                onSelectWeekday = onSelectWeekday,
                                onRetryCalendar = onRetryCalendar,
                                onOpenDetail = onOpenDetail,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeSearchField(
    query: String,
    horizontalPadding: Dp,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmitSearch: () -> Unit,
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 8.dp),
        placeholder = {
            Text(
                text = "搜索番剧、动画",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        leadingIcon = {
            BilumeIcon(
                icon = BilumeIcons.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = onClearQuery) {
                    Icon(
                        imageVector = BilumeIcons.Close,
                        contentDescription = "清空搜索",
                    )
                }
            }
        } else {
            null
        },
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            cursorColor = MaterialTheme.colorScheme.primary,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmitSearch() }),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnimeHomeTabRow(
    selectedTab: AnimeHomeTab,
    onSelectTab: (AnimeHomeTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = AnimeHomeTab.entries
    val labels = mapOf(
        AnimeHomeTab.DISCOVER to "发现",
        AnimeHomeTab.FOLLOW to "追番",
        AnimeHomeTab.SCHEDULE to "时间表",
    )
    PrimaryTabRow(
        selectedTabIndex = tabs.indexOf(selectedTab).coerceAtLeast(0),
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        tabs.forEach { tab ->
            Tab(
                selected = tab == selectedTab,
                onClick = { onSelectTab(tab) },
                text = { Text(labels[tab].orEmpty()) },
            )
        }
    }
}

@Composable
private fun DiscoverTab(
    phase: AnimeCatalogPhase,
    horizontalPadding: Dp,
    columns: Int,
    onOpenDetail: (UnifiedAnimeCard) -> Unit,
    onRetryCatalog: () -> Unit,
    onLoadMoreCatalog: () -> Unit,
) {
    when (phase) {
        AnimeCatalogPhase.Loading -> CatalogSkeletonGrid(
            horizontalPadding = horizontalPadding,
            columns = columns,
        )

        is AnimeCatalogPhase.Error -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            BilumeInlineStateMessage(
                state = BilumeState.Error(
                    title = "番剧目录加载失败",
                    description = phase.message,
                    canRetry = true,
                ),
                onRetry = onRetryCatalog,
            )
        }

        is AnimeCatalogPhase.Empty -> Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            phase.partialError?.let { message ->
                PartialFailureBanner(
                    message = message,
                    onRetry = onRetryCatalog,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            BilumeInlineStateMessage(
                state = BilumeState.Empty(
                    title = "暂无番剧",
                    description = "当前没有可展示的番剧条目",
                    actionLabel = "重新加载",
                ),
                onRetry = onRetryCatalog,
            )
        }

        is AnimeCatalogPhase.Success -> UnifiedCatalogGrid(
            items = phase.items,
            horizontalPadding = horizontalPadding,
            columns = columns,
            partialError = phase.partialError,
            hasMore = phase.hasMore,
            loadingMore = phase.loadingMore,
            loadMoreError = phase.loadMoreError,
            onOpenDetail = onOpenDetail,
            onRetryCatalog = onRetryCatalog,
            onLoadMore = onLoadMoreCatalog,
        )
    }
}

@Composable
private fun SearchContent(
    phase: AnimeSearchPhase,
    horizontalPadding: Dp,
    columns: Int,
    onOpenDetail: (UnifiedAnimeCard) -> Unit,
    onRetrySearch: () -> Unit,
    onClearQuery: () -> Unit,
) {
    when (phase) {
        AnimeSearchPhase.Idle, AnimeSearchPhase.Loading -> CatalogSkeletonGrid(
            horizontalPadding = horizontalPadding,
            columns = columns,
        )

        is AnimeSearchPhase.Error -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            BilumeInlineStateMessage(
                state = BilumeState.Error(
                    title = "番剧搜索失败",
                    description = phase.message,
                    canRetry = true,
                ),
                onRetry = onRetrySearch,
            )
        }

        is AnimeSearchPhase.Empty -> Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            phase.partialError?.let { message ->
                PartialFailureBanner(
                    message = message,
                    onRetry = onRetrySearch,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            BilumeInlineStateMessage(
                state = BilumeState.Empty(
                    title = "没有找到相关番剧",
                    description = "换个关键词试试",
                    actionLabel = "清空搜索",
                ),
                onRetry = onClearQuery,
            )
        }

        is AnimeSearchPhase.Results -> UnifiedCatalogGrid(
            items = phase.items,
            horizontalPadding = horizontalPadding,
            columns = columns,
            partialError = phase.partialError,
            hasMore = false,
            loadingMore = false,
            loadMoreError = null,
            onOpenDetail = onOpenDetail,
            onRetryCatalog = onRetrySearch,
            onLoadMore = {},
        )
    }
}

@Composable
private fun UnifiedCatalogGrid(
    items: List<UnifiedAnimeCard>,
    horizontalPadding: Dp,
    columns: Int,
    partialError: String?,
    hasMore: Boolean,
    loadingMore: Boolean,
    loadMoreError: String?,
    onOpenDetail: (UnifiedAnimeCard) -> Unit,
    onRetryCatalog: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val gridState = rememberLazyGridState()
    val uniqueItems = remember(items) { distinctUnifiedCardsByKey(items) }
    if (hasMore && !loadingMore && loadMoreError == null) {
        LaunchedEffect(gridState, uniqueItems.size, hasMore, loadingMore, loadMoreError) {
            snapshotFlow {
                val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                val total = gridState.layoutInfo.totalItemsCount
                total > 0 && lastVisible >= total - 4
            }
                .distinctUntilChanged()
                .filter { it }
                .collect { onLoadMore() }
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        state = gridState,
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 8.dp,
            bottom = 32.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (partialError != null) {
            item(key = "catalog-partial", span = { GridItemSpan(maxLineSpan) }) {
                PartialFailureBanner(
                    message = partialError,
                    onRetry = onRetryCatalog,
                )
            }
        }
        gridItems(uniqueItems, key = { card -> card.key }) { card ->
            AnimeGridCard(
                card = card,
                onClick = { onOpenDetail(card) },
            )
        }
        if (loadingMore || loadMoreError != null) {
            item(key = "catalog-footer", span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loadingMore) {
                        BilumeLoading(contentDescription = "正在加载更多番剧")
                    } else {
                        BilumeInlineStateMessage(
                            state = BilumeState.Error(
                                title = "加载更多失败",
                                description = loadMoreError ?: "请稍后重试",
                                canRetry = true,
                            ),
                            onRetry = onLoadMore,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PartialFailureBanner(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) {
                Text("重试")
            }
        }
    }
}

@Composable
private fun AnimeGridCard(
    card: UnifiedAnimeCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subject = card.subject
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .bilumeFocusBorder(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.padding(bottom = 4.dp)) {
            AnimeCover(
                url = subject.coverUrl,
                contentDescription = "${subject.displayTitle()}封面",
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(AnimeGridCoverAspectRatio),
                shape = MaterialTheme.shapes.extraLarge,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = subject.displayTitle(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            val meta = listOfNotNull(
                formatAnimeRating(subject.rating)?.let { "$it 分" },
                subject.totalEpisodes?.takeIf { it > 0 }?.let { "全 $it 话" },
                card.year?.let { "$it" },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun CatalogSkeletonGrid(
    horizontalPadding: Dp,
    columns: Int,
    modifier: Modifier = Modifier,
) {
    val skeletonVisible = rememberSkeletonVisible(loading = true)
    Box(
        modifier = modifier
            .fillMaxSize()
            .clearAndSetSemantics { contentDescription = "正在加载番剧" },
    ) {
        if (skeletonVisible) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = false,
                contentPadding = PaddingValues(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = 8.dp,
                    bottom = 32.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(count = 12) { index ->
                    Column {
                        BilumeSkeleton(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(AnimeGridCoverAspectRatio),
                            shape = MaterialTheme.shapes.extraLarge,
                            showAfterMillis = 0L,
                        )
                        Spacer(Modifier.height(8.dp))
                        BilumeSkeleton(
                            modifier = Modifier
                                .fillMaxWidth(if (index % 2 == 0) 0.9f else 0.72f)
                                .height(16.dp),
                            shape = MaterialTheme.shapes.extraSmall,
                            showAfterMillis = 0L,
                        )
                        Spacer(Modifier.height(6.dp))
                        BilumeSkeleton(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(12.dp),
                            shape = MaterialTheme.shapes.extraSmall,
                            showAfterMillis = 0L,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowTab(
    followed: List<FollowedAnime>,
    horizontalPadding: Dp,
    columns: Int,
    onOpenDetail: (UnifiedAnimeCard) -> Unit,
    onDiscover: () -> Unit,
) {
    if (followed.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            BilumeStateMessage(
                state = BilumeState.Empty(
                    title = "还没有追番",
                    description = "在番剧详情点追番，这里会出现进度",
                    icon = BilumeIcons.FavoriteBorder,
                    actionLabel = "去发现",
                ),
                onRetry = onDiscover,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 8.dp,
            bottom = 32.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        gridItems(followed, key = { item -> item.subject.id }) { item ->
            FollowGridItem(
                followed = item,
                onClick = { onOpenDetail(AnimeCatalogAggregator.cardFromSubject(item.subject)) },
            )
        }
    }
}

@Composable
private fun FollowGridItem(
    followed: FollowedAnime,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subject = followed.subject
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .bilumeFocusBorder(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.padding(bottom = 4.dp)) {
            AnimeCover(
                url = subject.coverUrl,
                contentDescription = "${subject.displayTitle()}封面",
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(AnimeGridCoverAspectRatio),
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = subject.displayTitle(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = followedMeta(followed)
            if (meta.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun followedMeta(followed: FollowedAnime): String {
    val progress = followed.lastEpisodeLabel.trim()
    if (progress.isNotEmpty()) return "看到 $progress"
    return formatAnimeRating(followed.subject.rating)?.let { "$it 分" }.orEmpty()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleTab(
    calendarPhase: AnimeCalendarPhase,
    horizontalPadding: Dp,
    onSelectWeekday: (Int) -> Unit,
    onRetryCalendar: () -> Unit,
    onOpenDetail: (UnifiedAnimeCard) -> Unit,
) {
    when (calendarPhase) {
        AnimeCalendarPhase.Loading -> Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            BilumeLoading(contentDescription = "正在加载放送日历")
        }

        is AnimeCalendarPhase.Error -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            BilumeInlineStateMessage(
                state = BilumeState.Error(
                    title = "放送日历加载失败",
                    description = calendarPhase.message,
                    canRetry = true,
                ),
                onRetry = onRetryCalendar,
            )
        }

        is AnimeCalendarPhase.Success -> Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = horizontalPadding, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                (1..7).forEach { day ->
                    FilterChip(
                        selected = day == calendarPhase.selectedWeekday,
                        onClick = { onSelectWeekday(day) },
                        label = {
                            Text(
                                text = animeWeekdayLabel(day),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        },
                    )
                }
            }
            val day = calendarPhase.days.firstOrNull { it.weekday == calendarPhase.selectedWeekday }
            val subjects = day?.subjects.orEmpty()
            if (subjects.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "这一天暂无放送",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 32.dp),
                ) {
                    items(subjects, key = { it.id }) { subject ->
                        AnimeSubjectRow(
                            subject = subject,
                            onClick = {
                                onOpenDetail(AnimeCatalogAggregator.cardFromSubject(subject))
                            },
                            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 4.dp),
                            coverWidth = AnimeListCoverWidth,
                            coverHeight = AnimeListCoverHeight,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeSubjectRow(
    subject: AnimeSubject,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverWidth: Dp,
    coverHeight: Dp,
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .bilumeFocusBorder(MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium,
        color = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = coverHeight + 12.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            AnimeCover(
                url = subject.coverUrl,
                contentDescription = "${subject.displayTitle()}封面",
                modifier = Modifier.size(coverWidth, coverHeight),
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = subject.displayTitle(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val original = subject.originalName()
                if (subject.nameCn.isNotBlank() && original.isNotEmpty() && original != subject.nameCn.trim()) {
                    Text(
                        text = original,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                val meta = buildList {
                    formatAnimeRating(subject.rating)?.let { add("$it 分") }
                    subject.rank?.takeIf { it > 0 }?.let { add("排名 #$it") }
                    subject.totalEpisodes?.takeIf { it > 0 }?.let { add("全 $it 话") }
                }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val tags = subject.tags
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .take(2)
                if (tags.isNotEmpty()) {
                    Text(
                        text = tags.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
