package app.bilume.feature.bangumi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSnackbarHost
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.currentBilumeContentWidthClass
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubjectDetail

/**
 * Emby 番剧详情页：展示简介、标签与剧集，点击可播放剧集先获取播放地址再进入直接播放页。
 *
 * @param repository 番剧仓库。
 * @param seriesId Emby series id。
 * @param onBack 返回回调。
 * @param onPlay 集数可播放且取得播放地址后回调。
 * @param modifier 页面布局修饰符。
 * @param viewModel 详情状态持有者；默认按仓库与 seriesId 创建。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmbyAnimeDetailScreen(
    repository: AnimeRepository,
    seriesId: String,
    onBack: () -> Unit,
    onPlay: (EmbyPlayTarget) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: EmbyAnimeDetailViewModel = viewModel(
        key = "emby_detail_$seriesId",
        factory = EmbyAnimeDetailViewModel.factory(repository, seriesId),
    ),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is EmbyDetailEffect.Play -> onPlay(effect.target)
            }
        }
    }
    val widthClass = currentBilumeContentWidthClass
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            AnimeDetailTopAppBar(
                title = (state.detailPhase as? EmbyAnimeDetailPhase.Success)?.detail?.subject?.displayTitle() ?: "番剧详情",
                onBack = onBack,
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { BilumeSnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            when (val phase = state.detailPhase) {
                EmbyAnimeDetailPhase.Loading -> BilumeStateMessage(
                    state = BilumeState.Loading,
                    modifier = Modifier.fillMaxSize(),
                )

                is EmbyAnimeDetailPhase.Error -> BilumeStateMessage(
                    state = BilumeState.Error(
                        title = "番剧详情加载失败",
                        description = phase.message,
                        canRetry = true,
                    ),
                    onRetry = viewModel::retryDetail,
                    modifier = Modifier.fillMaxSize(),
                )

                is EmbyAnimeDetailPhase.Success -> EmbyDetailBody(
                    detail = phase.detail,
                    playingEpisodeId = state.playingEpisodeId,
                    widthClass = widthClass,
                    onEpisodeClick = viewModel::onEpisodeClick,
                )
            }
        }
    }
}

@Composable
private fun EmbyDetailBody(
    detail: AnimeSubjectDetail,
    playingEpisodeId: String?,
    widthClass: BilumeWidthClass,
    onEpisodeClick: (AnimeEpisode) -> Unit,
) {
    val subject = detail.subject
    val episodes = detail.episodes
    val hasUnplayable = episodes.any { !it.playable }
    LazyColumn(
        modifier = Modifier
            .widthIn(max = 840.dp)
            .fillMaxSize()
            .padding(horizontal = widthClass.horizontalPadding),
        contentPadding = PaddingValues(vertical = BilumeSpacing.CardPadding),
        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.ListItemGap),
    ) {
        item(key = "emby-header", contentType = "header") {
            AnimeDetailHeader(subject = subject, compact = widthClass == BilumeWidthClass.Compact)
        }
        val summary = subject.summary.trim()
        if (summary.isNotEmpty()) {
            item(key = "emby-summary", contentType = "summary") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier.padding(BilumeSpacing.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(BilumeSpacing.CompactGap),
                    ) {
                        Text(
                            text = "简介",
                            style = MaterialTheme.typography.titleMediumEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        item(key = "emby-episodes-header", contentType = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "剧集",
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (episodes.isNotEmpty()) {
                    Text(
                        text = "共 ${episodes.size} 集",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (episodes.isEmpty()) {
            item(key = "emby-no-episodes", contentType = "empty") {
                BilumeStateMessage(
                    state = BilumeState.Empty(
                        title = "暂无可播放剧集",
                        description = "检查 Emby 媒体库是否有该剧集的视频文件",
                        icon = BilumeIcons.OndemandVideo,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            if (hasUnplayable) {
                item(key = "emby-unplayable-note", contentType = "note") {
                    Text(
                        text = "部分剧集缺少播放地址，已置灰显示。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(episodes, key = { it.id }, contentType = { "episode" }) { episode ->
                val label = animeEpisodeLabel(episode)
                AnimeDetailEpisodeRow(
                    label = label,
                    secondaryTitle = embyEpisodeSecondaryTitle(episode.title, episode.titleCn, label),
                    meta = biliEpisodeMeta(episode),
                    playable = episode.playable,
                    loading = playingEpisodeId != null && playingEpisodeId == episode.externalId,
                    onClick = { onEpisodeClick(episode) },
                )
            }
        }
    }
}

private fun embyEpisodeSecondaryTitle(title: String, titleCn: String, label: String): String {
    val raw = title.trim()
    val fallback = titleCn.trim()
    if (raw.isEmpty() || raw == label) return fallback
    if (label.isNotEmpty() && raw.startsWith(label)) {
        val rest = raw.removePrefix(label).trimStart(' ', '·', ':', '：', '-', '—', '、')
        if (rest.isNotEmpty()) return rest
    }
    return raw
}
