package app.bilume.feature.bangumi

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.AnimeRule
import app.bilume.core.data.anime.RulePlayOption
import app.bilume.core.designsystem.BilumeButton
import app.bilume.core.designsystem.BilumeButtonStyle
import app.bilume.core.designsystem.BilumeIcon
import app.bilume.core.designsystem.BilumeIconButton
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeLoading
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeTopAppBar
import app.bilume.core.designsystem.currentBilumeWidthClass
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubject
import app.bilume.core.ui.SectionHeader

private val DetailContentMaxWidth = 840.dp
private val SheetContentMaxWidth = 640.dp

/**
 * 番剧详情：条目信息、追番、简介、剧集列表与播放源选择。
 *
 * @param repository 番剧仓库。
 * @param bgmId Bangumi 条目 id。
 * @param onBack 返回上一页。
 * @param onOpenRules 打开播放源规则页。
 * @param onPlay 选定播放线路后进入播放页。
 * @param modifier 页面布局修饰符。
 * @param viewModel 详情状态持有者；默认按条目 id 创建。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnimeDetailScreen(
    repository: AnimeRepository,
    bgmId: Long,
    onBack: () -> Unit,
    onOpenRules: () -> Unit,
    onPlay: (AnimePlayRequest) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AnimeDetailViewModel = viewModel(
        key = "anime_detail_$bgmId",
        factory = AnimeDetailViewModel.factory(repository, bgmId),
    ),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.onDismissMessage()
    }
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            BilumeTopAppBar(
                title = "番剧详情",
                onNavigationClick = onBack,
                navigationContentDescription = "返回",
                actions = {
                    BilumeIconButton(
                        icon = BilumeIcons.Tune,
                        contentDescription = "播放源规则",
                        onClick = onOpenRules,
                    )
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
            when (val phase = state.detailPhase) {
                AnimeDetailPhase.Loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    BilumeLoading()
                }

                is AnimeDetailPhase.Error -> DetailErrorContent(
                    message = phase.message,
                    onRetry = viewModel::retryDetail,
                    onBack = onBack,
                )

                is AnimeDetailPhase.Success -> DetailLoadedContent(
                    detail = phase.detail,
                    isFollowed = state.isFollowed,
                    followedEpisodeLabel = state.followedEpisodeLabel,
                    onToggleFollow = viewModel::toggleFollow,
                    onEpisodeClick = viewModel::onEpisodeClick,
                )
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
                onSelectOption = { option ->
                    viewModel.selectOption(option)?.let(onPlay)
                },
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
private fun DetailErrorContent(
    message: String,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            BilumeStateMessage(
                state = BilumeState.Error(
                    title = "番剧详情加载失败",
                    description = message,
                    canRetry = true,
                ),
                onRetry = onRetry,
            )
        }
        TextButton(
            onClick = onBack,
            modifier = Modifier.padding(bottom = 24.dp),
        ) {
            Text("返回")
        }
    }
}

@Composable
private fun DetailLoadedContent(
    detail: app.bilume.core.model.AnimeSubjectDetail,
    isFollowed: Boolean,
    followedEpisodeLabel: String,
    onToggleFollow: () -> Unit,
    onEpisodeClick: (AnimeEpisode) -> Unit,
) {
    val widthClass = currentBilumeWidthClass
    val horizontalPadding = widthClass.horizontalPadding
    val subject = detail.subject
    val episodes = detail.episodes
    LazyColumn(
        modifier = Modifier
            .widthIn(max = DetailContentMaxWidth)
            .fillMaxWidth()
            .fillMaxHeight(),
        contentPadding = PaddingValues(bottom = 40.dp),
    ) {
        item(key = "header") {
            DetailHeader(
                subject = subject,
                horizontalPadding = horizontalPadding,
            )
        }
        item(key = "follow") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
                    .padding(top = 16.dp),
            ) {
                if (isFollowed) {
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
                        icon = BilumeIcons.FavoriteBorder,
                        modifier = Modifier.widthIn(min = 120.dp),
                    )
                }
                if (followedEpisodeLabel.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "看到 $followedEpisodeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (subject.summary.isNotBlank()) {
            item(key = "summary") {
                DetailSummarySection(
                    subjectId = subject.id,
                    summary = subject.summary.trim(),
                    horizontalPadding = horizontalPadding,
                )
            }
        }
        item(key = "episodes_header") {
            val countLabel = subject.totalEpisodes?.takeIf { it > 0 }?.let { "共 $it 话" }
                ?: episodes.size.takeIf { it > 0 }?.let { "共 $it 话" }
            DetailSectionHeader(
                title = "剧集",
                trailing = countLabel,
                modifier = Modifier.padding(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = 24.dp,
                    bottom = 8.dp,
                ),
            )
        }
        if (episodes.isEmpty()) {
            item(key = "episodes_empty") {
                Text(
                    text = "暂无剧集信息",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding, vertical = 24.dp),
                )
            }
        } else {
            items(episodes, key = { it.id }) { episode ->
                EpisodeRow(
                    episode = episode,
                    onClick = { onEpisodeClick(episode) },
                    modifier = Modifier
                        .padding(horizontal = horizontalPadding)
                        .padding(vertical = 2.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailHeader(
    subject: AnimeSubject,
    horizontalPadding: Dp,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .padding(top = 8.dp),
    ) {
        AnimeCover(
            url = subject.coverUrl,
            contentDescription = "${subject.displayTitle()}封面",
            modifier = Modifier.size(108.dp, 152.dp),
            shape = RoundedCornerShape(12.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = subject.displayTitle(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val original = subject.originalName()
            if (subject.nameCn.isNotBlank() && original.isNotEmpty() && original != subject.nameCn.trim()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = original,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            val rating = formatAnimeRating(subject.rating)
            if (rating != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BilumeIcon(
                        icon = BilumeIcons.Star,
                        contentDescription = null,
                        size = 16.dp,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = rating,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val rank = subject.rank?.takeIf { it > 0 }
                    if (rank != null) {
                        Text(
                            text = " · Bangumi #$rank",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(
                    text = "暂无评分",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val tags = subject.tags
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(4)
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tags.forEach { tag ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "外部番剧 · Bangumi",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DetailSummarySection(
    subjectId: Long,
    summary: String,
    horizontalPadding: Dp,
) {
    var expanded by rememberSaveable(subjectId) { mutableStateOf(false) }
    var hasOverflow by remember(summary) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
    ) {
        SectionHeader(
            title = "简介",
            modifier = Modifier.padding(horizontal = horizontalPadding),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = summary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded) hasOverflow = result.hasVisualOverflow
            },
            modifier = Modifier.padding(horizontal = horizontalPadding),
        )
        if (hasOverflow || expanded) {
            TextButton(
                onClick = { expanded = !expanded },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.padding(horizontal = horizontalPadding - 12.dp),
            ) {
                Text(if (expanded) "收起" else "展开")
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: AnimeEpisode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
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
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(12.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = animeEpisodeBadge(episode),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = animeEpisodeDisplayTitle(episode),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOf(episode.airDate.trim(), episode.duration.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString(" · ")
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
            Spacer(Modifier.width(8.dp))
            BilumeIcon(
                icon = BilumeIcons.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DetailSectionHeader(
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

/** 播放源候选的列表 key：同一地址与标题可能重复出现，加入唯一序号避免 Lazy 列表撞 key。 */
internal fun animeSourceOptionKey(index: Int, option: RulePlayOption): String =
    "$index|${option.pageUrl}|${option.chapterTitle}"

