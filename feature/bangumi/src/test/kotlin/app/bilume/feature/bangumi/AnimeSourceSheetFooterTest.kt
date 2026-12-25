package app.bilume.feature.bangumi

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AnimeSourceSheetFooterTest {
    private val rule = testAnimeRule(id = "rule-1")

    @Test
    fun `pick rule without rules offers open rules in footer`() {
        val footer = animeSourceSheetFooter(SourceSheetStep.PickRule(emptyList()))

        assertEquals("管理播放源", footer?.primaryLabel)
        assertEquals(AnimeSourceSheetAction.OpenRules, footer?.primaryAction)
        assertNull(footer?.secondaryLabel)
        assertNull(footer?.secondaryAction)
    }

    @Test
    fun `pick rule with rules needs no footer`() {
        assertNull(animeSourceSheetFooter(SourceSheetStep.PickRule(listOf(rule))))
    }

    @Test
    fun `loading needs no footer`() {
        assertNull(animeSourceSheetFooter(SourceSheetStep.Loading(rule)))
    }

    @Test
    fun `options offers switching rule in footer`() {
        val footer = animeSourceSheetFooter(
            SourceSheetStep.Options(
                rule = rule,
                matchedTitle = "第1话",
                options = emptyList(),
            ),
        )

        assertEquals("换一个规则", footer?.primaryLabel)
        assertEquals(AnimeSourceSheetAction.BackToRules, footer?.primaryAction)
        assertNull(footer?.secondaryLabel)
    }

    @Test
    fun `empty offers switching rule and open rules in footer`() {
        val footer = animeSourceSheetFooter(SourceSheetStep.Empty(rule))

        assertEquals("换一个规则", footer?.primaryLabel)
        assertEquals(AnimeSourceSheetAction.BackToRules, footer?.primaryAction)
        assertEquals("管理播放源", footer?.secondaryLabel)
        assertEquals(AnimeSourceSheetAction.OpenRules, footer?.secondaryAction)
    }

    @Test
    fun `error offers retry and switching rule in footer`() {
        val footer = animeSourceSheetFooter(SourceSheetStep.Error(rule, "网络失败"))

        assertEquals("重试", footer?.primaryLabel)
        assertEquals(AnimeSourceSheetAction.Retry, footer?.primaryAction)
        assertEquals("换一个规则", footer?.secondaryLabel)
        assertEquals(AnimeSourceSheetAction.BackToRules, footer?.secondaryAction)
    }
}
