package app.bilume.feature.bangumi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.data.pgc.PgcRepository
import app.bilume.core.designsystem.BilumeCard
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSkeleton
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.bilumeInitialFocus
import app.bilume.core.designsystem.rememberSkeletonVisible
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.designsystem.currentBilumeContentWidthClass
import app.bilume.core.ui.SemanticBadge
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction

/**
 * 番剧页公开入口：由调用方提供 [PgcRepository] 和可选的追番 season 列表。
 *
 * 创建并持有 [BangumiViewModel]；点击列表条目时通过 [onBangumiClick] 回传 seasonId。
 * 没有编造时间表数据，门禁期间显示中性不可用提示并提供搜索入口。
 *
 * @param repository 番剧仓库。
 * @param onBangumiClick 点击番剧条目回调，参数为 seasonId。
 * @param modifier 页面布局修饰符。
 * @param seasonIds 要展示的 season 标识列表；为空时进入门禁/空态。
 */
@Composable
fun BangumiScreen(
    repository: PgcRepository,
    onBangumiClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    seasonIds: List<Long> = emptyList(),
    onOpenSearch: () -> Unit = {},
) {
    val viewModel: BangumiViewModel = viewModel(
        factory = BangumiViewModel.factory(repository = repository, seasonIds = seasonIds),
    )
    BangumiScreen(
        viewModel = viewModel,
        onBangumiClick = onBangumiClick,
        modifier = modifier,
        onOpenSearch = onOpenSearch,
    )
}

/** 番剧页公开入口：由调用方提供 [BangumiViewModel]，便于预览与测试。 */
@Composable
fun BangumiScreen(
    viewModel: BangumiViewModel,
    onBangumiClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BangumiScreenContent(
        state = state,
        onRetry = viewModel::retry,
        onRefresh = viewModel::refresh,
        onBangumiClick = onBangumiClick,
        modifier = modifier,
        onOpenSearch = onOpenSearch,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BangumiScreenContent(
    state: BangumiUiState,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onBangumiClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
) {
    val widthClass = currentBilumeContentWidthClass
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("番剧") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            when (val content = state.content) {
                BangumiContent.Loading -> BangumiLoading(widthClass)
                BangumiContent.GateUnavailable -> StatusPage(
                    state = StatusPageState.Empty(
                        title = PGC_GATE_TITLE,
                        description = PGC_GATE_DESCRIPTION,
                        icon = BilumeIcons.OndemandVideo,
                        actionLabel = PGC_GATE_ACTION,
                    ),
                    onRetry = onOpenSearch,
                    modifier = Modifier.fillMaxSize(),
                )

                BangumiContent.Empty -> StatusPage(
                    state = StatusPageState.Empty(
                        title = PGC_EMPTY_TITLE,
                        description = PGC_EMPTY_DESCRIPTION,
                        icon = BilumeIcons.OndemandVideo,
                        actionLabel = PGC_GATE_ACTION,
                    ),
                    onRetry = onOpenSearch,
                    modifier = Modifier.fillMaxSize(),
                )

                is BangumiContent.Error -> StatusPage(
                    state = content.message.toStatusError(),
                    onRetry = onRetry,
                    modifier = Modifier.fillMaxSize(),
                )

                is BangumiContent.Seasons -> BangumiList(
                    state = state,
                    widthClass = widthClass,
                    onRefresh = onRefresh,
                    onRetry = onRetry,
                    onBangumiClick = onBangumiClick,
                )
            }
        }
    }
}

internal fun UiMessage.toStatusError(): StatusPageState = if (nextAction == UiNextAction.CheckNetwork) {
    StatusPageState.Offline(title = title, description = description, canRetry = canRetry)
} else {
    StatusPageState.Error(title = title, description = description, canRetry = canRetry)
}

