package app.bilume.feature.bangumi

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.FollowedAnime
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeInlineStateMessage
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.model.AnimeSubject

private val AnimeContentMaxWidth = 840.dp
private val AnimeSearchCoverWidth = 64.dp
private val AnimeSearchCoverHeight = 88.dp
private val AnimeListCoverWidth = 56.dp
private val AnimeListCoverHeight = 78.dp

/**
 * 番剧首页：搜索、今日放送、追番与放送时间表。
 *
 * 状态由 [AnimeHomeViewModel] 持有；本页只渲染与转发事件。
 *
 * @param repository 番剧仓库。
 * @param onOpenDetail 点击番剧条目时回调，参数为 Bangumi 条目 id。
 * @param onOpenBiliDetail 点击 B 站番剧条目时回调，参数为 B 站 season id。
 * @param onOpenEmbyDetail 点击 Emby 条目时回调，参数为 Emby seriesId。
 * @param onOpenRules 打开播放源规则页。
 * @param onOpenSources 打开番剧源与弹幕配置页；默认与 [onOpenRules] 相同。
 * @param modifier 页面布局修饰符。
 * @param viewModel 首页状态持有者；默认按仓库创建。
 */
@Composable
fun AnimeHomeScreen(
    repository: AnimeRepository,
    onOpenDetail: (Long) -> Unit,
    onOpenRules: () -> Unit,
    onOpenBiliDetail: (Long) -> Unit = onOpenDetail,
    onOpenEmbyDetail: (String) -> Unit = {},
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
        onOpenDetail = onOpenDetail,
        onOpenBiliDetail = onOpenBiliDetail,
        onOpenEmbyDetail = onOpenEmbyDetail,
        onOpenRules = onOpenRules,
        onOpenSources = onOpenSources,
        onSelectSource = viewModel::selectSource,
        onSelectBiliSection = viewModel::selectBiliSection,
        onRetryBiliPopular = viewModel::retryBiliPopular,
        onLoadMoreBiliPopular = viewModel::loadMoreBiliPopular,
        onSelectBiliDay = viewModel::selectBiliDay,
        onRetryBiliTimeline = viewModel::retryBiliTimeline,
        onRetryEmbyPopular = viewModel::retryEmbyPopular,
        onLoadMoreEmbyPopular = viewModel::loadMoreEmbyPopular,
        onLoadMoreEmbySearch = viewModel::loadMoreEmbySearch,
        modifier = modifier,
    )
}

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
    onOpenDetail: (Long) -> Unit,
    onOpenRules: () -> Unit,
    onOpenBiliDetail: (Long) -> Unit = onOpenDetail,
    onOpenEmbyDetail: (String) -> Unit = {},
    onOpenSources: () -> Unit = onOpenRules,
    onSelectSource: (AnimeHomeSource) -> Unit = {},
    onSelectBiliSection: (BiliAnimeSection) -> Unit = {},
    onRetryBiliPopular: () -> Unit = {},
    onLoadMoreBiliPopular: () -> Unit = {},
    onSelectBiliDay: (Int) -> Unit = {},
    onRetryBiliTimeline: () -> Unit = {},
    onRetryEmbyPopular: () -> Unit = {},
    onLoadMoreEmbyPopular: () -> Unit = {},
    onLoadMoreEmbySearch: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val widthClass = currentBilumeWidthClass
    val horizontalPadding = widthClass.horizontalPadding
    val embyNeedsConfig = state.source == AnimeHomeSource.EMBY && !state.embyConfigured
    val activeTab = if (state.source == AnimeHomeSource.BANGUMI) state.selectedTab else AnimeHomeTab.DISCOVER
    val searching = state.query.isNotBlank() && !embyNeedsConfig
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            BilumeTopAppBar(
                title = "番剧",
                actions = {
                    BilumeIconButton(
                        icon = BilumeIcons.Tune,
                        contentDescription = "番剧源与弹幕",
                        onClick = onOpenSources,
                    )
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
                if (!embyNeedsConfig) {
                    AnimeSearchField(
                        query = state.query,
                        horizontalPadding = horizontalPadding,
                        onQueryChange = onQueryChange,
                        onClearQuery = onClearQuery,
                        onSubmitSearch = onSubmitSearch,
                    )
                }
                if (searching) {
                    val searchPhase = when (state.source) {
                        AnimeHomeSource.BILIBILI -> state.biliSearchPhase
                        AnimeHomeSource.EMBY -> state.embySearchPhase
                        AnimeHomeSource.BANGUMI -> state.searchPhase
                    }
                    val openSubject: (AnimeSubject) -> Unit = when (state.source) {
                        AnimeHomeSource.BILIBILI -> { subject -> onOpenBiliDetail(subject.id) }
                        AnimeHomeSource.EMBY -> { subject -> onOpenEmbyDetail(subject.externalId) }
                        AnimeHomeSource.BANGUMI -> { subject -> onOpenDetail(subject.id) }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        AnimeSearchContent(
                            phase = searchPhase,
                            horizontalPadding = horizontalPadding,
                            onOpenSubject = openSubject,
                            onClearQuery = onClearQuery,
                            onRetrySearch = onRetrySearch,
                            onLoadMore = if (state.source == AnimeHomeSource.EMBY) onLoadMoreEmbySearch else null,
                        )
                    }
                } else {
                    if (state.source == AnimeHomeSource.BANGUMI) {
                        AnimeHomeTabRow(
                            selectedTab = state.selectedTab,
                            onSelectTab = onSelectTab,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = horizontalPadding),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        when (activeTab) {
                            AnimeHomeTab.DISCOVER -> DiscoverTab(
                                state = state,
                                horizontalPadding = horizontalPadding,
                                onSelectSource = onSelectSource,
                                onSelectBiliSection = onSelectBiliSection,
                                onOpenDetail = onOpenDetail,
                                onOpenBiliDetail = onOpenBiliDetail,
                                onOpenEmbyDetail = onOpenEmbyDetail,
                                onOpenSources = onOpenSources,
                                onRetryCalendar = onRetryCalendar,
                                onRetryBiliPopular = onRetryBiliPopular,
                                onLoadMoreBiliPopular = onLoadMoreBiliPopular,
                                onSelectBiliDay = onSelectBiliDay,
                                onRetryBiliTimeline = onRetryBiliTimeline,
                                onRetryEmbyPopular = onRetryEmbyPopular,
                                onLoadMoreEmbyPopular = onLoadMoreEmbyPopular,
                            )

                            AnimeHomeTab.FOLLOW -> FollowTab(
                                followed = state.followed,
                                widthClass = widthClass,
                                horizontalPadding = horizontalPadding,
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
                BilumeIconButton(
                    icon = BilumeIcons.Close,
                    contentDescription = "清空搜索",
                    onClick = onClearQuery,
                )
            }
        } else {
            null
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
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
    PrimaryTabRow(
        selectedTabIndex = tabs.indexOf(selectedTab).coerceAtLeast(0),
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        tabs.forEach { tab ->
            val selected = tab == selectedTab
            Tab(
                selected = selected,
                onClick = { onSelectTab(tab) },
                modifier = Modifier.heightIn(min = 48.dp),
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = {
                    Text(
                        text = animeHomeTabLabel(tab),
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

private fun animeHomeTabLabel(tab: AnimeHomeTab): String = when (tab) {
    AnimeHomeTab.DISCOVER -> "推荐"
    AnimeHomeTab.FOLLOW -> "追番"
    AnimeHomeTab.SCHEDULE -> "时间表"
}

@Composable
private fun AnimeSearchContent(
    phase: AnimeSearchPhase,
    horizontalPadding: Dp,
    onOpenSubject: (AnimeSubject) -> Unit,
    onClearQuery: () -> Unit,
    onRetrySearch: () -> Unit,
    onLoadMore: (() -> Unit)? = null,
) {
    when (phase) {
        AnimeSearchPhase.Idle -> Unit
        AnimeSearchPhase.Loading -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            items(4) { index ->
                AnimeSubjectRowSkeleton(
                    modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 4.dp),
                    key = index,
                )
            }
        }

        AnimeSearchPhase.Empty -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "没有找到相关番剧",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onClearQuery) {
                    Text("清空搜索")
                }
            }
        }

        is AnimeSearchPhase.Error -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            BilumeInlineStateMessage(
                state = BilumeState.Error(
                    title = "搜索失败",
                    description = phase.message,
                    canRetry = true,
                ),
                onRetry = onRetrySearch,
            )
        }

        is AnimeSearchPhase.Results -> {
            val listState = rememberLazyListState()
            if (onLoadMore != null && phase.hasMore && !phase.loadingMore && phase.loadMoreError == null) {
                LaunchedEffect(listState, phase.subjects.size, phase.hasMore, phase.loadingMore) {
                    snapshotFlow {
                        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                        val total = listState.layoutInfo.totalItemsCount
                        total > 0 && lastVisible >= total - 3
                    }
                        .distinctUntilChanged()
                        .filter { it }
                        .collect { onLoadMore() }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                items(phase.subjects, key = { it.id }) { subject ->
                    AnimeSubjectRow(
                        subject = subject,
                        onClick = { onOpenSubject(subject) },
                        modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 4.dp),
                        coverWidth = AnimeSearchCoverWidth,
                        coverHeight = AnimeSearchCoverHeight,
                    )
                }
                if (phase.loadingMore || phase.loadMoreError != null) {
                    item(key = "anime_search_footer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (phase.loadingMore) {
                                BilumeLoading()
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = phase.loadMoreError ?: "加载失败",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        textAlign = TextAlign.Center,
                                    )
                                    TextButton(onClick = { onLoadMore?.invoke() }) {
                                        Text("重试")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeSubjectRowSkeleton(
    modifier: Modifier = Modifier,
    key: Int = 0,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = AnimeSearchCoverHeight + 12.dp)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        BilumeSkeleton(
            modifier = Modifier.size(AnimeSearchCoverWidth, AnimeSearchCoverHeight),
            shape = RoundedCornerShape(12.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BilumeSkeleton(
                modifier = Modifier
                    .fillMaxWidth(if (key % 2 == 0) 0.72f else 0.6f)
                    .height(18.dp),
                shape = RoundedCornerShape(4.dp),
            )
            BilumeSkeleton(
                modifier = Modifier
                    .fillMaxWidth(0.45f)
                    .height(12.dp),
                shape = RoundedCornerShape(4.dp),
            )
            BilumeSkeleton(
                modifier = Modifier
                    .fillMaxWidth(0.64f)
                    .height(12.dp),
                shape = RoundedCornerShape(4.dp),
            )
        }
    }
}

@Composable
private fun DiscoverTab(
    state: AnimeHomeUiState,
    horizontalPadding: Dp,
    onSelectSource: (AnimeHomeSource) -> Unit,
    onSelectBiliSection: (BiliAnimeSection) -> Unit,
    onOpenDetail: (Long) -> Unit,
    onOpenBiliDetail: (Long) -> Unit,
    onOpenEmbyDetail: (String) -> Unit,
    onOpenSources: () -> Unit,
    onRetryCalendar: () -> Unit,
    onRetryBiliPopular: () -> Unit,
    onLoadMoreBiliPopular: () -> Unit,
    onSelectBiliDay: (Int) -> Unit,
    onRetryBiliTimeline: () -> Unit,
    onRetryEmbyPopular: () -> Unit,
    onLoadMoreEmbyPopular: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        AnimeSourceRow(
            source = state.source,
            horizontalPadding = horizontalPadding,
            onSelectSource = onSelectSource,
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when (state.source) {
                AnimeHomeSource.BANGUMI -> BangumiDiscoverBody(
                    calendarPhase = state.calendarPhase,
                    horizontalPadding = horizontalPadding,
                    onOpenDetail = onOpenDetail,
                    onRetryCalendar = onRetryCalendar,
                )

                AnimeHomeSource.BILIBILI -> BiliDiscoverBody(
                    section = state.biliSection,
                    popularPhase = state.biliPopularPhase,
                    timelinePhase = state.biliTimelinePhase,
                    horizontalPadding = horizontalPadding,
                    onSelectSection = onSelectBiliSection,
                    onOpenDetail = onOpenBiliDetail,
                    onRetryPopular = onRetryBiliPopular,
                    onLoadMorePopular = onLoadMoreBiliPopular,
                    onSelectDay = onSelectBiliDay,
                    onRetryTimeline = onRetryBiliTimeline,
                )

                AnimeHomeSource.EMBY -> EmbyDiscoverBody(
                    configured = state.embyConfigured,
                    phase = state.embyPopularPhase,
                    horizontalPadding = horizontalPadding,
                    onOpenSources = onOpenSources,
                    onOpenDetail = onOpenEmbyDetail,
                    onRetry = onRetryEmbyPopular,
                    onLoadMore = onLoadMoreEmbyPopular,
                )
            }
        }
    }
}

@Composable
private fun AnimeSourceRow(
    source: AnimeHomeSource,
    horizontalPadding: Dp,
    onSelectSource: (AnimeHomeSource) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = horizontalPadding, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimeHomeSource.entries.forEach { item ->
            FilterChip(
                selected = item == source,
                onClick = { onSelectSource(item) },
                label = {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelLarge,
                    )
                },
            )
        }
    }
}

@Composable
private fun BangumiDiscoverBody(
    calendarPhase: AnimeCalendarPhase,
    horizontalPadding: Dp,
    onOpenDetail: (Long) -> Unit,
    onRetryCalendar: () -> Unit,
) {
    when (calendarPhase) {
        AnimeCalendarPhase.Loading -> DiscoverSkeleton(horizontalPadding)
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

        is AnimeCalendarPhase.Success -> DiscoverContent(
            phase = calendarPhase,
            horizontalPadding = horizontalPadding,
            onOpenDetail = onOpenDetail,
        )
    }
}

@Composable
private fun BiliDiscoverBody(
    section: BiliAnimeSection,
    popularPhase: BiliPopularPhase,
    timelinePhase: BiliTimelinePhase,
    horizontalPadding: Dp,
    onSelectSection: (BiliAnimeSection) -> Unit,
    onOpenDetail: (Long) -> Unit,
    onRetryPopular: () -> Unit,
    onLoadMorePopular: () -> Unit,
    onSelectDay: (Int) -> Unit,
    onRetryTimeline: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BiliAnimeSection.entries.forEach { item ->
                FilterChip(
                    selected = item == section,
                    onClick = { onSelectSection(item) },
                    label = {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    },
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when (section) {
                BiliAnimeSection.POPULAR -> PagedSubjectGrid(
                    phase = popularPhase,
                    horizontalPadding = horizontalPadding,
                    errorTitle = "热门番剧加载失败",
                    emptyTitle = "暂无热门番剧",
                    emptyDescription = "重新加载，或在搜索框查找其他番剧",
                    footerKey = "bili_popular_footer",
                    onOpenSubject = { subject -> onOpenDetail(subject.id) },
                    onRetry = onRetryPopular,
                    onLoadMore = onLoadMorePopular,
                )

                BiliAnimeSection.TIMELINE -> BiliTimelineContent(
                    phase = timelinePhase,
                    horizontalPadding = horizontalPadding,
                    onOpenDetail = onOpenDetail,
                    onSelectDay = onSelectDay,
                    onRetry = onRetryTimeline,
                )
            }
        }
    }
}

@Composable
private fun EmbyDiscoverBody(
    configured: Boolean,
    phase: BiliPopularPhase,
    horizontalPadding: Dp,
    onOpenSources: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
) {
    if (!configured) {
        EmbyConfigPrompt(
            horizontalPadding = horizontalPadding,
            onOpenSources = onOpenSources,
        )
        return
    }
    PagedSubjectGrid(
        phase = phase,
        horizontalPadding = horizontalPadding,
        errorTitle = "Emby 媒体库加载失败",
        emptyTitle = "媒体库暂无番剧",
        emptyDescription = "检查 Emby 媒体库内容，或重新加载",
        footerKey = "emby_popular_footer",
        onOpenSubject = { subject -> onOpenDetail(subject.externalId) },
        onRetry = onRetry,
        onLoadMore = onLoadMore,
    )
}

@Composable
private fun EmbyConfigPrompt(
    horizontalPadding: Dp,
    onOpenSources: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = maxOf(horizontalPadding, 24.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                BilumeIcon(
                    icon = BilumeIcons.OndemandVideo,
                    contentDescription = null,
                    size = 28.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = "连接你的 Emby 媒体库",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "配置服务器地址与 API Key 后，即可在这里浏览和播放自建媒体库。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            BilumeButton(
                text = "配置 Emby",
                onClick = onOpenSources,
                modifier = Modifier.widthIn(min = 160.dp),
            )
        }
    }
}

@Composable
private fun PagedSubjectGrid(
    phase: BiliPopularPhase,
    horizontalPadding: Dp,
    errorTitle: String,
    emptyTitle: String,
    emptyDescription: String,
    footerKey: String,
    onOpenSubject: (AnimeSubject) -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
) {
    when (phase) {
        BiliPopularPhase.Idle, BiliPopularPhase.Loading -> Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            BilumeLoading()
        }

        is BiliPopularPhase.Error -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            BilumeInlineStateMessage(
                state = BilumeState.Error(
                    title = errorTitle,
                    description = phase.message,
                    canRetry = true,
                ),
                onRetry = onRetry,
            )
        }

        is BiliPopularPhase.Success -> {
            if (phase.items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = horizontalPadding, vertical = 12.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    BilumeInlineStateMessage(
                        state = BilumeState.Empty(
                            title = emptyTitle,
                            description = emptyDescription,
                            actionLabel = "重新加载",
                        ),
                        onRetry = onRetry,
                    )
                }
            } else {
                val gridState = rememberLazyGridState()
                if (phase.hasNext && !phase.loadingMore && phase.loadMoreError == null) {
                    LaunchedEffect(gridState, phase.items.size, phase.hasNext, phase.loadingMore, phase.loadMoreError) {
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
                    columns = GridCells.Adaptive(minSize = 136.dp),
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
                    gridItems(phase.items, key = { it.id }) { subject ->
                        AnimeGridCard(
                            subject = subject,
                            onClick = { onOpenSubject(subject) },
                        )
                    }
                    if (phase.loadingMore || phase.loadMoreError != null) {
                        item(key = footerKey, span = { GridItemSpan(maxLineSpan) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (phase.loadingMore) {
                                    BilumeLoading()
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = phase.loadMoreError ?: "加载失败",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error,
                                            textAlign = TextAlign.Center,
                                        )
                                        TextButton(onClick = onLoadMore) {
                                            Text("重试")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimeGridCard(
    subject: AnimeSubject,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.padding(bottom = 4.dp)) {
            AnimeCover(
                url = subject.coverUrl,
                contentDescription = "${subject.displayTitle()}封面",
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(136f / 188f),
                shape = RoundedCornerShape(16.dp),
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
            val meta = buildList {
                formatAnimeRating(subject.rating)?.let { add("$it 分") }
                subject.indexShow.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                subject.badge.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                if (isEmpty()) {
                    subject.totalEpisodes?.takeIf { it > 0 }?.let { add("全 $it 话") }
                }
            }.take(2).joinToString(" · ")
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
private fun BiliTimelineContent(
    phase: BiliTimelinePhase,
    horizontalPadding: Dp,
    onOpenDetail: (Long) -> Unit,
    onSelectDay: (Int) -> Unit,
    onRetry: () -> Unit,
) {
    when (phase) {
        BiliTimelinePhase.Idle, BiliTimelinePhase.Loading -> Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            BilumeLoading()
        }

        is BiliTimelinePhase.Error -> Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            BilumeInlineStateMessage(
                state = BilumeState.Error(
                    title = "时间表加载失败",
                    description = phase.message,
                    canRetry = true,
                ),
                onRetry = onRetry,
            )
        }

        is BiliTimelinePhase.Success -> {
            if (phase.days.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = horizontalPadding, vertical = 12.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    BilumeInlineStateMessage(
                        state = BilumeState.Empty(
                            title = "暂无放送时间表",
                            description = "稍后再试，或切换来源看看热门番剧",
                            actionLabel = "重新加载",
                        ),
                        onRetry = onRetry,
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    val dayListState = rememberLazyListState()
                    LaunchedEffect(Unit) {
                        dayListState.scrollToItem((phase.selectedDayIndex - 1).coerceAtLeast(0))
                    }
                    LazyRow(
                        state = dayListState,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(phase.days, key = { index, _ -> index }) { index, day ->
                            FilterChip(
                                selected = index == phase.selectedDayIndex,
                                onClick = { onSelectDay(index) },
                                label = {
                                    Text(
                                        text = day.label,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                },
                            )
                        }
                    }
                    val day = phase.days.getOrNull(phase.selectedDayIndex)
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
                                text = "这一天暂无放送，换一个日期看看",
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
                                    onClick = { onOpenDetail(subject.id) },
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
    }
}

@Composable
private fun DiscoverSkeleton(horizontalPadding: Dp) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = 8.dp),
    ) {
        AnimeSectionHeader(
            title = "今日放送",
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 8.dp),
        )
        Row(
            modifier = Modifier.padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            repeat(3) { index ->
                Column(modifier = Modifier.width(136.dp)) {
                    BilumeSkeleton(
                        modifier = Modifier
                            .width(136.dp)
                            .height(188.dp),
                        shape = RoundedCornerShape(28.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    BilumeSkeleton(
                        modifier = Modifier
                            .fillMaxWidth(if (index % 2 == 0) 0.9f else 0.72f)
                            .height(16.dp),
                        shape = RoundedCornerShape(4.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    BilumeSkeleton(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(12.dp),
                        shape = RoundedCornerShape(4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverContent(
    phase: AnimeCalendarPhase.Success,
    horizontalPadding: Dp,
    onOpenDetail: (Long) -> Unit,
) {
    val todayDay = phase.days.firstOrNull { it.weekday == phase.todayWeekday }
    val todaySubjects = todayDay?.subjects.orEmpty()
    val popularSubjects = phase.days
        .flatMap { it.subjects }
        .distinctBy { it.id }
        .sortedByDescending { it.rating ?: -1.0 }
        .take(10)
    val shelfTitle: String
    val shelfSubjects: List<AnimeSubject>
    val shelfTrailing: String?
    if (todaySubjects.isNotEmpty()) {
        shelfTitle = "今日放送"
        shelfSubjects = todaySubjects
        shelfTrailing = todayDay?.label?.takeIf { it.isNotBlank() }
            ?: animeWeekdayLabel(phase.todayWeekday).takeIf { it.isNotEmpty() }
    } else {
        shelfTitle = "热门新番"
        shelfSubjects = popularSubjects
        shelfTrailing = null
    }
    val allSubjects = phase.days
        .flatMap { it.subjects }
        .distinctBy { it.id }
        .sortedWith(
            compareByDescending<AnimeSubject> { it.rating != null }
                .thenByDescending { it.rating ?: 0.0 }
                .thenBy { it.displayTitle() },
        )
        .take(40)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        item(key = "shelf_header") {
            AnimeSectionHeader(
                title = shelfTitle,
                trailing = shelfTrailing,
                modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 8.dp),
            )
        }
        if (shelfSubjects.isEmpty()) {
            item(key = "shelf_empty") {
                Text(
                    text = "暂无放送信息",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 8.dp),
                )
            }
        } else {
            item(key = "shelf") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = horizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(shelfSubjects, key = { it.id }) { subject ->
                        AnimeShelfCard(
                            subject = subject,
                            onClick = { onOpenDetail(subject.id) },
                        )
                    }
                }
            }
        }
        item(key = "all_header") {
            AnimeSectionHeader(
                title = "全部新番",
                modifier = Modifier.padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = 20.dp,
                    bottom = 8.dp,
                ),
            )
        }
        if (allSubjects.isEmpty()) {
            item(key = "all_empty") {
                Text(
                    text = "暂无番剧",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 8.dp),
                )
            }
        } else {
            items(allSubjects, key = { it.id }) { subject ->
                AnimeSubjectRow(
                    subject = subject,
                    onClick = { onOpenDetail(subject.id) },
                    modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 4.dp),
                    coverWidth = AnimeListCoverWidth,
                    coverHeight = AnimeListCoverHeight,
                )
            }
        }
    }
}

@Composable
private fun AnimeShelfCard(
    subject: AnimeSubject,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.width(136.dp),
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.padding(bottom = 4.dp)) {
            AnimeCover(
                url = subject.coverUrl,
                contentDescription = "${subject.displayTitle()}封面",
                modifier = Modifier
                    .width(136.dp)
                    .height(188.dp),
                shape = RoundedCornerShape(28.dp),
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
private fun FollowTab(
    followed: List<FollowedAnime>,
    widthClass: BilumeWidthClass,
    horizontalPadding: Dp,
    onOpenDetail: (Long) -> Unit,
    onDiscover: () -> Unit,
) {
    if (followed.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .background(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    BilumeIcon(
                        icon = BilumeIcons.FavoriteBorder,
                        contentDescription = null,
                        size = 36.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "还没有追番",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "在番剧详情点追番，这里会出现进度",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                BilumeButton(
                    text = "去发现",
                    onClick = onDiscover,
                )
            }
        }
        return
    }
    val columns = if (widthClass == BilumeWidthClass.Compact) 2 else 4
    val rows = followed.chunked(columns)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 32.dp, top = 8.dp),
    ) {
        items(rows, key = { row -> row.joinToString(",") { it.subject.id.toString() } }) { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                row.forEach { item ->
                    FollowGridItem(
                        followed = item,
                        onClick = { onOpenDetail(item.subject.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(columns - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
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
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.padding(bottom = 4.dp)) {
            AnimeCover(
                url = subject.coverUrl,
                contentDescription = "${subject.displayTitle()}封面",
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f),
                shape = RoundedCornerShape(12.dp),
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
    onOpenDetail: (Long) -> Unit,
) {
    when (calendarPhase) {
        AnimeCalendarPhase.Loading -> Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            BilumeLoading()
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
                            onClick = { onOpenDetail(subject.id) },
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
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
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
                shape = RoundedCornerShape(12.dp),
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

@Composable
private fun AnimeSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (!trailing.isNullOrBlank()) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
