package app.bilume.feature.bangumi

import app.bilume.core.data.anime.AnimeTitleMatcher
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.UnifiedAnimeCard

/**
 * 跨来源番剧目录的纯聚合规则。
 *
 * 合并时保留首次出现的位置，展示字段按 Bangumi > B 站 > Emby 选取，并保留所有来源 ID；
 * 标题归一化相同或相似度达到 [MATCH_THRESHOLD] 且年份相差不超过 1 年视为同一番剧。
 */
object AnimeCatalogAggregator {
    const val MATCH_THRESHOLD: Double = 0.86

    private val sourcePriority = mapOf(
        AnimeSource.BANGUMI to 0,
        AnimeSource.BILIBILI to 1,
        AnimeSource.EMBY to 2,
    )

    /** 页面加载更多后的合并结果；[addedCount] 为新页带来的新增条目数。 */
    data class MergeResult(
        val items: List<UnifiedAnimeCard>,
        val addedCount: Int,
    )

    fun cardFromSubject(subject: AnimeSubject): UnifiedAnimeCard {
        val source = subject.source
        val id = subject.id
        val externalId = subject.externalId.trim().takeIf { it.isNotEmpty() }
        val key = when (source) {
            AnimeSource.BANGUMI -> "bgm:$id"
            AnimeSource.BILIBILI -> "bili:$id"
            AnimeSource.EMBY -> "emby:${externalId ?: id}"
        }
        return UnifiedAnimeCard(
            key = key,
            subject = subject,
            bgmId = id.takeIf { source == AnimeSource.BANGUMI },
            biliSeasonId = id.takeIf { source == AnimeSource.BILIBILI },
            embySeriesId = externalId.takeIf { source == AnimeSource.EMBY },
            sources = listOf(source),
            year = AnimeTitleMatcher.extractYear(subject.airDate),
        )
    }

    fun cardsFromSubjects(subjects: List<AnimeSubject>): List<UnifiedAnimeCard> =
        mergeCards(subjects.map(::cardFromSubject))

    /** Bangumi 放送日历派生：今天所在分组优先，其余分组按接口顺序。 */
    fun cardsFromCalendar(days: List<AnimeCalendarDay>, todayWeekday: Int): List<UnifiedAnimeCard> {
        val ordered = days.sortedBy { day -> if (day.weekday == todayWeekday) 0 else 1 }
        val seenIds = HashSet<Long>()
        val cards = ArrayList<UnifiedAnimeCard>()
        for (day in ordered) {
            for (subject in day.subjects) {
                if (!seenIds.add(subject.id)) continue
                cards += cardFromSubject(subject)
            }
        }
        return mergeCards(cards)
    }

    fun mergeCards(cards: List<UnifiedAnimeCard>): List<UnifiedAnimeCard> {
        val groups = ArrayList<MutableList<UnifiedAnimeCard>>()
        for (card in cards) {
            val group = groups.firstOrNull { existing -> existing.any { matches(it, card) } }
            if (group != null) {
                group += card
            } else {
                groups += mutableListOf(card)
            }
        }
        return groups.map(::mergeGroup)
    }

    /** 将新页合并到已有目录，并返回新增数量；已有条目保持原顺序。 */
    fun mergeCatalog(
        existing: List<UnifiedAnimeCard>,
        incoming: List<UnifiedAnimeCard>,
    ): MergeResult {
        val combined = mergeCards(existing + incoming)
        return MergeResult(items = combined, addedCount = (combined.size - existing.size).coerceAtLeast(0))
    }

    private fun matches(first: UnifiedAnimeCard, second: UnifiedAnimeCard): Boolean {
        if (!AnimeTitleMatcher.yearsCompatible(first.year, second.year)) return false
        val firstTitles = titleCandidates(first.subject)
        val secondTitles = titleCandidates(second.subject)
        for (a in firstTitles) {
            for (b in secondTitles) {
                if (AnimeTitleMatcher.titlesMatch(a, b, MATCH_THRESHOLD)) return true
            }
        }
        return false
    }

    private fun mergeGroup(group: List<UnifiedAnimeCard>): UnifiedAnimeCard {
        val ordered = group.withIndex()
            .sortedWith(compareBy({ priorityOf(it.value) }, { it.index }))
            .map { it.value }
        val primary = ordered.first()
        val bgmId = ordered.firstNotNullOfOrNull { it.bgmId }
        val biliSeasonId = ordered.firstNotNullOfOrNull { it.biliSeasonId }
        val embySeriesId = ordered.firstNotNullOfOrNull { it.embySeriesId }
        val sources = ordered.asSequence()
            .flatMap { it.sources.asSequence().ifEmpty { sequenceOf(it.subject.source) } }
            .distinct()
            .sortedBy { priorityOf(it) }
            .toList()
        val key = when {
            bgmId != null -> "bgm:$bgmId"
            biliSeasonId != null -> "bili:$biliSeasonId"
            embySeriesId != null -> "emby:$embySeriesId"
            else -> primary.key
        }
        val year = ordered.firstNotNullOfOrNull { it.year }
            ?: AnimeTitleMatcher.extractYear(primary.subject.airDate)
        return UnifiedAnimeCard(
            key = key,
            subject = primary.subject,
            bgmId = bgmId,
            biliSeasonId = biliSeasonId,
            embySeriesId = embySeriesId,
            sources = sources,
            year = year,
        )
    }

    private fun titleCandidates(subject: AnimeSubject): List<String> {
        val primary = subject.nameCn.trim().ifBlank { subject.name.trim() }
        return if (primary.isEmpty()) emptyList() else listOf(primary)
    }

    private fun priorityOf(card: UnifiedAnimeCard): Int =
        priorityOf(card.subject.source)

    private fun priorityOf(source: AnimeSource): Int =
        sourcePriority[source] ?: Int.MAX_VALUE
}
