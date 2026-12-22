package app.bilume.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RichTextTest {
    @Test
    fun `plain text without links stays one segment`() {
        assertEquals(
            listOf(RichTextSegment.Plain("普通文本，没有链接。")),
            parseRichText("普通文本，没有链接。"),
        )
    }

    @Test
    fun `http and https links are highlighted with surrounding text`() {
        val segments = parseRichText("看 https://b23.tv/abc 和 http://example.com/path 结束")
        assertEquals(
            listOf(
                RichTextSegment.Plain("看 "),
                RichTextSegment.Link("https://b23.tv/abc", "https://b23.tv/abc"),
                RichTextSegment.Plain(" 和 "),
                RichTextSegment.Link("http://example.com/path", "http://example.com/path"),
                RichTextSegment.Plain(" 结束"),
            ),
            segments,
        )
    }

    @Test
    fun `non http schemes are not links`() {
        val input = "javascript:alert(1) file:///etc/passwd ftp://example.com/a data:text/html,x"
        assertEquals(listOf(RichTextSegment.Plain(input)), parseRichText(input))
    }

    @Test
    fun `trailing punctuation and unbalanced closing bracket stay in plain text`() {
        val segments = parseRichText("见 (https://example.com/a), 以及 https://example.com/b.")
        assertEquals(
            listOf(
                RichTextSegment.Plain("见 ("),
                RichTextSegment.Link("https://example.com/a", "https://example.com/a"),
                RichTextSegment.Plain("), 以及 "),
                RichTextSegment.Link("https://example.com/b", "https://example.com/b"),
                RichTextSegment.Plain("."),
            ),
            segments,
        )
    }

    @Test
    fun `balanced parentheses stay inside the link`() {
        val segments = parseRichText("见 https://example.com/a_(b) 结束")
        assertEquals(
            listOf(
                RichTextSegment.Plain("见 "),
                RichTextSegment.Link("https://example.com/a_(b)", "https://example.com/a_(b)"),
                RichTextSegment.Plain(" 结束"),
            ),
            segments,
        )
    }

    @Test
    fun `cjk punctuation stops a link and stays plain`() {
        val segments = parseRichText("链接https://b23.tv/abc，下集见。")
        assertEquals(
            listOf(
                RichTextSegment.Plain("链接"),
                RichTextSegment.Link("https://b23.tv/abc", "https://b23.tv/abc"),
                RichTextSegment.Plain("，下集见。"),
            ),
            segments,
        )
    }

    @Test
    fun `newlines are preserved in plain text`() {
        val segments = parseRichText("第一行\n第二行 https://example.com/a\n第三行")
        assertEquals(
            listOf(
                RichTextSegment.Plain("第一行\n第二行 "),
                RichTextSegment.Link("https://example.com/a", "https://example.com/a"),
                RichTextSegment.Plain("\n第三行"),
            ),
            segments,
        )
    }

    @Test
    fun `empty input yields no segments`() {
        assertEquals(emptyList<RichTextSegment>(), parseRichText(""))
    }

    @Test
    fun `sanitize accepts only http and https`() {
        assertEquals("https://example.com/a", sanitizeLinkUrl("https://example.com/a"))
        assertEquals("http://example.com/a", sanitizeLinkUrl("http://example.com/a"))
        assertNull(sanitizeLinkUrl("javascript:alert(1)"))
        assertNull(sanitizeLinkUrl("file:///etc/passwd"))
        assertNull(sanitizeLinkUrl("ftp://example.com/a"))
        assertNull(sanitizeLinkUrl(""))
        assertNull(sanitizeLinkUrl("   "))
        assertNull(sanitizeLinkUrl("https://"))
        assertNull(sanitizeLinkUrl("http:///path"))
    }

    @Test
    fun `sanitize trims punctuation and normalizes scheme case`() {
        assertEquals("https://Example.com/a", sanitizeLinkUrl("  HTTPS://Example.com/a). "))
        assertEquals("https://example.com/a", sanitizeLinkUrl("https://example.com/a。"))
    }

    @Test
    fun `sanitize rejects credentials and whitespace`() {
        assertNull(sanitizeLinkUrl("https://user:pass@example.com/a"))
        assertNull(sanitizeLinkUrl("https://example.com/a b"))
        assertNull(sanitizeLinkUrl("https://example.com/\npath"))
        assertNull(sanitizeLinkUrl("https://example.com/<script>"))
        assertNull(sanitizeLinkUrl("https://example.com/a\"b"))
        assertNull(sanitizeLinkUrl("https://example.com/" + "a".repeat(2100)))
    }
}