@Composable
private fun BangumiLoading(widthClass: BilumeWidthClass) {
    val columns = when (widthClass) {
        BilumeWidthClass.Compact -> 1
        BilumeWidthClass.Medium -> 2
        else -> 3
    }
    val skeletonVisible = rememberSkeletonVisible(loading = true)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = widthClass.horizontalPadding, vertical = BilumeSpacing.ListItemGap)
            .clearAndSetSemantics { contentDescription = "正在加载番剧" },
        contentAlignment = Alignment.TopCenter,
    ) {
        if (skeletonVisible) {
            BangumiSkeletonGrid(
                columns = columns,
                modifier = Modifier
                    .widthIn(max = 1280.dp)
                    .fillMaxWidth(),
                rows = 3,
            )
        }
    }
}

@Composable
private fun BangumiSkeletonGrid(
    columns: Int,
    modifier: Modifier = Modifier,
    rows: Int = 3,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        repeat(rows.coerceAtLeast(1)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
            ) {
                repeat(columns.coerceAtLeast(1)) {
                    Column(modifier = Modifier.weight(1f)) {
                        BilumeSkeleton(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f),
                            shape = MaterialTheme.shapes.medium,
                            showAfterMillis = 0L,
                        )
                        Spacer(Modifier.height(BilumeSpacing.CompactGap))
                        BilumeSkeleton(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(16.dp),
                            shape = MaterialTheme.shapes.extraSmall,
                            showAfterMillis = 0L,
                        )
                        Spacer(Modifier.height(BilumeSpacing.FineGap))
                        BilumeSkeleton(
                            modifier = Modifier
                                .fillMaxWidth(0.7f)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BangumiList(
    state: BangumiUiState,
    widthClass: BilumeWidthClass,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onBangumiClick: (Long) -> Unit,
) {
    val content = state.content as? BangumiContent.Seasons ?: return
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .widthIn(max = 1280.dp)
                .fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = widthClass.horizontalPadding),
            ) {
                state.refreshError?.let { message ->
                    RefreshErrorBanner(
                        message = message,
                        onRetry = onRetry,
                        modifier = Modifier.padding(top = BilumeSpacing.ListItemGap),
                    )
                }
                val listModifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                when (widthClass) {
                    BilumeWidthClass.Compact -> BangumiCompactList(
                        items = content.items,
                        onBangumiClick = onBangumiClick,
                        modifier = listModifier,
                    )

                    else -> BangumiGrid(
                        items = content.items,
                        columns = if (widthClass == BilumeWidthClass.Medium) 2 else 3,
                        onBangumiClick = onBangumiClick,
                        modifier = listModifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun BangumiListHeader(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "我的追番",
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = PGC_DEGRADED_LABEL,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BangumiCompactList(
    items: List<BangumiItemUi>,
    onBangumiClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstRowFocus = remember { FocusRequester() }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(vertical = BilumeSpacing.ListItemGap),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        item(key = "bangumi-header", contentType = "header") {
            BangumiListHeader(modifier = Modifier.fillMaxWidth())
        }
        itemsIndexed(items, key = { _, item -> item.seasonId }, contentType = { _, _ -> "bangumi" }) { index, item ->
            BangumiCompactRow(
                item = item,
                onClick = { onBangumiClick(item.seasonId) },
                modifier = if (index == 0) {
                    Modifier.bilumeInitialFocus(firstRowFocus)
                } else {
                    Modifier
                },
            )
        }
    }
}

@Composable
private fun BangumiGrid(
    items: List<BangumiItemUi>,
    columns: Int,
    onBangumiClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstCardFocus = remember { FocusRequester() }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = modifier,
        contentPadding = PaddingValues(vertical = BilumeSpacing.ListItemGap),
        horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        item(
            key = "bangumi-header",
            contentType = "header",
            span = { GridItemSpan(maxLineSpan) },
        ) {
            BangumiListHeader(modifier = Modifier.fillMaxWidth())
        }
        itemsIndexed(items, key = { _, item -> item.seasonId }, contentType = { _, _ -> "bangumi" }) { index, item ->
            BangumiGridCard(
                item = item,
                onClick = { onBangumiClick(item.seasonId) },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (index == 0) {
                            Modifier.bilumeInitialFocus(firstCardFocus)
                        } else {
                            Modifier
                        },
                    ),
            )
        }
    }
}

@Composable
private fun BangumiCompactRow(
    item: BangumiItemUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BilumeCard(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        contentPadding = PaddingValues(BilumeSpacing.ListItemGap),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            BangumiCoverPlaceholder(modifier = Modifier.width(136.dp))
            Spacer(Modifier.width(BilumeSpacing.ListItemGap))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(BilumeSpacing.CompactGap))
                BangumiMetaRow(item = item)
            }
        }
    }
}

@Composable
private fun BangumiGridCard(
    item: BangumiItemUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BilumeCard(
        onClick = onClick,
        modifier = modifier.semantics(mergeDescendants = true) {},
        contentPadding = PaddingValues(BilumeSpacing.ListItemGap),
    ) {
        BangumiCoverPlaceholder(modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(BilumeSpacing.ListItemGap))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(BilumeSpacing.CompactGap))
        BangumiMetaRow(item = item)
    }
}

