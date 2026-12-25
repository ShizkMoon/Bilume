package app.bilume.feature.bangumi

import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeSource
import app.bilume.core.model.AnimeSubject
import app.bilume.core.model.UnifiedAnimeCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeCatalogAggregatorTest {

    @Test
    fun cardFromSubject_usesSourcePrefixedStableKeysAndIds() {
        val bangumi = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 7, source = AnimeSource.BANGUMI, title = "葬送的芙莉莲", airDate = "2023-09-29"),
        )
        val bili = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 7, source = AnimeSource.BILIBILI, title = "葬送的芙莉莲"),
        )
        val emby = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 7, source = AnimeSource.EMBY, title = "葬送的芙莉莲", externalId = "series-7"),
        )
        val embyFallback = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 9, source = AnimeSource.EMBY, title = "另一部", externalId = " "),
        )

        assertEquals("bgm:7", bangumi.key)
        assertEquals(7L, bangumi.bgmId)
        assertEquals(listOf(AnimeSource.BANGUMI), bangumi.sources)
        assertEquals(2023, bangumi.year)

        assertEquals("bili:7", bili.key)
        assertEquals(7L, bili.biliSeasonId)
        assertEquals(listOf(AnimeSource.BILIBILI), bili.sources)

        assertEquals("emby:series-7", emby.key)
        assertEquals("series-7", emby.embySeriesId)
        assertEquals(listOf(AnimeSource.EMBY), emby.sources)

        assertEquals("emby:9", embyFallback.key)
        assertEquals(null, embyFallback.embySeriesId)
    }

    @Test
    fun mergeCards_deduplicatesNormalizedTitleAndPrefersBangumiFieldOrder() {
        val bili = AnimeCatalogAggregator.cardFromSubject(
            subject(
                id = 21,
                source = AnimeSource.BILIBILI,
                title = "Re:ZERO 第二季",
                summary = "B站简介",
                rating = 7.0,
            ),
        )
        val bangumi = AnimeCatalogAggregator.cardFromSubject(
            subject(
                id = 11,
                source = AnimeSource.BANGUMI,
                title = "re zero 第二季",
                summary = "Bangumi 简介",
                rating = 8.6,
                airDate = "2020-07-08",
            ),
        )
        val emby = AnimeCatalogAggregator.cardFromSubject(
            subject(
                id = 51,
                source = AnimeSource.EMBY,
                title = "Re:ZERO 第二季",
                externalId = "series-51",
                rating = 9.0,
            ),
        )

        val merged = AnimeCatalogAggregator.mergeCards(listOf(bili, emby, bangumi))

        assertEquals(1, merged.size)
        val card = merged.single()
        assertEquals("bgm:11", card.key)
        assertEquals(AnimeSource.BANGUMI, card.subject.source)
        assertEquals("Bangumi 简介", card.subject.summary)
        assertEquals(8.6, card.subject.rating!!, 0.0)
        assertEquals(11L, card.bgmId)
        assertEquals(21L, card.biliSeasonId)
        assertEquals("series-51", card.embySeriesId)
        assertEquals(
            listOf(AnimeSource.BANGUMI, AnimeSource.BILIBILI, AnimeSource.EMBY),
            card.sources,
        )
        assertEquals(2020, card.year)
    }

    @Test
    fun mergeCards_keepsEntriesSeparateWhenYearGapExceedsTolerance() {
        val first = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 1, source = AnimeSource.BANGUMI, title = "葬送的芙莉莲", airDate = "2023-09-29"),
        )
        val second = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 2, source = AnimeSource.BILIBILI, title = "葬送的芙莉莲", airDate = "2025-01-01"),
        )
        val third = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 3, source = AnimeSource.EMBY, title = "葬送的芙莉莲", externalId = "s3"),
        )

        val merged = AnimeCatalogAggregator.mergeCards(listOf(first, second, third))

        assertEquals(2, merged.size)
        assertEquals("bgm:1", merged[0].key)
        assertEquals("bili:2", merged[1].key)
        // Emby 无年份，与先出现的同年份候选兼容后合并进第一组。
        assertEquals(listOf(AnimeSource.BANGUMI, AnimeSource.EMBY), merged[0].sources)
    }

    @Test
    fun mergeCards_doesNotMatchBelowThresholdAndKeepsSuffixLiteral() {
        val base = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 1, source = AnimeSource.BANGUMI, title = "葬送的芙莉莲", airDate = "2023-01-01"),
        )
        val different = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 2, source = AnimeSource.BILIBILI, title = "葬送的花园", airDate = "2023-06-01"),
        )
        val unrelated = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 3, source = AnimeSource.EMBY, title = "完全不同的作品", externalId = "s3"),
        )

        val merged = AnimeCatalogAggregator.mergeCards(listOf(base, different, unrelated))

        assertEquals(3, merged.size)
        assertEquals("bgm:1", merged[0].key)
        assertEquals("bili:2", merged[1].key)
        assertEquals("emby:s3", merged[2].key)
        assertEquals("葬送的芙莉莲剧场版", app.bilume.core.data.anime.normalizeTitle("葬送的芙莉莲 剧场版"))
        assertTrue(AnimeCatalogAggregator.MATCH_THRESHOLD == 0.86)
    }

    @Test
    fun mergeCards_preservesFirstAppearanceOrderForDistinctGroups() {
        val a = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 1, source = AnimeSource.BILIBILI, title = "第一组"),
        )
        val b = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 2, source = AnimeSource.EMBY, title = "第二组", externalId = "s2"),
        )
        val aAgain = AnimeCatalogAggregator.cardFromSubject(
            subject(id = 3, source = AnimeSource.BANGUMI, title = "第一组", airDate = "2024-01-01"),
        )

        val merged = AnimeCatalogAggregator.mergeCards(listOf(a, b, aAgain))

        assertEquals(listOf("bgm:3", "emby:s2"), merged.map { it.key })
        assertFalse(merged[0].sources.contains(AnimeSource.BILIBILI).not())
    }

    @Test
    fun cardsFromCalendar_prioritizesTodayAndDeduplicatesSubjectIds() {
        val monday = AnimeCalendarDay(
            weekday = 1,
            label = "周一",
            subjects = listOf(
                subject(id = 10, title = "周一作品", airWeekday = 1),
                subject(id = 11, title = "重复作品", airWeekday = 1),
            ),
        )
        val today = AnimeCalendarDay(
            weekday = 3,
            label = "周三",
            subjects = listOf(
                subject(id = 12, title = "今日作品", airWeekday = 3),
                subject(id = 11, title = "重复作品", airWeekday = 3),
            ),
        )

        val cards = AnimeCatalogAggregator.cardsFromCalendar(listOf(monday, today), todayWeekday = 3)

        assertEquals(listOf("bgm:12", "bgm:11", "bgm:10"), cards.map { it.key })
        assertEquals(3, cards.size)
    }

    @Test
    fun mergeCatalog_preservesExistingOrderAndCountsAddedItems() {
        val existing = listOf(
            AnimeCatalogAggregator.cardFromSubject(
                subject(id = 1, source = AnimeSource.BILIBILI, title = "已有作品"),
            ),
            AnimeCatalogAggregator.cardFromSubject(
                subject(id = 2, source = AnimeSource.EMBY, title = "已有第二部", externalId = "s2"),
            ),
        )
        val incoming = listOf(
            AnimeCatalogAggregator.cardFromSubject(
                subject(id = 3, source = AnimeSource.BANGUMI, title = "已有作品", airDate = "2024-01-01"),
            ),
            AnimeCatalogAggregator.cardFromSubject(
                subject(id = 4, source = AnimeSource.BILIBILI, title = "新作品"),
            ),
        )

        val result = AnimeCatalogAggregator.mergeCatalog(existing, incoming)

        assertEquals(3, result.items.size)
        assertEquals(1, result.addedCount)
        assertEquals("bgm:3", result.items[0].key)
        assertEquals(listOf(AnimeSource.BANGUMI, AnimeSource.BILIBILI), result.items[0].sources)
        assertEquals("emby:s2", result.items[1].key)
        assertEquals("bili:4", result.items[2].key)
    }

    @Test
    fun mergeCatalog_addedCountIsZeroForEmptyIncoming() {
        val existing = listOf(
            AnimeCatalogAggregator.cardFromSubject(
                subject(id = 1, source = AnimeSource.BANGUMI, title = "已有"),
            ),
        )
        val result = AnimeCatalogAggregator.mergeCatalog(existing, emptyList())
        assertEquals(existing, result.items)
        assertEquals(0, result.addedCount)
    }

    private fun subject(
        id: Long,
        title: String,
        source: AnimeSource = AnimeSource.BANGUMI,
        airDate: String = "",
        airWeekday: Int? = null,
        summary: String = "",
        rating: Double? = null,
        externalId: String = "",
    ): AnimeSubject = AnimeSubject(
        id = id,
        name = "Test $id",
        nameCn = title,
        summary = summary,
        rating = rating,
        airDate = airDate,
        airWeekday = airWeekday,
        source = source,
        externalId = externalId,
    )
}
