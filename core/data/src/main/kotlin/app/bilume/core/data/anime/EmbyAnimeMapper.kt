package app.bilume.core.data.anime

import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.model.AnimeEpisode
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.AnimeSubjectDetail
import app.bilume.core.model.AnimeSubjectPage
import app.bilume.core.network.anime.EmbyEpisode
import app.bilume.core.network.anime.EmbySeries
import app.bilume.core.network.anime.EmbySeriesPage
import app.bilume.core.network.anime.EmbyUrls
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max

/** Emby 条目到统一番剧模型的映射；不可用字段保持空值，不编造。 */
internal object EmbyAnimeMapper {
    fun toSubject(series: EmbySeries, config: EmbyConfig): AnimeSubject = AnimeSubject(
        id = stableEmbyId("emby-series", series.id),
        name = series.name,
        nameCn = "",
        summary = series.overview,
        coverUrl = EmbyUrls.coverUrl(
            baseUrl = config.baseUrl,
            itemId = series.id,
            apiKey = config.apiKey,
            imageTag = series.imageTag,
        ),
        rating = series.communityRating,
        tags = series.genres,
        source = AnimeSource.EMBY,
        externalId = series.id,
    )

    fun toSubjectPage(
        page: EmbySeriesPage,
        pageNumber: Int,
        config: EmbyConfig,
    ): AnimeSubjectPage = AnimeSubjectPage(
        items = page.items.map { toSubject(it, config) },
        page = pageNumber,
        hasNext = page.hasMore,
    )

    fun toDetail(
        series: EmbySeries,
        episodes: List<EmbyEpisode>,
        config: EmbyConfig,
    ): AnimeSubjectDetail {
        val subject = toSubject(series, config)
        val mappedEpisodes = episodes.map { episode ->
            AnimeEpisode(
                id = stableEmbyId("emby-episode", episode.id),
                subjectId = subject.id,
                sort = episode.episodeNumber?.toDouble() ?: 0.0,
                title = episode.name,
                titleCn = "",
                duration = formatDuration(episode.durationMs),
                description = episode.overview,
                externalId = episode.id,
                container = episode.container,
            )
        }
        return AnimeSubjectDetail(subject = subject, episodes = mappedEpisodes)
    }
}

internal fun isEmbyHls(container: String, episodeExternalId: String): Boolean {
    val normalizedContainer = container.trim().lowercase(Locale.ROOT)
    if (normalizedContainer == "m3u8" || normalizedContainer == "hls" || normalizedContainer.endsWith(".m3u8")) {
        return true
    }
    val normalizedId = episodeExternalId.substringBefore('?').trim().lowercase(Locale.ROOT)
    return normalizedId.endsWith(".m3u8")
}

internal fun stableEmbyId(prefix: String, externalId: String): Long {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest("$prefix:$externalId".toByteArray(Charsets.UTF_8))
    var value = 0L
    for (index in 0 until 8) {
        value = (value shl 8) or (digest[index].toLong() and 0xFFL)
    }
    return max(1L, value and Long.MAX_VALUE)
}

private fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
