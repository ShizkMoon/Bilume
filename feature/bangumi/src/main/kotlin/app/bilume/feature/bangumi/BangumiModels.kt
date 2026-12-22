package app.bilume.feature.bangumi

import androidx.compose.runtime.Immutable
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.model.PgcEpisode
import app.bilume.core.model.PgcSeason
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.UiNextAction
import app.bilume.core.ui.toUiMessage
import java.util.Locale

/**
 * 番剧接口门禁文案（T26 契约冻结前）。
 *
 * 门禁错误只显示这段固定文案，不透出内部异常、路径或服务端 message。
 */
internal const val PGC_GATE_MESSAGE: String = "T26 契约未冻结，端点未启用"
internal const val PGC_GATE_TITLE: String = "番剧接口待校验，暂不可用"
internal const val PGC_GATE_DESCRIPTION: String = "稍后重试，或先到搜索页查找其他番剧"
internal const val PGC_EMPTY_TITLE: String = "还没有追番"
internal const val PGC_EMPTY_DESCRIPTION: String = "时间表接口待校验；去搜索页找到番剧并追番后会显示在这里"
internal const val PGC_DEGRADED_LABEL: String = "时间表接口待校验，当前展示已配置剧集"

/** 番剧列表条目；[seasonId] 是点击进入详情时唯一使用的标识。 */
@Immutable
data class BangumiItemUi(
    val seasonId: Long,
    val title: String,
    val episodeLabel: String?,
    val statusLabel: String?,
)

/** 番剧页内容状态。 */
@Immutable
sealed interface BangumiContent {
    data object Loading : BangumiContent

    data object GateUnavailable : BangumiContent

    data object Empty : BangumiContent

    data class Error(val message: UiMessage) : BangumiContent

    data class Seasons(val items: List<BangumiItemUi>) : BangumiContent
}

/** 番剧页 UI 状态；下拉刷新失败时保留旧列表并通过 [refreshError] 提示。 */
@Immutable
data class BangumiUiState(
    val content: BangumiContent = BangumiContent.Loading,
    val isRefreshing: Boolean = false,
    val refreshError: UiMessage? = null,
)

/** 单个剧集条目。 */
@Immutable
data class BangumiEpisodeUi(
    val epId: Long,
    val title: String,
    val badge: String?,
    val selected: Boolean,
)

/** 剧集分组（正片/PV/OP&ED 等，标题缺失时使用“剧集”）。 */
@Immutable
data class BangumiEpisodeGroupUi(
    val key: String,
    val title: String,
    val episodes: List<BangumiEpisodeUi>,
)

/** 详情页展示数据；不直接持有 core:model 对象。 */
@Immutable
data class BangumiDetailUi(
    val seasonId: Long,
    val title: String,
    val ratingText: String?,
    val statusLabel: String?,
    val totalLabel: String?,
    val summary: String,
    val groups: List<BangumiEpisodeGroupUi>,
)

/** 番剧详情内容状态。 */
@Immutable
sealed interface BangumiDetailContent {
    data object Loading : BangumiDetailContent

    data object GateUnavailable : BangumiDetailContent

    data object Empty : BangumiDetailContent

    data class Error(val message: UiMessage) : BangumiDetailContent

    data class Loaded(val detail: BangumiDetailUi) : BangumiDetailContent
}

/** 番剧详情 UI 状态。 */
@Immutable
data class BangumiDetailUiState(
    val content: BangumiDetailContent = BangumiDetailContent.Loading,
)

/**
 * 判断错误是否为 T26 番剧门禁。
 *
 * 未配置 season 时 `PgcRepository.season()` 会返回参数校验失败；门禁期间同样归入门禁态，
 * 避免把未配置列表显示成程序错误。
 */
internal fun AppError.isPgcGate(): Boolean =
    (this is AppError.Api && code == -1 && kind == ApiErrorKind.Unknown && message == PGC_GATE_MESSAGE) ||
        (this is AppError.Unknown && cause is IllegalArgumentException)

