package app.bilume.navigation

import app.bilume.core.common.AppResult
import app.bilume.core.data.pgc.PgcRepository
import app.bilume.core.model.PgcSeason
import app.bilume.core.model.UnifiedAnimeCard
import app.bilume.core.navigation.AnimeEmbyDetailRoute
import app.bilume.core.navigation.AnimeEmbyPlayerRoute
import app.bilume.core.navigation.AnimePlayerRoute
import app.bilume.core.navigation.AnimeUnifiedDetailRoute
import app.bilume.core.navigation.BilumeRoute
import app.bilume.core.navigation.LoginRoute
import app.bilume.core.navigation.MessageThreadRoute
import app.bilume.core.navigation.NavigationDestination
import app.bilume.core.navigation.RouteCodec
import app.bilume.core.navigation.VideoRoute
import app.bilume.feature.bangumi.AnimePlayRequest
import app.bilume.feature.bangumi.EmbyPlayTarget

internal val BVID_PATTERN = Regex("^BV[0-9A-Za-z]{10}$")

/** Returns a validated [VideoRoute] or null when the bvid or page is not usable. */
internal fun safeVideoRoute(
    bvid: String,
    cid: Long? = null,
    page: Int = 1,
): VideoRoute? {
    if (!BVID_PATTERN.matches(bvid)) return null
    val normalizedCid = cid?.takeIf { it > 0L }
    val normalizedPage = page.takeIf { it >= 1 } ?: 1
    return runCatching {
        VideoRoute(bvid = bvid, cid = normalizedCid, page = normalizedPage)
    }.getOrNull()
}

/**
 * Converts the message screen's string session id into the current [MessageThreadRoute] type.
 * Returns null when the id cannot be represented without losing information.
 */
internal fun messageThreadRoute(sessionId: String?): MessageThreadRoute? {
    val trimmed = sessionId?.trim().orEmpty()
    if (trimmed.isEmpty()) return MessageThreadRoute(sessionId = null)
    return runCatching { MessageThreadRoute(sessionId = trimmed) }.getOrNull()
}

/** Maps the anime detail play request onto the player destination without dropping a field. */
internal fun animePlayerRoute(request: AnimePlayRequest): AnimePlayerRoute = AnimePlayerRoute(
    subjectId = request.subjectId,
    subjectTitle = request.subjectTitle,
    episodeLabel = request.episodeLabel,
    episodeSort = request.episodeSort,
    ruleId = request.ruleId,
    ruleName = request.ruleName,
    matchedTitle = request.matchedTitle,
    chapterTitle = request.chapterTitle,
    pageUrl = request.pageUrl,
)

/** 把 Emby 条目回调中的 seriesId 规范化为可编码的路由；无效值时返回 null。 */
internal fun embyDetailRoute(seriesId: String): AnimeEmbyDetailRoute? {
    val trimmed = seriesId.trim()
    if (trimmed.isEmpty()) return null
    return runCatching { AnimeEmbyDetailRoute(seriesId = trimmed) }.getOrNull()
}

/** 把统一番剧卡片映射为统一详情路由；标题为空时使用占位名，无法编码的字段直接丢弃。 */
internal fun animeUnifiedDetailRoute(card: UnifiedAnimeCard): AnimeUnifiedDetailRoute? {
    val subject = card.subject
    val title = subject.nameCn.trim()
        .ifBlank { subject.name.trim() }
        .ifBlank { "未命名番剧" }
        .take(120)
    val embySeriesId = card.embySeriesId?.trim()
        ?.takeIf { it.isNotEmpty() && it.length <= 128 && it.none { ch -> ch.isWhitespace() || ch.isISOControl() } }
    return runCatching {
        AnimeUnifiedDetailRoute(
            title = title,
            year = card.year,
            bgmId = card.bgmId?.takeIf { it > 0L },
            biliSeasonId = card.biliSeasonId?.takeIf { it > 0L },
            embySeriesId = embySeriesId,
        )
    }.getOrNull()
}

/** 把 Emby 详情页选中的剧集目标映射为播放路由，不携带请求头或凭证。 */
internal fun animeEmbyPlayerRoute(target: EmbyPlayTarget): AnimeEmbyPlayerRoute = AnimeEmbyPlayerRoute(
    subjectId = target.subjectId,
    subjectTitle = target.subjectTitle,
    episodeLabel = target.episodeLabel,
    episodeSort = target.episodeSort,
    seriesId = target.seriesId,
    episodeExternalId = target.episodeExternalId,
    container = target.container,
)

/** Builds a safe `returnTo` value for [LoginRoute] from the current top route. */
internal fun loginReturnTo(route: BilumeRoute?): String? = when (route) {
    null, is LoginRoute -> null
    else -> if (NavigationDestination.fromRoute(route) != null) {
        route.routeKey
    } else {
        runCatching { RouteCodec.encode(route) }.getOrNull()
    }
}

/**
 * Resolves the clicked PGC episode to its published bvid. Returns null when the season cannot be
 * fetched or the episode has no usable bvid, so the caller can show a safe hint instead of
 * inventing a video.
 */
internal suspend fun resolveEpisodeVideoRoute(
    repository: PgcRepository,
    seasonId: Long?,
    epId: Long,
): VideoRoute? {
    if (epId <= 0L) return null
    val season = when (val result = repository.season(seasonId = seasonId, epId = epId)) {
        is AppResult.Success -> result.value
        is AppResult.Failure -> return null
    }
    val episode = season.findEpisode(epId) ?: return null
    val bvid = episode.bvid?.takeIf { it.isNotBlank() } ?: return null
    return safeVideoRoute(
        bvid = bvid,
        cid = episode.cid.takeIf { it > 0L },
        page = 1,
    )
}

private fun PgcSeason.findEpisode(epId: Long) =
    episodes.firstOrNull { it.epId == epId }
        ?: sections.asSequence().flatMap { it.episodes.asSequence() }.firstOrNull { it.epId == epId }
