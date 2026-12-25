package app.bilume.feature.bangumi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.currentBilumeContentWidthClass
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimePlaySource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.PlaySourceOption
import kotlinx.coroutines.flow.collectLatest

private val UnifiedReadingMaxWidth = 720.dp
private val UnifiedWideMaxWidth = 1112.dp
private val UnifiedWideGap = 32.dp
private val UnifiedExpandedLeftWidth = 280.dp
private val UnifiedWideLeftWidth = 360.dp

/**
 * 统一番剧详情：按标题/year 或来源 id 聚合 Bangumi、B站与 Emby。
 *
 * 主展示优先级 Bangumi > B站 > Emby；播放来源顺序固定 Kazumi > B站 > Emby。
 * 宽屏使用左封面信息、右 720dp 阅读列的双栏布局，窄屏保持单栏。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimeUnifiedDetailScreen(
    repository: AnimeRepository,
    title: String,
    year: Int? = null,
    bgmId: Long? = null,
    biliSeasonId: Long? = null,
    embySeriesId: String? = null,
    onBack: () -> Unit,
    onOpenRules: () -> Unit,
    onPlayKazumi: (AnimePlayRequest) -> Unit,
    onPlayBili: (String, Long) -> Unit,
    onPlayEmby: (EmbyPlayTarget) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: UnifiedAnimeDetailViewModel = viewModel(
        key = "anime_unified_detail_${title}_${year}_${bgmId}_${biliSeasonId}_${embySeriesId}",
        factory = UnifiedAnimeDetailViewModel.factory(
            repository = repository,
            title = title,
            year = year,
            bgmId = bgmId,
            biliSeasonId = biliSeasonId,
            embySeriesId = embySeriesId,
        ),
    ),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                is UnifiedAnimeDetailEffect.PlayBilibili -> onPlayBili(effect.bvid, effect.cid)
                is UnifiedAnimeDetailEffect.PlayEmby -> onPlayEmby(effect.target)
            }
        }
    }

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
                actions = {
                    IconButton(onClick = onOpenRules) {
                        Icon(
                            imageVector = BilumeIcons.Tune,
                            contentDescription = "播放源规则",
                        )
                    }
                },
            )
        },
        snackbarHost = { BilumeSnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            when (val phase = state.phase) {
                UnifiedAnimeDetailPhase.Loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    BilumeLoading()
                }

                is UnifiedAnimeDetailPhase.Error -> BilumeStateMessage(
                    state = BilumeState.Error(
                        title = "番剧详情加载失败",
                        description = phase.message,
                    ),
                    modifier = Modifier.fillMaxSize(),
                    onRetry = viewModel::retryDetail,
                )

                UnifiedAnimeDetailPhase.Content -> {
                    val subject = state.primarySubject ?: return@Box
                    UnifiedDetailContent(
                        state = state,
                        subject = subject,
                        widthClass = currentBilumeContentWidthClass,
                        viewModel = viewModel,
                        onOpenRules = onOpenRules,
                    )
                }
            }
        }
    }

    val sheet = state.sourceSheet
    if (sheet != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissSheet,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            AnimeSourceSheet(
                sheet = sheet,
                onSelectRule = viewModel::selectRule,
                onSelectOption = { option -> viewModel.selectOption(option)?.let(onPlayKazumi) },
                onBackToRules = viewModel::backToRules,
                onRetry = viewModel::retryRule,
                onOpenRules = {
                    viewModel.dismissSheet()
                    onOpenRules()
                },
            )
        }
    }
}

@Composable
private fun UnifiedDetailContent(
    state: UnifiedAnimeDetailUiState,
    subject: AnimeSubject,
    widthClass: BilumeWidthClass,
    viewModel: UnifiedAnimeDetailViewModel,
    onOpenRules: () -> Unit,
) {
    val wide = widthClass != BilumeWidthClass.Compact && widthClass != BilumeWidthClass.Medium
    if (wide) {
        UnifiedWideContent(
            state = state,
            subject = subject,
            widthClass = widthClass,
            viewModel = viewModel,
            onOpenRules = onOpenRules,
        )
    } else {
        UnifiedNarrowContent(
            state = state,
            subject = subject,
            widthClass = widthClass,
            viewModel = viewModel,
            onOpenRules = onOpenRules,
        )
    }
}

@Composable
private fun UnifiedWideContent(
    state: UnifiedAnimeDetailUiState,
    subject: AnimeSubject,
    widthClass: BilumeWidthClass,
    viewModel: UnifiedAnimeDetailViewModel,
    onOpenRules: () -> Unit,
) {
    val leftWidth = if (widthClass == BilumeWidthClass.Expanded) {
        UnifiedExpandedLeftWidth
    } else {
        UnifiedWideLeftWidth
    }
    Row(
        modifier = Modifier
            .widthIn(max = UnifiedWideMaxWidth)
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(horizontal = widthClass.horizontalPadding, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(UnifiedWideGap),
    ) {
        Column(
            modifier = Modifier
                .width(leftWidth)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            AnimeDetailHeader(subject = subject, compact = leftWidth < UnifiedWideLeftWidth)
            FollowSection(state = state, onToggleFollow = viewModel::toggleFollow)
            PlaySourceSection(
                state = state,
                onSelectSource = viewModel::selectSource,
                onOpenRules = onOpenRules,
            )
        }
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
        ) {
            item(key = "summary") { SummarySection(subject = subject) }
            episodesSection(
                state = state,
                onEpisodeClick = viewModel::onEpisodeClick,
            )
        }
    }
}

@Composable
private fun UnifiedNarrowContent(
    state: UnifiedAnimeDetailUiState,
    subject: AnimeSubject,
    widthClass: BilumeWidthClass,
    viewModel: UnifiedAnimeDetailViewModel,
    onOpenRules: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .widthIn(max = UnifiedReadingMaxWidth)
            .fillMaxWidth()
            .fillMaxHeight(),
        contentPadding = PaddingValues(
            start = widthClass.horizontalPadding,
            end = widthClass.horizontalPadding,
            top = 16.dp,
            bottom = 32.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        item(key = "header") {
            AnimeDetailHeader(
                subject = subject,
                compact = widthClass == BilumeWidthClass.Compact,
            )
        }
        item(key = "follow") {
            FollowSection(state = state, onToggleFollow = viewModel::toggleFollow)
        }
        item(key = "sources") {
            PlaySourceSection(
                state = state,
                onSelectSource = viewModel::selectSource,
                onOpenRules = onOpenRules,
            )
        }
        item(key = "summary") { SummarySection(subject = subject) }
        episodesSection(
            state = state,
            onEpisodeClick = viewModel::onEpisodeClick,
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.episodesSection(
    state: UnifiedAnimeDetailUiState,
    onEpisodeClick: (AnimeEpisode) -> Unit,
) {
    val option = state.playSourceOptions.firstOrNull { it.source == state.selectedSource }
    val available = option?.available == true
    val episodes = if (available) state.episodes else emptyList()
    item(key = "episodes-header") {
        SectionTitle(
            title = if (available) "剧集 · ${episodes.size}" else "剧集",
        )
    }
    if (!available) {
        item(key = "episodes-unavailable") {
            InlineNotice(text = option?.reason ?: "当前来源不可用")
        }
        return
    }
    if (episodes.isEmpty()) {
        item(key = "episodes-empty") {
            InlineNotice(text = "该来源暂无可播放剧集")
        }
        return
    }
    items(items = episodes, key = { it.id }) { episode ->
        val enabled = when (state.selectedSource) {
            AnimePlaySource.KAZUMI -> state.enabledRules.isNotEmpty()
            AnimePlaySource.BILIBILI -> episode.bvid.isNotBlank() && episode.cid > 0L
            AnimePlaySource.EMBY -> episode.externalId.isNotBlank() && state.playingEpisodeId == null
        }
        UnifiedEpisodeRow(
            episode = episode,
            enabled = enabled,
            loading = state.selectedSource == AnimePlaySource.EMBY &&
                state.playingEpisodeId == episode.externalId,
            onClick = { onEpisodeClick(episode) },
        )
    }
}

@Composable
private fun FollowSection(
    state: UnifiedAnimeDetailUiState,
    onToggleFollow: () -> Unit,
) {
    if (!state.canFollow) {
        InlineNotice(text = "未匹配到 Bangumi 条目，暂不支持追番与观看记录")
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
        if (state.isFollowed) {
            BilumeButton(
                text = "已追番",
                onClick = onToggleFollow,
                style = BilumeButtonStyle.Secondary,
                icon = BilumeIcons.Check,
                modifier = Modifier.widthIn(min = 120.dp),
            )
        } else {
            BilumeButton(
                text = "追番",
                onClick = onToggleFollow,
                icon = BilumeIcons.Add,
                modifier = Modifier.widthIn(min = 120.dp),
            )
        }
        val label = state.followedEpisodeLabel.trim()
        if (label.isNotEmpty()) {
            Text(
                text = "上次看到 $label",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaySourceSection(
    state: UnifiedAnimeDetailUiState,
    onSelectSource: (AnimePlaySource) -> Unit,
    onOpenRules: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
        SectionTitle(title = "播放来源")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
            verticalArrangement = Arrangement.spacedBy(BilumeSpacing.FineGap),
        ) {
            state.playSourceOptions.forEach { option ->
                PlaySourceChip(
                    option = option,
                    selected = option.source == state.selectedSource,
                    onClick = { onSelectSource(option.source) },
                )
            }
        }
        val current = state.playSourceOptions.firstOrNull { it.source == state.selectedSource }
        if (current != null && !current.available) {
            Text(
                text = current.reason ?: "当前来源不可用",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (current.source == AnimePlaySource.KAZUMI && state.enabledRules.isEmpty()) {
                TextButton(onClick = onOpenRules) {
                    Text("导入规则")
                }
            }
        }
    }
}

@Composable
private fun PlaySourceChip(
    option: PlaySourceOption,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(option.label) },
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = if (option.available) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    shape = CircleShape,
                    modifier = Modifier.size(8.dp),
                    content = {},
                )
            }
        },
    )
}

@Composable
private fun SummarySection(subject: AnimeSubject) {
    Column(verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap)) {
        SectionTitle(title = "简介")
        val summary = subject.summary.trim()
        Text(
            text = summary.ifEmpty { "暂无简介" },
            style = MaterialTheme.typography.bodyMedium,
            color = if (summary.isEmpty()) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMediumEmphasized,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun InlineNotice(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(BilumeSpacing.CardPadding),
        )
    }
}

@Composable
private fun UnifiedEpisodeRow(
    episode: AnimeEpisode,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val meta = listOf(episode.airDate.trim(), episode.duration.trim())
        .filter { it.isNotEmpty() }
        .joinToString(" · ")
    ListItem(
        headlineContent = {
            Text(
                text = animeEpisodeDisplayTitle(episode),
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = {
            Box(
                modifier = Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = animeEpisodeBadge(episode),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        },
        supportingContent = if (meta.isNotEmpty()) {
            {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            null
        },
        trailingContent = {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = BilumeIcons.PlayArrow,
                    contentDescription = if (enabled) "播放" else "暂不可播",
                    tint = if (enabled) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                )
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            supportingColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.medium)
            .then(
                if (enabled) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
    )
}
