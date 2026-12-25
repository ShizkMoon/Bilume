package app.bilume.core.data.anime

import app.bilume.core.model.AnimeSubject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeTitleMatcherTest {

    @Test
    fun normalizeTitle_keepsLettersDigitsAndDropsSpacingPunctuation() {
        assertEquals("葬送的芙莉莲", normalizeTitle(" 葬送的芙莉莲！ "))
        assertEquals("frierenseason2", normalizeTitle("Frieren Season 2"))
        assertEquals("rezero2ndseason", normalizeTitle("Re:Zero - 2nd Season"))
        assertEquals("", normalizeTitle("  ·— "))
    }

    @Test
    fun titleSimilarity_prefersExactMatchAndHandlesContainmentAndDice() {
        assertEquals(1.0, titleSimilarity("葬送的芙莉莲", "葬送的芙莉莲"), 0.0)
        assertEquals(0.0, titleSimilarity("", "葬送的芙莉莲"), 0.0)
        val contained = titleSimilarity("芙莉莲", "葬送的芙莉莲")
        assertEquals(0.8 + 0.2 * (3.0 / 6.0), contained, 1e-9)
        val longerQuery = titleSimilarity("葬送的芙莉莲", "芙莉莲")
        assertEquals(0.65 + 0.2 * (3.0 / 6.0), longerQuery, 1e-9)
        val partial = titleSimilarity("葬送的芙莉莲", "葬送的花")
        assertEquals(true, partial in 0.0..0.86)
        assertEquals(0.0, titleSimilarity("ab", "xy"), 0.0)
    }

    @Test
    fun bestMatch_requiresThresholdAndRespectsYearTolerance() {
        val older = subject(id = 1, title = "葬送的芙莉莲", airDate = "2023-09-29")
        val sequel = subject(id = 2, title = "葬送的芙莉莲 第二季", airDate = "2026-01-01")
        val candidates = listOf(older, sequel)

        assertSame(older, bestMatch("葬送的芙莉莲", candidates, queryYear = 2024))
        assertSame(older, bestMatch("葬送的芙莉莲", candidates, queryYear = 2022))
        assertNull(bestMatch("葬送的芙莉莲", candidates, queryYear = 2025))
        assertNull(bestMatch("完全不相关的标题", candidates))
        assertNull(bestMatch(" ", candidates))
    }

    @Test
    fun bestMatch_usesNameFallbackAndKeepsFirstOnTie() {
        val noCn = subject(id = 10, title = "", name = "Sousou no Frieren")
        val noCnDuplicate = subject(id = 11, title = "", name = "Sousou no Frieren")
        val candidates = listOf(noCn, noCnDuplicate)
        assertSame(noCn, bestMatch("Sousou no Frieren", candidates))
        assertSame(noCnDuplicate, bestMatch("sousounofrieren", candidates.drop(1)))
        assertEquals(2023, AnimeTitleMatcher.extractYear("2023-09-29"))
        assertNull(AnimeTitleMatcher.extractYear("未知"))
    }

    @Test
    fun anonymousOverload_allowsCustomTitleAndYearExtraction() {
        data class Candidate(val label: String, val year: Int?)

        val candidates = listOf(
            Candidate("葬送的芙莉莲", 2023),
            Candidate("葬送的芙莉莲 第二季", 2026),
        )
        val matched = bestMatch(
            query = "葬送的芙莉莲",
            candidates = candidates,
            titleOf = { it.label },
            yearOf = { it.year },
            queryYear = 2023,
        )
        assertEquals("葬送的芙莉莲", matched?.label)
    }

    @Test
    fun titlesMatch_normalizesOrdinalSeasonsToTheSameSignature() {
        assertTrue(AnimeTitleMatcher.titlesMatch("Frieren 1st Season", "Frieren Season 1"))
        assertTrue(AnimeTitleMatcher.titlesMatch("葬送的芙莉莲 1st Season", "葬送的芙莉莲 第一季"))
        assertTrue(AnimeTitleMatcher.titlesMatch("Sousou no Frieren 2nd Season", "Sousou no Frieren Season 2"))
        assertFalse(AnimeTitleMatcher.titlesMatch("Frieren 1st Season", "Frieren 2nd Season"))
    }

    @Test
    fun titlesMatch_editionDescriptorsUseWordBoundaries() {
        assertTrue(AnimeTitleMatcher.titlesMatch("Frieren OVA", "Frieren OVA"))
        assertTrue(AnimeTitleMatcher.titlesMatch("Frieren Movie", "Frieren Movie"))
        assertFalse(AnimeTitleMatcher.titlesMatch("Nova", "Nova OVA"))
        assertFalse(AnimeTitleMatcher.titlesMatch("Road", "Road OAD"))
        assertFalse(AnimeTitleMatcher.titlesMatch("Frieren OVA", "Frieren OAD"))
        assertFalse(AnimeTitleMatcher.titlesMatch("Frieren", "Frieren OVA"))
        assertFalse(AnimeTitleMatcher.titlesMatch("Frieren", "Frieren Movie"))
    }

    private fun subject(
        id: Long,
        title: String,
        airDate: String = "",
        name: String = "Test $id",
    ): AnimeSubject = AnimeSubject(
        id = id,
        name = name,
        nameCn = title,
        airDate = airDate,
    )
}
