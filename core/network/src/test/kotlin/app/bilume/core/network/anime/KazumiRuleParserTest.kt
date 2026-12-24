package app.bilume.core.network.anime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class KazumiRuleParserTest {
    private val libvioRule = """
        {
          "api": "1",
          "type": "anime",
          "name": "LIBVIO",
          "version": "1.0.0",
          "author": "libvio-maintainer",
          "muliSources": true,
          "useWebview": true,
          "usePost": false,
          "baseURL": "https://www.libvio.me",
          "searchURL": "https://www.libvio.me/search/-------------.html?wd=@keyword",
          "searchList": "//div[1]/ul//li",
          "searchName": "//div/a/@title",
          "searchResult": "//div/a/@href",
          "chapterRoads": "//div[@class='playlist']",
          "chapterResult": "//a",
          "referer": "https://www.libvio.me/",
          "userAgent": "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36"
        }
    """.trimIndent()

    @Test
    fun `parses libvio rule summary fields`() {
        val rule = KazumiRuleParser.parse(libvioRule).getOrThrow()

        assertEquals("LIBVIO", rule.name)
        assertEquals("1.0.0", rule.version)
        assertEquals("libvio-maintainer", rule.author)
        assertEquals("https://www.libvio.me", rule.baseUrl)
        assertEquals("https://www.libvio.me/search/-------------.html?wd=@keyword", rule.searchUrl)
        assertEquals("https://www.libvio.me/", rule.referer)
        assertEquals("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36", rule.userAgent)
        assertFalse(rule.usePost)
        assertTrue(rule.useWebview)
        assertEquals("//div[1]/ul//li", rule.searchList)
        assertEquals("//div/a/@title", rule.searchName)
        assertEquals("//div/a/@href", rule.searchResult)
        assertEquals("//div[@class='playlist']", rule.chapterRoads)
        assertEquals("//a", rule.chapterResult)
    }

    @Test
    fun `accepts user field as author and useWebView spelling`() {
        val rule = KazumiRuleParser.parse(
            """
            {
              "name": "Variant",
              "user": "alice",
              "useWebView": true,
              "usePost": true,
              "searchURL": "https://example.com/search?wd=@keyword",
              "searchList": "//li",
              "searchName": "//a",
              "searchResult": "//a/@href",
              "chapterResult": "//a"
            }
            """.trimIndent(),
        ).getOrThrow()

        assertEquals("alice", rule.author)
        assertTrue(rule.useWebview)
        assertTrue(rule.usePost)
        assertEquals("", rule.version)
        assertEquals("", rule.referer)
        assertEquals("", rule.userAgent)
        assertEquals("", rule.chapterRoads)
    }

    @Test
    fun `author takes precedence over user field`() {
        val rule = KazumiRuleParser.parse(
            """
            {
              "name": "Precedence",
              "author": "primary",
              "user": "legacy",
              "searchURL": "https://example.com/search?wd=@keyword",
              "searchList": "//li",
              "searchName": "//a",
              "searchResult": "//a/@href",
              "chapterResult": "//a"
            }
            """.trimIndent(),
        ).getOrThrow()

        assertEquals("primary", rule.author)
    }

    @Test
    fun `derives base url from search url when baseURL is blank or absent`() {
        val rule = KazumiRuleParser.parse(
            """
            {
              "name": "Derived",
              "baseURL": "   ",
              "searchURL": "https://example.com:8443/vodsearch?wd=@keyword",
              "searchList": "//li",
              "searchName": "//a",
              "searchResult": "//a/@href",
              "chapterResult": "//a"
            }
            """.trimIndent(),
        ).getOrThrow()

        assertEquals("https://example.com:8443/", rule.baseUrl)
    }

    @Test
    fun `missing required fields fail with the field name`() {
        val requiredFields = listOf(
            "name" to """"name": "x",""",
            "searchURL" to """"searchURL": "https://example.com/search?wd=@keyword",""",
            "searchList" to """"searchList": "//li",""",
            "searchName" to """"searchName": "//a",""",
            "searchResult" to """"searchResult": "//a/@href",""",
            "chapterResult" to """"chapterResult": "//a",""",
        )
        val baseFields = mapOf(
            "name" to """"name": "x"""",
            "searchURL" to """"searchURL": "https://example.com/search?wd=@keyword"""",
            "searchList" to """"searchList": "//li"""",
            "searchName" to """"searchName": "//a"""",
            "searchResult" to """"searchResult": "//a/@href"""",
            "chapterResult" to """"chapterResult": "//a"""",
        )

        for ((missingField, _) in requiredFields) {
            val body = baseFields.filterKeys { it != missingField }.values.joinToString(",")
            val result = KazumiRuleParser.parse("{$body}")

            val error = assertIs<IllegalArgumentException>(result.exceptionOrNull())
            assertEquals("规则缺少字段: $missingField", error.message)
        }
    }

    @Test
    fun `blank required fields fail with the field name`() {
        val result = KazumiRuleParser.parse(
            """
            {
              "name": "Blank",
              "searchURL": "https://example.com/search?wd=@keyword",
              "searchList": "   ",
              "searchName": "//a",
              "searchResult": "//a/@href",
              "chapterResult": "//a"
            }
            """.trimIndent(),
        )

        val error = assertIs<IllegalArgumentException>(result.exceptionOrNull())
        assertEquals("规则缺少字段: searchList", error.message)
    }

    @Test
    fun `invalid json fails with illegal argument exception`() {
        val result = KazumiRuleParser.parse("{not-json")

        assertTrue(result.isFailure)
        assertIs<IllegalArgumentException>(result.exceptionOrNull())
    }
}
