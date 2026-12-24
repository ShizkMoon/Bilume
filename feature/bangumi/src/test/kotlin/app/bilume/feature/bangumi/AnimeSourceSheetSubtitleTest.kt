package app.bilume.feature.bangumi

import app.bilume.core.data.anime.RulePlayOption
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class AnimeSourceSheetSubtitleTest {
    @Test
    fun `duplicate source options keep unique keys by index`() {
        val option = RulePlayOption(
            ruleId = "rule",
            ruleName = "规则",
            matchedTitle = "标题",
            roadName = "线路",
            chapterTitle = "第1话",
            pageUrl = "https://example.test/1",
        )

        assertEquals(
            "0|https://example.test/1|第1话",
            animeSourceOptionKey(0, option),
        )
        assertNotEquals(
            animeSourceOptionKey(0, option),
            animeSourceOptionKey(1, option),
        )
    }

    @Test
    fun `blank or repeated episode title shows label only`() {
        assertEquals("第1话", animeSourceSheetSubtitle("第1话", ""))
        assertEquals("第1话", animeSourceSheetSubtitle("第1话", "   "))
        assertEquals("第1话", animeSourceSheetSubtitle("第1话", "第1话"))
        assertEquals("第1话", animeSourceSheetSubtitle("第1话", " 第 1 话 "))
        assertEquals("第 1 话", animeSourceSheetSubtitle("第 1 话", "第1话"))
    }

    @Test
    fun `distinct episode title appends with separator`() {
        assertEquals("第1话 · 开始", animeSourceSheetSubtitle("第1话", "开始"))
    }

    @Test
    fun `episode with number-only title does not repeat label`() {
        val episode = testAnimeEpisode(1, sort = 1.0, title = "第1话")
        val label = animeEpisodeLabel(episode)
        val title = animeEpisodeDisplayTitle(episode)
        assertEquals("第1话", animeSourceSheetSubtitle(label, title))
    }

    @Test
    fun `episode with prefixed title keeps distinct suffix`() {
        val episode = testAnimeEpisode(2, sort = 1.0, title = "第1话 开始")
        val label = animeEpisodeLabel(episode)
        val title = animeEpisodeDisplayTitle(episode)
        assertEquals("第1话 · 开始", animeSourceSheetSubtitle(label, title))
    }
}
