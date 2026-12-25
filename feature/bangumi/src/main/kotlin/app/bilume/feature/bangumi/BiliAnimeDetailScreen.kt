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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeSpacing
import app.bilume.core.designsystem.BilumeState
import app.bilume.core.designsystem.BilumeStateMessage
import app.bilume.core.designsystem.BilumeWidthClass
import app.bilume.core.designsystem.currentBilumeContentWidthClass
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail

/**
 * B 站番剧详情页：展示简介与正片剧集，点击可用剧集直接进入现有播放器。
 *
 * 本页不提供 Bangumi 追番与规则选源；缺少 bvid 或 cid 的剧集置灰并说明原因。
 *
 * @param repository 番剧仓库。
 * @param seasonId B 站 season id。
 * @param onBack 返回回调。
 * @param onPlay 点击可播放剧集回调，参数为 bvid 与 cid。
 * @param modifier 页面布局修饰符。
 * @param viewModel 详情状态持有者；默认按仓库与 seasonId 创建。
 */
@Composable
fun BiliAnimeDetailScreen(
    repository: AnimeRepository,
    seasonId: Long,
    onBack: () -> Unit,
    onPlay: (String, Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BiliAnimeDetailViewModel = viewModel(
        factory = BiliAnimeDetailViewModel.factory(repository, seasonId),
    ),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BiliAnimeDetailContent(
        state = state,
        onBack = onBack,
        onPlay = onPlay,
        onRetry = viewModel::retryDetail,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BiliAnimeDetailContent(
    state: BiliAnimeDetailUiState,
    onBack: () -> Unit,
    onPlay: (String, Long) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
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
                title = (state.detailPhase as? BiliAnimeDetailPhase.Success)?.detail?.subject?.displayTitle() ?: "番剧详情",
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
            contentAlignment = Alignment.TopCenter,
        ) {
            when (val phase = state.detailPhase) {
                BiliAnimeDetailPhase.Loading -> BilumeStateMessage(
                    state = BilumeState.Loading,
                    modifier = Modifier.fillMaxSize(),
                )

                is BiliAnimeDetailPhase.Error -> BilumeStateMessage(
                    state = BilumeState.Error(
                        title = "番剧详情加载失败",
                        description = phase.message,
                        canRetry = true,
                    ),
                    onRetry = onRetry,
                    modifier = Modifier.fillMaxSize(),
                )

                is BiliAnimeDetailPhase.Success -> BiliAnimeDetailBody(
                    detail = phase.detail,
                    widthClass = widthClass,
                    onPlay = onPlay,
                )
            }
        }
    }
}

@Composable
private fun BiliAnimeDetailBody(
    detail: AnimeSubjectDetail,
    widthClass: BilumeWidthClass,
    onPlay: (String, Long) -> Unit,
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
        item(key = "bili-header", contentType = "header") {
            AnimeDetailHeader(subject = subject, compact = widthClass == BilumeWidthClass.Compact)
        }
        val summary = subject.summary.trim()
        if (summary.isNotEmpty()) {
            item(key = "bili-summary", contentType = "summary") {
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
        item(key = "bili-episodes-header", contentType = "header") {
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
            item(key = "bili-no-episodes", contentType = "empty") {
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
            if (hasUnplayable) {
                item(key = "bili-unplayable-note", contentType = "note") {
                    Text(
                        text = "部分剧集暂无可用播放地址，已置灰显示。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(episodes, key = { it.id }, contentType = { "episode" }) { episode ->
                AnimeDetailEpisodeRow(
                    label = biliEpisodeLabel(episode),
                    secondaryTitle = episode.titleCn.trim(),
                    meta = biliEpisodeMeta(episode),
                    playable = episode.playable,
                    loading = false,
                    onClick = { onPlay(episode.bvid, episode.cid) },
                )
            }
        }
    }
}

internal fun biliSubjectInfoLine(subject: AnimeSubject): String = buildList {
    formatAnimeRating(subject.rating)?.let { add("$it 分") }
    subject.indexShow.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
    if (isEmpty()) {
        subject.totalEpisodes?.takeIf { it > 0 }?.let { add("全 $it 话") }
    }
}.joinToString(" · ")

internal fun biliEpisodeLabel(episode: AnimeEpisode): String {
    val raw = episode.title.trim()
    val number = raw.toIntOrNull()
    return when {
        number != null && number > 0 -> "第${number}话"
        raw.isNotEmpty() -> raw
        else -> "第${episode.sort.toInt().coerceAtLeast(1)}话"
    }
}

internal fun biliEpisodeMeta(episode: AnimeEpisode): String = listOf(
    episode.duration.trim(),
    episode.airDate.trim(),
    episode.badge.trim(),
).filter { it.isNotEmpty() }.joinToString(" · ")
