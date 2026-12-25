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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.data.pgc.PgcRepository
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeTheme
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.LocalBilumeWidthClass
import app.bilume.core.designsystem.currentBilumeContentWidthClass
import app.bilume.core.ui.SemanticBadge
import app.bilume.core.ui.StatusPage
import app.bilume.core.ui.StatusPageState

/**
 * 番剧详情页公开入口：由调用方提供 [PgcRepository] 与路由参数。
 *
 * 使用 `seasonId` 或 `epId` 解析 season；点击剧集通过 [onPlay] 回传 epId，播放与权限判定由
 * 调用方处理。门禁错误映射为中性不可用提示，不含内部工程词。
 *
 * @param repository 番剧仓库。
 * @param seasonId 路由中的 seasonId（可为空，此时使用 [epId]）。
 * @param epId 路由中的 epId（可为空）；与 [seasonId] 同时提供时原样传给仓库。
 * @param onBack 返回回调。
 * @param onPlay 点击剧集回调，参数为 epId。
 * @param modifier 页面布局修饰符。
 */
@Composable
fun BangumiDetailScreen(
    repository: PgcRepository,
    seasonId: Long?,
    epId: Long?,
    onBack: () -> Unit,
    onPlay: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
) {
    val viewModel: BangumiDetailViewModel = viewModel(
        factory = BangumiDetailViewModel.factory(
            repository = repository,
            seasonId = seasonId,
            epId = epId,
        ),
    )
    BangumiDetailScreen(
        viewModel = viewModel,
        onBack = onBack,
        onPlay = onPlay,
        modifier = modifier,
        onOpenSearch = onOpenSearch,
    )
}

/** 番剧详情页公开入口：由调用方提供 [BangumiDetailViewModel]，便于预览与测试。 */
@Composable
fun BangumiDetailScreen(
    viewModel: BangumiDetailViewModel,
    onBack: () -> Unit,
    onPlay: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BangumiDetailScreenContent(
        state = state,
        onBack = onBack,
        onPlay = onPlay,
        onRetry = viewModel::retry,
        modifier = modifier,
        onOpenSearch = onOpenSearch,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BangumiDetailScreenContent(
    state: BangumiDetailUiState,
    onBack: () -> Unit,
    onPlay: (Long) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
) {
    val widthClass = currentBilumeContentWidthClass
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            AnimeDetailTopAppBar(
                title = "番剧详情",
                onBack = onBack,
                scrollBehavior = scrollBehavior,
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
                BangumiDetailContent.Loading -> StatusPage(
                    state = StatusPageState.Loading,
                    modifier = Modifier.fillMaxSize(),
                )

                BangumiDetailContent.GateUnavailable -> StatusPage(
                    state = StatusPageState.Empty(
                        title = PGC_GATE_TITLE,
                        description = PGC_GATE_DESCRIPTION,
                        icon = BilumeIcons.OndemandVideo,
                        actionLabel = PGC_GATE_ACTION,
                    ),
                    onRetry = onOpenSearch,
                    modifier = Modifier.fillMaxSize(),
                )

                BangumiDetailContent.Empty -> StatusPage(
                    state = StatusPageState.Empty(
                        title = "暂无番剧信息",
                        description = "返回番剧页选择其他番剧",
                        icon = BilumeIcons.OndemandVideo,
                    ),
                    modifier = Modifier.fillMaxSize(),
                )

                is BangumiDetailContent.Error -> StatusPage(
                    state = content.message.toStatusError(),
                    onRetry = if (content.message.canRetry) onRetry else null,
                    modifier = Modifier.fillMaxSize(),
                )

                is BangumiDetailContent.Loaded -> BangumiDetailBody(
                    detail = content.detail,
                    widthClass = widthClass,
                    onPlay = onPlay,
                )
            }
        }
    }
}