/** 播放源弹层的剧集副标题：标题为空或与标签重复时只显示标签，避免出现“第1话 · 第1话”。 */
internal fun animeSourceSheetSubtitle(episodeLabel: String, episodeTitle: String): String {
    val normalizedLabel = episodeLabel.filterNot { it.isWhitespace() }
    val normalizedTitle = episodeTitle.filterNot { it.isWhitespace() }
    if (normalizedTitle.isEmpty() || normalizedTitle == normalizedLabel) return episodeLabel
    return "$episodeLabel · $episodeTitle"
}

@Composable
private fun AnimeSourceSheet(
    sheet: SourceSheetState,
    onSelectRule: (AnimeRule) -> Unit,
    onSelectOption: (RulePlayOption) -> Unit,
    onBackToRules: () -> Unit,
    onRetry: () -> Unit,
    onOpenRules: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = SheetContentMaxWidth)
                .fillMaxWidth()
                .imePadding()
                .heightIn(max = 600.dp),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 32.dp),
        ) {
            item(key = "sheet_header") {
                Column {
                    Text(
                        text = "选择播放源",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = animeSourceSheetSubtitle(sheet.episodeLabel, animeEpisodeDisplayTitle(sheet.episode)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item(key = "sheet_header_gap") { Spacer(Modifier.height(16.dp)) }
            when (val step = sheet.step) {
                is SourceSheetStep.PickRule -> {
                    if (step.rules.isEmpty()) {
                        item(key = "pick_empty") {
                            NoRulesContent(onOpenRules = onOpenRules)
                        }
                    } else {
                        item(key = "pick_hint") {
                            Text(
                                text = "选择一个规则源查找这一集",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        items(step.rules, key = { "rule_${it.id}" }) { rule ->
                            RuleRow(rule = rule, onClick = { onSelectRule(rule) })
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }

                is SourceSheetStep.Loading -> {
                    item(key = "loading") {
                        SheetLoadingContent(rule = step.rule)
                    }
                }

                is SourceSheetStep.Options -> {
                    item(key = "options_hint") {
                        Text(
                            text = "匹配到：${step.matchedTitle}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    itemsIndexed(
                        items = step.options,
                        key = { index, option -> animeSourceOptionKey(index, option) },
                    ) { _, option ->
                        OptionRow(option = option, onClick = { onSelectOption(option) })
                        Spacer(Modifier.height(4.dp))
                    }
                    item(key = "options_back") {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onBackToRules) {
                            Text("换一个规则")
                        }
                    }
                }

                is SourceSheetStep.Empty -> {
                    item(key = "empty") {
                        SheetEmptyContent(
                            rule = step.rule,
                            onBackToRules = onBackToRules,
                            onOpenRules = onOpenRules,
                        )
                    }
                }

                is SourceSheetStep.Error -> {
                    item(key = "error") {
                        SheetErrorContent(
                            rule = step.rule,
                            message = step.message,
                            onRetry = onRetry,
                            onBackToRules = onBackToRules,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NoRulesContent(onOpenRules: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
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
                icon = BilumeIcons.Tune,
                contentDescription = null,
                size = 28.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "还没有可用的播放源",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "导入一条 Kazumi 规则后即可选择片源",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        BilumeButton(
            text = "管理播放源",
            onClick = onOpenRules,
            modifier = Modifier.widthIn(min = 160.dp),
        )
    }
}

@Composable
private fun RuleRow(
    rule: AnimeRule,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rule.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildList {
                    if (rule.version.isNotBlank()) add("v${rule.version.trim()}")
                    if (rule.author.isNotBlank()) add(rule.author.trim())
                }.joinToString(" ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            BilumeIcon(
                icon = BilumeIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SheetLoadingContent(rule: AnimeRule) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BilumeLoading()
        Spacer(Modifier.height(16.dp))
        Text(
            text = "正在查找剧集…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = rule.name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun OptionRow(
    option: RulePlayOption,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = option.chapterTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "线路：${option.roadName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            BilumeIcon(
                icon = BilumeIcons.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SheetEmptyContent(
    rule: AnimeRule,
    onBackToRules: () -> Unit,
    onOpenRules: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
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
                icon = BilumeIcons.Info,
                contentDescription = null,
                size = 28.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "没有找到匹配的剧集",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "这个规则可能没有收录该番剧，或集数命名不同",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = rule.name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        BilumeButton(
            text = "换一个规则",
            onClick = onBackToRules,
            modifier = Modifier.widthIn(min = 160.dp),
        )
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onOpenRules) {
            Text("管理播放源")
        }
    }
}

@Composable
private fun SheetErrorContent(
    rule: AnimeRule,
    message: String,
    onRetry: () -> Unit,
    onBackToRules: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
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
                icon = BilumeIcons.Warning,
                contentDescription = null,
                size = 28.dp,
                tint = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "查找失败",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = rule.name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        BilumeButton(
            text = "重试",
            onClick = onRetry,
            modifier = Modifier.widthIn(min = 160.dp),
        )
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onBackToRules) {
            Text("换一个规则")
        }
    }
}
