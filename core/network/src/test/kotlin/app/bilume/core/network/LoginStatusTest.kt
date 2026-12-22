package app.bilume.core.network

import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoginStatusTest {
    private fun obj(json: String): JsonObject = BiliJson.parseToJsonElement(json) as JsonObject

    @Test
    fun `qr poll status codes map to scanning states`() {
        val notScanned = parseQrPoll(obj("""{"code":86101,"message":"未扫码"}"""))
        assertEquals(QrPollStatus.NotScanned, notScanned.status)
        assertEquals(86101, notScanned.code)
        assertNull(notScanned.url)
        assertNull(notScanned.refreshToken)

        val scanned = parseQrPoll(obj("""{"code":86090,"message":"已扫码未确认"}"""))
        assertEquals(QrPollStatus.Scanned, scanned.status)
        assertEquals(86090, scanned.code)

        val expired = parseQrPoll(obj("""{"code":86038,"message":"二维码已失效"}"""))
        assertEquals(QrPollStatus.Expired, expired.status)
        assertEquals(86038, expired.code)

        val success = parseQrPoll(
            obj(
                """
                {"code":0,"message":"","url":"https://passport.biligame.com/x/passport-login/web/crossDomain?DedeUserID=1",
                 "refresh_token":"refresh-fixture","timestamp":1700000000}
                """.trimIndent(),
            ),
        )
        assertEquals(QrPollStatus.Success, success.status)
        assertEquals(0, success.code)
        assertEquals("https://passport.biligame.com/x/passport-login/web/crossDomain?DedeUserID=1", success.url)
        assertEquals("refresh-fixture", success.refreshToken)
        assertEquals(1_700_000_000L, success.timestamp)

        assertEquals(QrPollStatus.Unknown, parseQrPoll(obj("""{"code":12345,"message":"future"}""")).status)
        assertEquals(QrPollStatus.Unknown, parseQrPoll(null).status)
    }

    @Test
    fun `login result status distinguishes success and risk challenge`() {
        val ok = parseLoginResult(obj("""{"status":0,"message":"","url":"https://www.bilibili.com","refresh_token":"rt","timestamp":1700000001}"""))
        assertTrue(ok.isSuccess)
        assertFalse(ok.requiresRiskChallenge)
        assertEquals("https://www.bilibili.com", ok.url)
        assertEquals("rt", ok.refreshToken)
        assertEquals(1_700_000_001L, ok.timestamp)

        val risk = parseLoginResult(obj("""{"status":2,"message":"需要验证","url":"https://passport.bilibili.com/h5/protect"}"""))
        assertEquals(2, risk.status)
        assertFalse(risk.isSuccess)
        assertTrue(risk.requiresRiskChallenge)
        assertNull(risk.refreshToken)

        val empty = parseLoginResult(null)
        assertEquals(0, empty.status)
        assertTrue(empty.isSuccess)
        assertNull(empty.url)
    }

    @Test
    fun `captcha password key and sms countries parse`() {
        val captcha = parseCaptchaInfo(
            obj("""{"type":"geetest","token":"token-fixture","geetest":{"gt":"gt-fixture","challenge":"challenge-fixture"}}"""),
        )
        assertEquals("geetest", captcha.type)
        assertEquals("token-fixture", captcha.token)
        assertEquals("gt-fixture", captcha.geetest.gt)
        assertEquals("challenge-fixture", captcha.geetest.challenge)

        val key = parsePasswordKey(obj("""{"hash":"salt-hash","key":"-----BEGIN PUBLIC KEY-----\nMIIB\n-----END PUBLIC KEY-----"}"""))
        assertEquals("salt-hash", key.hash)
        assertTrue(key.key.contains("BEGIN PUBLIC KEY"))

        val countries = parseSmsCountries(
            obj(
                """
                {"common":[{"id":1,"cname":"中国大陆","country_id":"86"}],
                 "others":[{"id":2,"cname":"中国香港","country_id":"852"},{"id":3,"cname":"美国","country_id":1}]}
                """.trimIndent(),
            ),
        )
        assertEquals(1, countries.common.size)
        assertEquals("中国大陆", countries.common[0].cname)
        assertEquals("86", countries.common[0].countryId)
        assertEquals(2, countries.others.size)
        assertEquals("852", countries.others[0].countryId)
        assertEquals("1", countries.others[1].countryId)
    }

    @Test
    fun `risk control responses and cookie refresh info parse`() {
        val captcha = parseRiskCaptcha(
            obj(
                """
                {"recaptcha_type":"geetest","recaptcha_token":"recaptcha-fixture",
                 "gee_gt":"gt","gee_challenge":"challenge","unknown":1}
                """.trimIndent(),
            ),
        )
        assertEquals("geetest", captcha.recaptchaType)
        assertEquals("recaptcha-fixture", captcha.recaptchaToken)
        assertEquals("gt", captcha.gt)
        assertEquals("challenge", captcha.challenge)

        assertEquals("0", parseRiskTelVerify(obj("""{"code":0}""")).code)
        assertEquals("123456", parseRiskTelVerify(obj("""{"code":123456}""")).code)

        val info = parseCookieRefreshInfo(
            obj(
                """
                {"refresh":true,"timestamp":1700001111,"refresh_csrf":"rcsrf","refresh_token":"rtoken",
                 "unknown":true}
                """.trimIndent(),
            ),
        )
        assertTrue(info.refresh)
        assertEquals(1_700_001_111L, info.timestamp)
        assertEquals("rcsrf", info.refreshCsrf)
        assertEquals("rtoken", info.refreshToken)

        val noRefresh = parseCookieRefreshInfo(obj("""{"refresh":false}"""))
        assertFalse(noRefresh.refresh)
        assertNull(noRefresh.timestamp)
        assertNull(noRefresh.refreshCsrf)
    }

    @Test
    fun `geetest seccode defaults to validate with suffix`() {
        val result = GeetestResult(token = "t", challenge = "c", validate = "v")
        assertEquals("v|jordan", result.seccode)
        assertEquals("custom", GeetestResult(token = "t", challenge = "c", validate = "v", seccode = "custom").seccode)
        assertEquals("main_web", ProtocolConfig.LOGIN_SOURCE_WEB)
        assertEquals("main_mini", ProtocolConfig.LOGIN_SOURCE_MINI)
    }
}