@Composable
private fun BangumiDetailBody(
    detail: BangumiDetailUi,
    widthClass: BilumeWidthClass,
    onPlay: (Long) -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .padding(horizontal = widthClass.horizontalPadding),
            contentPadding = PaddingValues(vertical = BilumeSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            item(key = "season-header", contentType = "season_header") {
                SeasonHeader(detail = detail, widthClass = widthClass)
            }
            if (detail.groups.isEmpty()) {
                item(key = "no-episodes", contentType = "empty") {
                    BilumeStateMessage(
                        state = BilumeState.Empty(
                            title = "暂无可播放剧集",
                            description = "返回番剧页选择其他番剧",
                            icon = BilumeIcons.OndemandVideo,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                detail.groups.forEach { group ->
                    item(key = "group-${group.key}", contentType = "group_header") {
                        Text(
                            text = group.title,
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = BilumeSpacing.CompactGap),
                        )
                    }
                    items(
                        items = group.episodes,
                        key = { episode -> "ep-${group.key}-${episode.epId}" },
                        contentType = { "episode" },
                    ) { episode ->
                        EpisodeRow(
                            episode = episode,
                            onClick = { onPlay(episode.epId) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeasonHeader(
    detail: BangumiDetailUi,
    widthClass: BilumeWidthClass,
) {
    if (widthClass == BilumeWidthClass.Compact) {
        Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap)) {
            BangumiDetailCover(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f),
            )
            SeasonInfo(detail = detail)
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CardPadding)) {
            BangumiDetailCover(
                modifier = Modifier
                    .width(240.dp)
                    .aspectRatio(16f / 10f),
            )
            SeasonInfo(
                detail = detail,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BangumiDetailCover(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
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
private fun SeasonInfo(
    detail: BangumiDetailUi,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
    ) {
        Text(
            text = detail.title,
            style = MaterialTheme.typography.headlineSmallEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
        ) {
            detail.ratingText?.let { rating ->
                Text(
                    text = rating,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            detail.statusLabel?.let { status ->
                SemanticBadge(text = status)
            }
            detail.totalLabel?.let { total ->
                Text(
                    text = total,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (detail.summary.isNotEmpty()) {
            Text(
                text = detail.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: BangumiEpisodeUi,
    onClick: () -> Unit,
) {
    ToggleButton(
        checked = episode.selected,
        onCheckedChange = { checked -> if (checked) onClick() },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = BilumeSpacing.TouchTarget)
            .semantics(mergeDescendants = true) {
                if (episode.selected) stateDescription = "当前剧集"
            },
        contentPadding = PaddingValues(horizontal = BilumeSpacing.CardPadding, vertical = BilumeSpacing.CompactGap),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = episode.title,
                style = MaterialTheme.typography.titleSmallEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            episode.badge?.let { badge ->
                Spacer(Modifier.height(BilumeSpacing.FineGap))
                SemanticBadge(text = badge)
            }
        }
        if (episode.selected) {
            Spacer(Modifier.width(BilumeSpacing.CompactGap))
            Text(
                text = "当前",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private val previewDetail = BangumiDetailUi(
    seasonId = 1001L,
    title = "示例番剧：星海旅途",
    ratingText = "评分 9.2",
    statusLabel = "已完结",
    totalLabel = "全 12 集",
    summary = "一段用于预览的番剧简介，展示长简介在详情头部最多四行后省略，避免把页面撑得过长。",
    groups = listOf(
        BangumiEpisodeGroupUi(
            key = "section-0-正片",
            title = "正片",
            episodes = listOf(
                BangumiEpisodeUi(epId = 101L, title = "第 1 话 启程", badge = null, selected = true),
                BangumiEpisodeUi(epId = 102L, title = "第 2 话 交汇", badge = "大会员", selected = false),
                BangumiEpisodeUi(epId = 103L, title = "第 3 话 远行", badge = null, selected = false),
            ),
        ),
        BangumiEpisodeGroupUi(
            key = "section-1-PV",
            title = "PV",
            episodes = listOf(
                BangumiEpisodeUi(epId = 201L, title = "正式 PV", badge = null, selected = false),
            ),
        ),
    ),
)

@Composable
private fun BangumiDetailPreview(widthClass: BilumeWidthClass, state: BangumiDetailUiState) {
    BilumeTheme(dynamicColor = false) {
        CompositionLocalProvider(LocalBilumeWidthClass provides widthClass) {
            BangumiDetailScreenContent(
                state = state,
                onBack = {},
                onPlay = {},
                onRetry = {},
            )
        }
    }
}

@Preview(name = "番剧详情 Compact", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun BangumiDetailCompactPreview() {
    BangumiDetailPreview(
        widthClass = BilumeWidthClass.Compact,
        state = BangumiDetailUiState(content = BangumiDetailContent.Loaded(previewDetail)),
    )
}

@Preview(name = "番剧详情 Expanded", widthDp = 1280, heightDp = 900, showBackground = true)
@Composable
private fun BangumiDetailExpandedPreview() {
    BangumiDetailPreview(
        widthClass = BilumeWidthClass.Expanded,
        state = BangumiDetailUiState(content = BangumiDetailContent.Loaded(previewDetail)),
    )
}

@Preview(name = "番剧详情门禁", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun BangumiDetailGatePreview() {
    BangumiDetailPreview(
        widthClass = BilumeWidthClass.Compact,
        state = BangumiDetailUiState(content = BangumiDetailContent.GateUnavailable),
    )
}
