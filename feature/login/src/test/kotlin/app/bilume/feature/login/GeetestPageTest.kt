package app.bilume.feature.login

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GeetestPageTest {
    @Test
    fun `escape js string literal neutralizes script closing and line separators`() {
        val raw = "a\"b\\c\n\r\t</script>&\u2028\u2029\u0001"
        val escaped = escapeJsStringLiteral(raw)

        assertTrue(escaped.startsWith("\""))
        assertTrue(escaped.endsWith("\""))
        assertFalse(escaped.contains("</script>"))
        assertTrue(escaped.contains("\\u003c/script\\u003e"))
        assertTrue(escaped.contains("\\\""))
        assertTrue(escaped.contains("\\\\"))
        assertTrue(escaped.contains("\\n"))
        assertTrue(escaped.contains("\\r"))
        assertTrue(escaped.contains("\\t"))
        assertTrue(escaped.contains("\\u0026"))
        assertTrue(escaped.contains("\\u2028"))
        assertTrue(escaped.contains("\\u2029"))
        assertTrue(escaped.contains("\\u0001"))
    }

    @Test
    fun `geetest html loads fixed fullpage script and embeds escaped config`() {
        val config = """{"gt":"gt","challenge":"ch","fullpage":"/x","note":"</script><script>alert(1)</script>"}"""
        val html = buildGeetestHtml(config)

        assertTrue(html.contains("https://static.geetest.com/static/js/fullpage.0.0.0.js"))
        assertTrue(html.contains("JSON.parse("))
        assertTrue(html.contains("window.$GEETEST_BRIDGE_NAME"))
        assertTrue(html.contains("window.Geetest"))
        assertTrue(html.contains("onReady"))
        assertTrue(html.contains("captchaObj.verify()"))
        assertTrue(html.contains("onSuccess"))
        assertTrue(html.contains("getValidate"))
        assertTrue(html.contains("onCaptchaSuccess"))
        assertTrue(html.contains("onError"))
        assertTrue(html.contains("onCaptchaError"))
        assertTrue(html.contains("onClose"))
        assertTrue(html.contains("onCaptchaClose"))
        assertFalse(html.contains("alert(1)</script>"))
        assertTrue(html.contains("alert(1)\\u003c/script\\u003e"))
    }

    @Test
    fun `allowed geetest navigation is limited to https whitelisted hosts`() {
        assertTrue(isAllowedGeetestUrl("https://static.geetest.com/static/js/fullpage.0.0.0.js"))
        assertTrue(isAllowedGeetestUrl("https://api.geetest.com/gettype.php?gt=1"))
        assertTrue(isAllowedGeetestUrl("https://geetest.com/"))
        assertTrue(isAllowedGeetestUrl("https://x.geevisit.com/path"))
        assertTrue(isAllowedGeetestUrl("https://www.bilibili.com/"))

        assertFalse(isAllowedGeetestUrl("http://static.geetest.com/static/js/fullpage.0.0.0.js"))
        assertFalse(isAllowedGeetestUrl("https://evilgeetest.com/"))
        assertFalse(isAllowedGeetestUrl("https://geetest.com.evil.example/"))
        assertFalse(isAllowedGeetestUrl("https://www.bilibili.com.evil.example/"))
        assertFalse(isAllowedGeetestUrl("https://bilibili.com/"))
        assertFalse(isAllowedGeetestUrl("https://evil.example/"))
        assertFalse(isAllowedGeetestUrl("javascript:alert(1)"))
        assertFalse(isAllowedGeetestUrl("file:///etc/hosts"))
        assertFalse(isAllowedGeetestUrl("not a url"))
    }

    @Test
    fun `captcha result max length constant is 2048`() {
        assertEquals(2048, CAPTCHA_RESULT_MAX_LENGTH)
    }
}