@Composable
private fun BangumiCoverPlaceholder(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            BilumeIcon(
                icon = BilumeIcons.OndemandVideo,
                contentDescription = null,
                size = BilumeSpacing.StateIcon,
                tint = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
private fun BangumiMetaRow(item: BangumiItemUi) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
    ) {
        item.statusLabel?.let { label ->
            SemanticBadge(text = label)
        }
        item.episodeLabel?.let { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 刷新失败提示条：保留旧内容，只在顶部显示错误与重试。 */
@Composable
internal fun RefreshErrorBanner(
    message: UiMessage,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = BilumeSpacing.ListItemGap, top = BilumeSpacing.FineGap, bottom = BilumeSpacing.FineGap, end = BilumeSpacing.FineGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BilumeIcon(
                icon = BilumeIcons.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.width(BilumeSpacing.CompactGap))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = BilumeSpacing.CompactGap),
            ) {
                Text(
                    text = message.title,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = message.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (message.canRetry) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.heightIn(min = BilumeSpacing.TouchTarget),
                ) {
                    Text(
                        text = "重试",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                    )
                }
            }
        }
    }
}

private val previewBangumiItems = listOf(
    BangumiItemUi(
        seasonId = 1001L,
        title = "示例番剧：已完结的十二集短篇",
        episodeLabel = "全 12 集",
        statusLabel = "已完结",
    ),
    BangumiItemUi(
        seasonId = 1002L,
        title = "示例番剧：每周更新的连载新番",
        episodeLabel = "共 24 集",
        statusLabel = "连载中",
    ),
    BangumiItemUi(
        seasonId = 1003L,
        title = "示例番剧：标题较长时最多显示两行并在末尾省略",
        episodeLabel = "全 6 集",
        statusLabel = "已完结",
    ),
)

@Composable
private fun BangumiPreview(widthClass: BilumeWidthClass, state: BangumiUiState) {
    BilumeTheme(dynamicColor = false) {
        CompositionLocalProvider(LocalBilumeWidthClass provides widthClass) {
            BangumiScreenContent(
                state = state,
                onRetry = {},
                onRefresh = {},
                onBangumiClick = {},
            )
        }
    }
}

@Preview(name = "番剧 Compact 列表", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun BangumiCompactPreview() {
    BangumiPreview(
        widthClass = BilumeWidthClass.Compact,
        state = BangumiUiState(content = BangumiContent.Seasons(previewBangumiItems)),
    )
}

@Preview(name = "番剧 Expanded 网格", widthDp = 1280, heightDp = 900, showBackground = true)
@Composable
private fun BangumiExpandedPreview() {
    BangumiPreview(
        widthClass = BilumeWidthClass.Expanded,
        state = BangumiUiState(content = BangumiContent.Seasons(previewBangumiItems)),
    )
}

@Preview(name = "番剧门禁", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun BangumiGatePreview() {
    BangumiPreview(
        widthClass = BilumeWidthClass.Compact,
        state = BangumiUiState(content = BangumiContent.GateUnavailable),
    )
}

@Preview(name = "番剧空态", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun BangumiEmptyPreview() {
    BangumiPreview(
        widthClass = BilumeWidthClass.Compact,
        state = BangumiUiState(content = BangumiContent.Empty),
    )
}
