package app.bilume.feature.login

import app.bilume.core.auth.AuthError
import app.bilume.core.auth.AuthErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.GeetestCaptcha
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.Test

class LoginErrorMapperTest {

    private val captcha = CaptchaInfo(
        type = "geetest",
        token = "token",
        geetest = GeetestCaptcha(gt = "gt", challenge = "challenge"),
    )
    private val rawServerError = AppError.Api(-999, "raw-secret-server-text", ApiErrorKind.Unknown)

    @Test
    fun `captcha required with unavailable solver explains unsupported verification`() {
        val presentation = LoginErrorMapper.present(
            AuthError.CaptchaRequired(captcha = captcha, reason = "raw-secret-reason", solverUnavailable = true),
        )

        val challenge = assertIs<AuthFailurePresentation.Challenge>(presentation).challenge
        assertEquals(SecurityChallengeReason.Captcha, challenge.reason)
        assertTrue(challenge.solverUnavailable)
        assertEquals("需要安全验证", challenge.title)
        assertTrue(challenge.description.contains("无法"))
        assertTrue(challenge.description.contains("扫码"))
        assertFalse(challenge.description.contains("raw-secret"))
    }

    @Test
    fun `captcha required with available solver keeps retry guidance`() {
        val presentation = LoginErrorMapper.present(
            AuthError.CaptchaRequired(captcha = captcha, solverUnavailable = false),
        )

        val challenge = assertIs<AuthFailurePresentation.Challenge>(presentation).challenge
        assertFalse(challenge.solverUnavailable)
        assertEquals(LoginErrorMapper.CAPTCHA_DESCRIPTION, challenge.description)
    }

    @Test
    fun `risk challenge typed error becomes risk guidance`() {
        val presentation = LoginErrorMapper.present(
            AuthError.TypedError(
                kind = AuthErrorKind.RiskChallenge,
                error = AppError.Api(0, "raw-secret", ApiErrorKind.RiskControl),
                message = "raw-secret",
            ),
        )

        val challenge = assertIs<AuthFailurePresentation.Challenge>(presentation).challenge
        assertEquals(SecurityChallengeReason.RiskControl, challenge.reason)
        assertTrue(challenge.solverUnavailable)
        assertTrue(challenge.description.contains("手机号验证"))
        assertTrue(challenge.description.contains("扫码"))
        assertFalse(challenge.description.contains("raw-secret"))
    }

    @Test
    fun `every non risk kind maps to safe chinese message`() {
        var mapped = 0
        for (kind in AuthErrorKind.entries) {
            if (kind == AuthErrorKind.RiskChallenge) continue
            val presentation = LoginErrorMapper.present(
                AuthError.TypedError(kind = kind, error = rawServerError, message = "raw-secret"),
            )
            val message = assertIs<AuthFailurePresentation.Message>(presentation).message
            mapped += 1
            assertTrue(kind.name.isNotBlank())
            assertTrue(message.title.isNotBlank(), "blank title for $kind")
            assertTrue(message.description.isNotBlank(), "blank description for $kind")
            assertTrue(message.canRetry, "expected retryable for $kind")
            val text = message.displayText()
            assertFalse(text.contains("raw-secret"), "raw server text leaked for $kind")
            assertFalse(text.contains("Exception"), "exception name leaked for $kind")
            assertFalse(text.contains("null"), "null text leaked for $kind")
        }
        assertTrue(mapped >= 20)
    }

    @Test
    fun `sms invalid and expired codes have distinct titles`() {
        val invalid = assertIs<AuthFailurePresentation.Message>(
            LoginErrorMapper.present(AuthError.TypedError(AuthErrorKind.SmsCodeInvalid, rawServerError)),
        ).message
        val expired = assertIs<AuthFailurePresentation.Message>(
            LoginErrorMapper.present(AuthError.TypedError(AuthErrorKind.SmsCodeExpired, rawServerError)),
        ).message

        assertEquals("验证码错误", invalid.title)
        assertEquals("验证码已过期", expired.title)
    }

    @Test
    fun `cancelled login maps to neutral message`() {
        val message = assertIs<AuthFailurePresentation.Message>(
            LoginErrorMapper.present(AuthError.TypedError(AuthErrorKind.Cancelled, rawServerError)),
        ).message

        assertEquals("已取消登录", message.title)
        assertTrue(message.description.contains("扫码") || message.description.contains("重新提交"))
        assertFalse(message.displayText().contains("raw-secret"))
    }

    @Test
    fun `risk challenge messageFor is not retryable`() {
        val message = LoginErrorMapper.messageFor(AuthErrorKind.RiskChallenge, rawServerError)

        assertEquals("需要安全验证", message.title)
        assertFalse(message.canRetry)
        assertTrue(message.description.contains("手机号验证"))
        assertTrue(message.description.contains("扫码"))
    }

    @Test
    fun `unknown kind never leaks underlying app error message`() {
        val error = AppError.Unknown(IllegalStateException("raw-stack-secret"))
        val message = assertIs<AuthFailurePresentation.Message>(
            LoginErrorMapper.present(AuthError.TypedError(AuthErrorKind.Unknown, error, "raw-server-message")),
        ).message

        assertEquals("登录失败", message.title)
        assertFalse(message.displayText().contains("raw-"))
        assertFalse(message.displayText().contains("Exception"))
    }

    @Test
    fun `risk mapper converts captcha and risk codes without raw server text`() {
        val captcha = LoginErrorMapper.riskSendFailure(
            AppError.Api(-105, "raw-server-captcha", ApiErrorKind.Unknown),
        )
        assertEquals("需要完成安全验证", captcha.title)
        assertTrue(captcha.description.contains("扫码"))
        assertFalse(captcha.displayText().contains("raw-"))

        val rate = LoginErrorMapper.riskSendFailure(
            AppError.Api(86203, "raw-server-rate", ApiErrorKind.Unknown),
        )
        assertEquals("发送过于频繁", rate.title)

        val invalid = LoginErrorMapper.riskVerifyFailure(
            AppError.Api(1006, "raw-server-code", ApiErrorKind.Unknown),
        )
        assertEquals("验证码错误", invalid.title)
        assertFalse(invalid.displayText().contains("raw-"))

        val expired = LoginErrorMapper.riskVerifyFailure(
            AppError.Api(-105, "raw-server-expired", ApiErrorKind.Unknown),
        )
        assertEquals("需要完成安全验证", expired.title)
    }
}
