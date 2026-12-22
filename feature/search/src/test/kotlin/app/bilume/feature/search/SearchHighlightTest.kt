package app.bilume.feature.search

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class SearchHighlightTest {

    @Test
    fun `sanitize strips html tags and decodes entities`() {
        val raw = "<em class=\"keyword\">Kotlin</em> &amp; Compose <script>alert(1)</script>"
        assertEquals("Kotlin & Compose alert(1)", sanitizeSearchText(raw))
    }

    @Test
    fun `sanitize keeps plain comparison text`() {
        assertEquals("a < b", sanitizeSearchText("a < b"))
        assertEquals("", sanitizeSearchText(""))
    }

    @Test
    fun `highlight matches case-insensitively and keeps order`() {
        val segments = highlightSegments("Kotlin 教程与 kotlin", "kotlin")
        assertEquals(
            listOf(
                HighlightSegment("Kotlin", highlighted = true),
                HighlightSegment(" 教程与 ", highlighted = false),
                HighlightSegment("kotlin", highlighted = true),
            ),
            segments,
        )
    }

    @Test
    fun `highlight treats regex metacharacters literally`() {
        val segments = highlightSegments("选项 (x) 与 x", "(x)")
        assertEquals(
            listOf(
                HighlightSegment("选项 ", highlighted = false),
                HighlightSegment("(x)", highlighted = true),
                HighlightSegment(" 与 x", highlighted = false),
            ),
            segments,
        )
    }

    @Test
    fun `highlight with blank keyword returns single plain segment`() {
        assertEquals(
            listOf(HighlightSegment("Kotlin 教程", highlighted = false)),
            highlightSegments("Kotlin 教程", "   "),
        )
        assertTrue(highlightSegments("", "kotlin").isEmpty())
    }

    @Test
    fun `highlight sanitizes html tags out of keyword before matching`() {
        val segments = highlightSegments("Kotlin 教程", "<b>Kotlin</b>")
        assertEquals(
            listOf(
                HighlightSegment("Kotlin", highlighted = true),
                HighlightSegment(" 教程", highlighted = false),
            ),
            segments,
        )
    }
}
