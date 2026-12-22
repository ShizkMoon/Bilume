package app.bilume.navigation

import app.bilume.core.common.AppResult
import app.bilume.core.data.pgc.PgcRepository
import app.bilume.core.model.PgcSeason
import app.bilume.core.navigation.BilumeRoute
import app.bilume.core.navigation.LoginRoute
import app.bilume.core.navigation.MessageThreadRoute
import app.bilume.core.navigation.NavigationDestination
import app.bilume.core.navigation.RouteCodec
import app.bilume.core.navigation.VideoRoute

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
