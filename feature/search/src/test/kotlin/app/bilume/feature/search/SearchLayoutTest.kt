package app.bilume.feature.search

import app.bilume.core.designsystem.BilumeIcons
import app.bilume.core.designsystem.BilumeWidthClass
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import org.junit.Test

class SearchLayoutTest {

    @Test
    fun `media result columns follow the five step width ladder`() {
        assertEquals(1, searchResultColumns(BilumeWidthClass.Compact, userResults = false))
        assertEquals(2, searchResultColumns(BilumeWidthClass.Medium, userResults = false))
        assertEquals(3, searchResultColumns(BilumeWidthClass.Expanded, userResults = false))
        assertEquals(4, searchResultColumns(BilumeWidthClass.Large, userResults = false))
        assertEquals(5, searchResultColumns(BilumeWidthClass.XL, userResults = false))
    }

    @Test
    fun `user results stay in one reading column`() {
        BilumeWidthClass.entries.forEach { widthClass ->
            assertEquals(1, searchResultColumns(widthClass, userResults = true))
        }
    }

    @Test
    fun `suggestion row icon differs from history icon and direct search keeps search icon`() {
        assertEquals(BilumeIcons.Search, SearchDirectLeadingIcon)
        assertEquals(BilumeIcons.Search, SearchSuggestionLeadingIcon)
        assertEquals(BilumeIcons.History, SearchHistoryLeadingIcon)
        assertNotEquals(SearchHistoryLeadingIcon, SearchSuggestionLeadingIcon)
    }
}
