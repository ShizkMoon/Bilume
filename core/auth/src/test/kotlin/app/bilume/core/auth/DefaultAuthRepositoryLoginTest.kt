package app.bilume.core.auth

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.network.GeetestClientConfig
import app.bilume.core.network.LoginResult
import app.bilume.core.network.PasswordKey
import app.bilume.core.network.PasswordCrypto
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.RiskCaptcha
import app.bilume.core.network.RiskSmsSendResult
import app.bilume.core.network.RiskTelVerify
import app.bilume.core.network.SmsCountries
import app.bilume.core.network.SmsCountry
import app.bilume.core.network.SmsSendResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultAuthRepositoryLoginTest {
    private fun generateKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun publicKeyPem(keyPair: KeyPair): String {
        val encoded = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keyPair.public.encoded)
        return "-----BEGIN PUBLIC KEY-----\n$encoded\n-----END PUBLIC KEY-----\n"
    }

    @Test
    fun `native geetest solver returns Unsupported`() = runTest {
        val outcome = NativeGeetestSolver().solve(sampleCaptcha)
        val unsupported = assertIs<GeetestSolveResult.Unsupported>(outcome)
        assertTrue(unsupported.reason.contains("扫码"))
    }

    @Test
    fun `loginByPassword app flow ignores unavailable geetest solver`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.captchaResult = AppResult.Success(sampleCaptcha)
        harness.api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
        harness.api.appPasswordLoginHandler = {
            harness.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(LoginResult(status = 0, refreshToken = "app-refresh", accessToken = "app-access"))
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val result = harness.repository.loginByPassword(
            username = "13800000000",
            password = "pw-secret",
        )

        result.requireSuccess()
        assertEquals(0, harness.api.captchaCalls)
        assertEquals(0, harness.solver.calls)
        assertEquals(1, harness.api.passwordKeyCalls)
        assertTrue(harness.api.passwordLoginCalls.isEmpty())
        assertEquals("app-refresh", harness.sessionStore.stored?.refreshToken)
        assertEquals("app-access", harness.sessionStore.stored?.accessKey)
        assertEquals("h", harness.api.appPasswordLoginCalls.single().passwordKey?.hash)
    }

    @Test
    fun `loginByPassword app flow fetches fresh password key then persists session`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        val passwordKey = PasswordKey(hash = "hash-fixture", key = "pem-fixture")
        harness.api.passwordKeyResult = AppResult.Success(passwordKey)
        harness.api.appPasswordLoginHandler = {
            harness.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(LoginResult(status = 0, refreshToken = "pw-refresh"))
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val result = harness.repository.loginByPassword(
            username = "13800000000",
            password = "pw-secret",
            keep = true,
            goUrl = "https://www.bilibili.com",
        )

        val session = result.requireSuccess()
        assertEquals(AuthSession(1001L, "测试用户", "https://i0.hdslb.com/face.png"), session)
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)
        assertEquals(0, harness.api.captchaCalls)
        assertEquals(0, harness.solver.calls)
        assertEquals(1, harness.api.passwordKeyCalls)
        assertEquals(1, harness.api.navCalls)

        val call = harness.api.appPasswordLoginCalls.single()
        assertEquals("13800000000", call.username)
        assertEquals("pw-secret", call.password)
        assertEquals(passwordKey, call.passwordKey)
        assertTrue(harness.api.passwordLoginCalls.isEmpty())

        val stored = harness.sessionStore.stored
        assertEquals(1001L, stored?.mid)
        assertEquals("pw-refresh", stored?.refreshToken)
        assertEquals(listOf(sessionCookie()), stored?.cookies)
    }

    @Test
    fun `loginByPassword skips captcha when geetest is provided`() = runTest {
        val harness = AuthHarness(
            session = null,
            cookies = emptyList(),
            solverResult = GeetestSolveResult.Unsupported(),
        )
        harness.api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
        harness.api.passwordLoginHandler = {
            harness.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(LoginResult(status = 0))
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val result = harness.repository.loginByPassword(
            username = "user@example.com",
            password = "pw",
            geetest = sampleGeetest,
        )

        result.requireSuccess()
        assertEquals(0, harness.api.captchaCalls)
        assertEquals(0, harness.solver.calls)
        assertEquals(sampleGeetest, harness.api.passwordLoginCalls.single().geetest)
    }

    @Test
    fun `loginByPassword maps credential key and transport errors to typed errors`() = runTest {
        val cases = listOf(
            AppError.Api(-629, "账号或密码错误", ApiErrorKind.Unknown) to AuthErrorKind.InvalidCredentials,
            AppError.Api(-653, "用户名或密码不能为空", ApiErrorKind.Unknown) to AuthErrorKind.ParameterInvalid,
            AppError.Api(-662, "提交超时", ApiErrorKind.Unknown) to AuthErrorKind.SubmitTimeout,
            AppError.Api(-2100, "需验证手机号或邮箱", ApiErrorKind.Unknown) to AuthErrorKind.PhoneBindingRequired,
            AppError.Api(2400, "登录密钥错误", ApiErrorKind.Unknown) to AuthErrorKind.KeyError,
            AppError.Api(86000, "RSA 解密失败", ApiErrorKind.Unknown) to AuthErrorKind.KeyError,
            AppError.Api(2406, "极验服务出错", ApiErrorKind.Unknown) to AuthErrorKind.CaptchaServiceError,
            AppError.Api(-105, "验证码错误", ApiErrorKind.Unknown) to AuthErrorKind.CaptchaInvalid,
            AppError.Timeout to AuthErrorKind.Timeout,
            AppError.NetworkUnavailable to AuthErrorKind.Network,
        )
        cases.forEach { (apiError, expectedKind) ->
            val harness = AuthHarness(
                session = null,
                cookies = emptyList(),
                solverResult = GeetestSolveResult.Solved(sampleGeetest),
            )
            harness.api.captchaResult = AppResult.Success(sampleCaptcha)
            harness.api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
            harness.api.appPasswordLoginHandler = { AppResult.Failure(apiError) }

            val error = assertIs<AuthError.TypedError>(
                harness.repository.loginByPassword("13800000000", "pw").requireFailure(),
            )
            assertEquals(expectedKind, error.kind)
            assertEquals(apiError, error.error)
            assertNull(harness.sessionStore.stored)
        }

        val keyFailure = AuthHarness(
            session = null,
            cookies = emptyList(),
            solverResult = GeetestSolveResult.Solved(sampleGeetest),
        )
        keyFailure.api.captchaResult = AppResult.Success(sampleCaptcha)
        keyFailure.api.passwordKeyResult = AppResult.Failure(AppError.Api(2400, "登录密钥错误", ApiErrorKind.Unknown))
        val error = assertIs<AuthError.TypedError>(
            keyFailure.repository.loginByPassword("13800000000", "pw").requireFailure(),
        )
        assertEquals(AuthErrorKind.KeyError, error.kind)
        assertTrue(keyFailure.api.appPasswordLoginCalls.isEmpty())
    }

    @Test
    fun `loginByPassword risk challenge does not save session or pretend success`() = runTest {
        val harness = AuthHarness(
            session = null,
            cookies = emptyList(),
            solverResult = GeetestSolveResult.Solved(sampleGeetest),
        )
        harness.api.captchaResult = AppResult.Success(sampleCaptcha)
        harness.api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
        val riskUrl = "https://passport.bilibili.com/h5-app/passport/login/risk?tmp_token=t&request_id=r"
        harness.api.appPasswordLoginHandler = {
            AppResult.Success(
                LoginResult(
                    status = 2,
                    message = "本次登录环境存在风险, 需使用手机号进行验证或绑定",
                    url = riskUrl,
                ),
            )
        }

        val error = assertIs<AuthError.TypedError>(
            harness.repository.loginByPassword("13800000000", "pw").requireFailure(),
        )
        assertEquals(AuthErrorKind.RiskChallenge, error.kind)
        assertIs<AppError.Api>(error.error)
        assertEquals(0, error.error.code)
        assertEquals(ApiErrorKind.RiskControl, error.error.kind)
        assertEquals(riskUrl, error.riskUrl)
        assertNull(harness.sessionStore.stored)
        assertEquals(0, harness.api.navCalls)
        assertEquals(AuthState.Unknown, harness.repository.authState.value)
    }

    @Test
    fun `loginByPassword clears session when nav rejects issued cookie`() = runTest {
        val harness = AuthHarness(
            session = null,
            cookies = emptyList(),
            solverResult = GeetestSolveResult.Solved(sampleGeetest),
        )
        harness.api.captchaResult = AppResult.Success(sampleCaptcha)
        harness.api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
        harness.api.appPasswordLoginHandler = {
            harness.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(LoginResult(status = 0))
        }
        harness.api.navHandler = { AppResult.Failure(AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized)) }

        val error = assertIs<AuthError.TypedError>(
            harness.repository.loginByPassword("13800000000", "pw").requireFailure(),
        )
        assertEquals(AuthErrorKind.Unauthorized, error.kind)
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
    }

    @Test
    fun `sendSmsCode requires geetest and calls sms send with captured arguments`() = runTest {
        val unavailable = AuthHarness(session = null, cookies = emptyList())
        unavailable.api.captchaResult = AppResult.Success(sampleCaptcha)
        val captchaError = assertIs<AuthError.CaptchaRequired>(
            unavailable.repository.sendSmsCode(cid = "86", tel = "13800000000").requireFailure(),
        )
        assertEquals(sampleCaptcha, captchaError.captcha)
        assertTrue(unavailable.api.smsSendCalls.isEmpty())

        val harness = AuthHarness(
            session = null,
            cookies = emptyList(),
            solverResult = GeetestSolveResult.Solved(sampleGeetest),
        )
        harness.api.captchaResult = AppResult.Success(sampleCaptcha)
        harness.api.smsSendHandler = { AppResult.Success(SmsSendResult(captchaKey = "captcha-key")) }

        val sent = harness.repository.sendSmsCode(cid = "86", tel = "13800000000").requireSuccess()
        assertEquals("captcha-key", sent.captchaKey)
        val call = harness.api.smsSendCalls.single()
        assertEquals("86", call.cid)
        assertEquals("13800000000", call.tel)
        assertEquals(sampleGeetest, call.geetest)
        assertEquals(ProtocolConfig.LOGIN_SOURCE_WEB, call.source)
        assertEquals(0, harness.api.passwordKeyCalls)

        val invalid = AuthHarness(session = null, cookies = emptyList())
        val invalidError = assertIs<AuthError.TypedError>(
            invalid.repository.sendSmsCode(cid = "86", tel = " ").requireFailure(),
        )
        assertEquals(AuthErrorKind.PhoneInvalid, invalidError.kind)
        assertTrue(invalid.api.smsSendCalls.isEmpty())
    }

    @Test
    fun `sendSmsCode maps sms send error codes`() = runTest {
        val cases = listOf(
            1002 to AuthErrorKind.PhoneInvalid,
            1003 to AuthErrorKind.SmsAlreadySent,
            1025 to AuthErrorKind.SmsBanned,
            86203 to AuthErrorKind.SmsRateLimited,
            2406 to AuthErrorKind.CaptchaServiceError,
            2400 to AuthErrorKind.KeyError,
        )
        cases.forEach { (code, expectedKind) ->
            val harness = AuthHarness(
                session = null,
                cookies = emptyList(),
                solverResult = GeetestSolveResult.Solved(sampleGeetest),
            )
            harness.api.smsSendHandler = {
                AppResult.Failure(AppError.Api(code, "error-$code", ApiErrorKind.Unknown))
            }
            val error = assertIs<AuthError.TypedError>(
                harness.repository.sendSmsCode("86", "13800000000", geetest = sampleGeetest).requireFailure(),
            )
            assertEquals(expectedKind, error.kind)
        }
    }

    @Test
    fun `loginBySms persists session and maps code errors and risk`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.smsLoginHandler = { call ->
            harness.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(LoginResult(status = 0, refreshToken = "sms-refresh"))
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val session = harness.repository.loginBySms(
            cid = "86",
            tel = "13800000000",
            code = "123456",
            captchaKey = "captcha-key",
            keep = true,
            goUrl = "https://www.bilibili.com",
        ).requireSuccess()

        assertEquals(AuthSession(1001L, "测试用户", "https://i0.hdslb.com/face.png"), session)
        val call = harness.api.smsLoginCalls.single()
        assertEquals("86", call.cid)
        assertEquals("13800000000", call.tel)
        assertEquals("123456", call.code)
        assertEquals("captcha-key", call.captchaKey)
        assertTrue(call.keep)
        assertEquals("https://www.bilibili.com", call.goUrl)
        assertEquals("sms-refresh", harness.sessionStore.stored?.refreshToken)
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)

        val errorCases = listOf(
            AppError.Api(1006, "验证码错误", ApiErrorKind.Unknown) to AuthErrorKind.SmsCodeInvalid,
            AppError.Api(1007, "验证码过期", ApiErrorKind.Unknown) to AuthErrorKind.SmsCodeExpired,
            AppError.Api(1003, "验证码已发送", ApiErrorKind.Unknown) to AuthErrorKind.SmsAlreadySent,
            AppError.Api(1025, "账号封禁", ApiErrorKind.Unknown) to AuthErrorKind.SmsBanned,
            AppError.Api(86203, "发送次数上限", ApiErrorKind.Unknown) to AuthErrorKind.SmsRateLimited,
        )
        errorCases.forEach { (apiError, expectedKind) ->
            val failing = AuthHarness(session = null, cookies = emptyList())
            failing.api.smsLoginHandler = { AppResult.Failure(apiError) }
            val error = assertIs<AuthError.TypedError>(
                failing.repository.loginBySms("86", "13800000000", "123456", "captcha-key").requireFailure(),
            )
            assertEquals(expectedKind, error.kind)
            assertNull(failing.sessionStore.stored)
        }

        val risk = AuthHarness(session = null, cookies = emptyList())
        risk.api.smsLoginHandler = {
            AppResult.Success(LoginResult(status = 1, message = "风控"))
        }
        val riskError = assertIs<AuthError.TypedError>(
            risk.repository.loginBySms("86", "13800000000", "123456", "captcha-key").requireFailure(),
        )
        assertEquals(AuthErrorKind.RiskChallenge, riskError.kind)
        assertNull(risk.sessionStore.stored)

        val missing = AuthHarness(session = null, cookies = emptyList())
        val missingError = assertIs<AuthError.TypedError>(
            missing.repository.loginBySms("86", "13800000000", " ", "captcha-key").requireFailure(),
        )
        assertEquals(AuthErrorKind.ParameterInvalid, missingError.kind)
        assertTrue(missing.api.smsLoginCalls.isEmpty())
    }

    @Test
    fun `logout during password login rejects stale response and clears its cookie`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        harness.api.appPasswordLoginHandler = {
            val requestEpoch = harness.cookieJar.authGuard.capture()
            started.complete(Unit)
            release.await()
            harness.cookieJar.putCookies(
                listOf(sessionCookie(value = "stale-password")),
                requestEpoch,
            )
            AppResult.Success(LoginResult(status = 0, refreshToken = "stale-refresh"))
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val pending = async { harness.repository.loginByPassword("13800000000", "pw-secret") }
        started.await()
        harness.repository.logout()
        release.complete(Unit)

        val outcome = pending.await()
        assertIs<AuthResult.Failure>(outcome)
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
        assertEquals(0, harness.api.navCalls)
    }

    @Test
    fun `logout during sms login rejects stale response and clears its cookie`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        harness.api.smsLoginHandler = {
            val requestEpoch = harness.cookieJar.authGuard.capture()
            started.complete(Unit)
            release.await()
            harness.cookieJar.putCookies(
                listOf(sessionCookie(value = "stale-sms")),
                requestEpoch,
            )
            AppResult.Success(LoginResult(status = 0, refreshToken = "stale-sms-refresh"))
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val pending = async {
            harness.repository.loginBySms(
                cid = "86",
                tel = "13800000000",
                code = "123456",
                captchaKey = "captcha-key",
            )
        }
        started.await()
        harness.repository.logout()
        release.complete(Unit)

        assertIs<AuthResult.Failure>(pending.await())
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
        assertEquals(0, harness.api.navCalls)
    }

    @Test
    fun `logout during exchange risk cookie rejects stale response and clears its cookie`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        harness.api.exchangeCookieHandler = {
            val requestEpoch = harness.cookieJar.authGuard.capture()
            started.complete(Unit)
            release.await()
            harness.cookieJar.putCookies(
                listOf(sessionCookie(value = "stale-exchange")),
                requestEpoch,
            )
            AppResult.Success(Unit)
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val pending = async { harness.repository.exchangeRiskCookie("exchange-code") }
        started.await()
        harness.repository.logout()
        release.complete(Unit)

        assertIs<AuthResult.Failure>(pending.await())
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
        assertEquals(0, harness.api.navCalls)
    }

    @Test
    fun `smoke passthrough for captcha countries and risk endpoints`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.captchaResult = AppResult.Success(sampleCaptcha)
        assertEquals(sampleCaptcha, harness.repository.getCaptcha().requireValue())

        val countries = SmsCountries(common = listOf(SmsCountry(1, "中国大陆", "86")))
        harness.api.smsCountryListResult = AppResult.Success(countries)
        assertEquals(countries, harness.repository.getSmsCountries().requireValue())

        val riskCaptcha = RiskCaptcha(
            recaptchaType = "geetest",
            recaptchaToken = "recaptcha-token",
            gt = "gt",
            challenge = "challenge",
        )
        harness.api.riskCaptchaResult = AppResult.Success(riskCaptcha)
        assertEquals(riskCaptcha, harness.repository.riskCaptcha().requireValue())

        harness.api.riskSmsSendHandler = { AppResult.Success(RiskSmsSendResult("risk-captcha-key")) }
        val riskSent = harness.repository.riskSmsSend(
            tmpCode = "tmp",
            recaptchaToken = "recaptcha-token",
            geeChallenge = "challenge",
            geeValidate = "validate",
            geeSeccode = "validate|jordan",
        ).requireValue()
        assertEquals("risk-captcha-key", riskSent.captchaKey)

        harness.api.riskTelVerifyHandler = { AppResult.Success(RiskTelVerify("exchange-code")) }
        val verified = harness.repository.riskTelVerify(
            tmpCode = "tmp",
            captchaKey = "risk-captcha-key",
            code = "123456",
            requestId = "request",
        ).requireValue()
        assertEquals("exchange-code", verified.code)

        harness.api.exchangeCookieHandler = {
            harness.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(Unit)
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        val exchanged = harness.repository.exchangeRiskCookie("exchange-code").requireSuccess()
        assertEquals(1001L, exchanged.mid)
        assertEquals(listOf("exchange-code"), harness.api.exchangeCookieCodes)
        assertFalse(harness.repository.authState.value is AuthState.Guest)
    }

    @Test
    fun `exchangeRiskCookie falls back to app access token when web exchange fails`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.exchangeCookieHandler = {
            AppResult.Failure(AppError.Api(-404, "not found", ApiErrorKind.Unknown))
        }
        harness.api.appAccessTokenHandler = { code ->
            harness.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(
                LoginResult(
                    status = 0,
                    refreshToken = "risk-refresh",
                    accessToken = "risk-access",
                ),
            )
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val session = harness.repository.exchangeRiskCookie("app-exchange-code").requireSuccess()
        assertEquals(1001L, session.mid)
        assertEquals(listOf("app-exchange-code"), harness.api.exchangeCookieCodes)
        assertEquals(listOf("app-exchange-code"), harness.api.appAccessTokenCodes)
        val stored = assertNotNull(harness.sessionStore.stored)
        assertEquals("risk-access", stored.accessKey)
        assertEquals("risk-refresh", stored.refreshToken)
    }

    @Test
    fun `exchangeRiskCookie reports web error when both exchange paths fail`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        val webError = AppError.Api(-404, "web failed", ApiErrorKind.Unknown)
        val appError = AppError.Api(86000, "app failed", ApiErrorKind.Unknown)
        harness.api.exchangeCookieHandler = { AppResult.Failure(webError) }
        harness.api.appAccessTokenHandler = { AppResult.Failure(appError) }

        val error = assertIs<AuthError.TypedError>(
            harness.repository.exchangeRiskCookie("exchange-code").requireFailure(),
        )
        assertEquals(webError, error.error)
        assertNull(harness.sessionStore.stored)
        assertEquals(0, harness.api.navCalls)
    }

    @Test
    fun `getGeetestClientConfig delegates to api with gt and challenge`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        val config = GeetestClientConfig("{\"gt\":\"gt-1\",\"challenge\":\"ch-1\"}")
        harness.api.geetestClientConfigResult = AppResult.Success(config)

        val result = harness.repository.getGeetestClientConfig("gt-1", "ch-1")

        assertEquals(AppResult.Success(config), result)
        assertEquals(listOf("gt-1" to "ch-1"), harness.api.geetestClientConfigCalls)
    }

    @Test
    fun `getGeetestClientConfig forwards api failure`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        val error = AppError.Parse("api.geetest.com/gettype.php", "极验配置无效")
        harness.api.geetestClientConfigResult = AppResult.Failure(error)

        assertEquals(AppResult.Failure(error), harness.repository.getGeetestClientConfig("gt-1", "ch-1"))
        assertEquals(listOf("gt-1" to "ch-1"), harness.api.geetestClientConfigCalls)
    }
}

private fun <T> AuthResult<T>.requireSuccess(): T = when (this) {
    is AuthResult.Success -> value
    is AuthResult.Failure -> error("expected success, was $error")
}

private fun <T> AuthResult<T>.requireFailure(): AuthError = when (this) {
    is AuthResult.Failure -> error
    is AuthResult.Success -> error("expected failure, was $value")
}
