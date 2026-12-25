package app.bilume.core.network

import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GeetestConfigTest {
    private fun parseConfig(json: String): JsonObject =
        BiliJson.parseToJsonElement(parseGeetestClientConfig(json, "gt-fixture", "challenge-fixture").configJson) as JsonObject

    @Test
    fun `success jsonp config is unwrapped and normalized into compact json`() {
        val config = parseGeetestClientConfig(
            """({"status":"success","data":{"type":"fullpage","fullpage":"/static/js/fullpage.9.2.0-guwyxh.js","extra":1}})""",
            gt = "gt-fixture",
            challenge = "challenge-fixture",
        )

        val json = BiliJson.parseToJsonElement(config.configJson) as JsonObject
        assertEquals("fullpage", json.string("type"))
        assertEquals("/static/js/fullpage.9.2.0-guwyxh.js", json.string("fullpage"))
        assertEquals("1", json.string("extra"))
        assertEquals("gt-fixture", json.string("gt"))
        assertEquals("challenge-fixture", json.string("challenge"))
        assertEquals("false", json["offline"].toString())
        assertEquals("true", json["new_captcha"].toString())
        assertEquals("\"bind\"", json["product"].toString())
        assertEquals("\"100%\"", json["width"].toString())
        assertEquals("true", json["https"].toString())
        assertEquals("https://", json.string("protocol"))
        assertFalse(config.configJson.contains("\n"))
        assertFalse(config.configJson.contains(": "))
        assertFalse(config.configJson.contains(", "))
    }

    @Test
    fun `trailing semicolon and whitespace around jsonp are accepted`() {
        val json = parseConfig(
            """  ({"status":"success","data":{"fullpage":"/static/js/fullpage.0.0.0.js"}});  """,
        )
        assertEquals("/static/js/fullpage.0.0.0.js", json.string("fullpage"))
    }

    @Test
    fun `error status is rejected`() {
        val error = runCatching {
            parseGeetestClientConfig(
                """({"status":"error","data":{"fullpage":"/static/js/fullpage.0.0.0.js"}})""",
                "gt",
                "challenge",
            )
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertEquals("极验配置状态无效", error?.message)
    }

    @Test
    fun `missing data or fullpage is rejected`() {
        val noData = runCatching {
            parseGeetestClientConfig("""({"status":"success"})""", "gt", "challenge")
        }.exceptionOrNull()
        assertEquals("极验配置缺少 data", noData?.message)

        val noFullpage = runCatching {
            parseGeetestClientConfig("""({"status":"success","data":{"type":"fullpage"}})""", "gt", "challenge")
        }.exceptionOrNull()
        assertEquals("极验配置缺少 fullpage", noFullpage?.message)

        val blankFullpage = runCatching {
            parseGeetestClientConfig("""({"status":"success","data":{"fullpage":"  "}})""", "gt", "challenge")
        }.exceptionOrNull()
        assertEquals("极验配置缺少 fullpage", blankFullpage?.message)

        val dataNotObject = runCatching {
            parseGeetestClientConfig("""({"status":"success","data":"fullpage"})""", "gt", "challenge")
        }.exceptionOrNull()
        assertEquals("极验配置缺少 data", dataNotObject?.message)
    }

    @Test
    fun `non json and non jsonp bodies are rejected without echoing input`() {
        val raw = "raw-secret-body"
        val nonJson = runCatching {
            parseGeetestClientConfig("($raw)", "gt", "challenge")
        }.exceptionOrNull()
        assertTrue(nonJson is IllegalArgumentException)
        assertEquals("极验配置不是 JSON 对象", nonJson?.message)
        assertFalse(nonJson?.message.orEmpty().contains(raw))

        val notJsonp = runCatching {
            parseGeetestClientConfig("callback({\"status\":\"success\",\"data\":{\"fullpage\":\"x\"}})", "gt", "challenge")
        }.exceptionOrNull()
        assertEquals("极验配置不是 JSONP 包装", notJsonp?.message)

        val bareError = runCatching {
            parseGeetestClientConfig("""{"status":"error","error":"raw-bare-secret"}""", "gt", "challenge")
        }.exceptionOrNull()
        assertEquals("极验配置状态无效", bareError?.message)
        assertFalse(bareError?.message.orEmpty().contains("raw-bare-secret"))

        val jsonArray = runCatching {
            parseGeetestClientConfig("""([1,2,3])""", "gt", "challenge")
        }.exceptionOrNull()
        assertEquals("极验配置不是 JSON 对象", jsonArray?.message)
    }
}