/** 把番剧错误映射成用户文案：门禁错误使用固定文案，其余交由 core:ui 统一映射。 */
internal fun AppError.toPgcUiMessage(): UiMessage = when {
    this is AppError.Api && code == -1 && kind == ApiErrorKind.Unknown && message == PGC_GATE_MESSAGE ->
        UiMessage(
            title = PGC_GATE_TITLE,
            description = PGC_GATE_DESCRIPTION,
            canRetry = true,
            nextAction = UiNextAction.Retry,
        )

    this is AppError.Unknown && cause is IllegalArgumentException ->
        UiMessage(
            title = PGC_GATE_TITLE,
            description = PGC_GATE_DESCRIPTION,
            canRetry = true,
            nextAction = UiNextAction.Retry,
        )

    else -> toUiMessage()
}

/**
 * 把 [PgcSeason] 映射为列表条目；缺少标题时返回 null，不伪造番剧。
 *
 * @param requestedId 请求使用的 seasonId；响应缺少 seasonId 时作为点击标识兜底。
 */
internal fun PgcSeason.toBangumiItemUi(requestedId: Long): BangumiItemUi? {
    val title = title.trim()
    if (title.isEmpty()) return null
    val id = seasonId.takeIf { it > 0L } ?: requestedId
    if (id <= 0L) return null
    val count = total.coerceAtLeast(0)
    val episodeLabel = when {
        count <= 0 -> null
        isFinish -> "全 $count 集"
        else -> "共 $count 集"
    }
    val statusLabel = if (count > 0) if (isFinish) "已完结" else "连载中" else null
    return BangumiItemUi(
        seasonId = id,
        title = title,
        episodeLabel = episodeLabel,
        statusLabel = statusLabel,
    )
}

/**
 * 把 [PgcSeason] 映射为详情 UI。
 *
 * 有分组时按分组展示（过滤无效 epId 并按 epId 去重）；分组为空时降级为 season 主剧集列表；
 * 没有标题、没有 seasonId 且没有任何剧集时返回 null，由调用方显示空态。
 */
internal fun PgcSeason.toBangumiDetailUi(selectedEpId: Long?): BangumiDetailUi? {
    val cleanTitle = title.trim()
    val id = seasonId.coerceAtLeast(0L)
    val sectionGroups = sections
        .filter { section -> section.episodes.any { it.epId > 0L } }
        .map { section ->
            BangumiEpisodeGroupUi(
                key = "section-${section.type}-${section.title}",
                title = section.title.trim().ifBlank { "剧集" },
                episodes = section.episodes.toEpisodeUis(selectedEpId),
            )
        }
        .filter { it.episodes.isNotEmpty() }
        .distinctBy { it.key }
    val groups: List<BangumiEpisodeGroupUi> = when {
        sectionGroups.isNotEmpty() -> sectionGroups
        episodes.any { it.epId > 0L } -> listOf(
            BangumiEpisodeGroupUi(
                key = "main",
                title = "正片",
                episodes = episodes.toEpisodeUis(selectedEpId),
            ),
        )
        else -> emptyList()
    }
    if (id <= 0L && cleanTitle.isEmpty() && groups.isEmpty() && summary.isBlank()) return null
    val count = total.coerceAtLeast(0)
    return BangumiDetailUi(
        seasonId = id,
        title = cleanTitle.ifBlank { "番剧详情" },
        ratingText = rating?.takeIf { it > 0.0 }?.let { String.format(Locale.ROOT, "评分 %.1f", it) },
        statusLabel = if (count > 0) if (isFinish) "已完结" else "连载中" else null,
        totalLabel = if (count > 0) (if (isFinish) "全 $count 集" else "共 $count 集") else null,
        summary = summary.trim(),
        groups = groups,
    )
}

private fun List<PgcEpisode>.toEpisodeUis(selectedEpId: Long?): List<BangumiEpisodeUi> =
    filter { it.epId > 0L }
        .distinctBy { it.epId }
        .map { episode ->
            BangumiEpisodeUi(
                epId = episode.epId,
                title = episode.title.trim()
                    .ifBlank { episode.longTitle.trim() }
                    .ifBlank { "未命名剧集" },
                badge = episode.badge?.trim()?.takeIf { it.isNotEmpty() },
                selected = selectedEpId != null && episode.epId == selectedEpId,
            )
        }
