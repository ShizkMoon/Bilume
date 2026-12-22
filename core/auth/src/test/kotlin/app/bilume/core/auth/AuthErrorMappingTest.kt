package app.bilume.core.auth

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind
import org.junit.Test
import kotlin.test.assertEquals

class AuthErrorMappingTest {
    @Test
    fun `login error codes map to auth error kinds`() {
        val cases = listOf(
            AppError.Api(-629, "", ApiErrorKind.Unknown) to AuthErrorKind.InvalidCredentials,
            AppError.Api(-105, "", ApiErrorKind.Unknown) to AuthErrorKind.CaptchaInvalid,
            AppError.Api(-653, "", ApiErrorKind.Unknown) to AuthErrorKind.ParameterInvalid,
            AppError.Api(-400, "", ApiErrorKind.Unknown) to AuthErrorKind.ParameterInvalid,
            AppError.Api(-2001, "", ApiErrorKind.Unknown) to AuthErrorKind.ParameterInvalid,
            AppError.Api(-662, "", ApiErrorKind.Unknown) to AuthErrorKind.SubmitTimeout,
            AppError.Api(-2100, "", ApiErrorKind.Unknown) to AuthErrorKind.PhoneBindingRequired,
            AppError.Api(2400, "", ApiErrorKind.Unknown) to AuthErrorKind.KeyError,
            AppError.Api(86000, "", ApiErrorKind.Unknown) to AuthErrorKind.KeyError,
            AppError.Api(2406, "", ApiErrorKind.Unknown) to AuthErrorKind.CaptchaServiceError,
            AppError.Api(1002, "", ApiErrorKind.Unknown) to AuthErrorKind.PhoneInvalid,
            AppError.Api(1003, "", ApiErrorKind.Unknown) to AuthErrorKind.SmsAlreadySent,
            AppError.Api(1025, "", ApiErrorKind.Unknown) to AuthErrorKind.SmsBanned,
            AppError.Api(86203, "", ApiErrorKind.Unknown) to AuthErrorKind.SmsRateLimited,
            AppError.Api(1006, "", ApiErrorKind.Unknown) to AuthErrorKind.SmsCodeInvalid,
            AppError.Api(1007, "", ApiErrorKind.Unknown) to AuthErrorKind.SmsCodeExpired,
            AppError.Api(-101, "", ApiErrorKind.Unauthorized) to AuthErrorKind.Unauthorized,
            AppError.Api(-111, "", ApiErrorKind.Unauthorized) to AuthErrorKind.Unauthorized,
            AppError.Api(-352, "", ApiErrorKind.RiskControl) to AuthErrorKind.RiskChallenge,
            AppError.Api(-412, "", ApiErrorKind.RiskControl) to AuthErrorKind.RiskChallenge,
            AppError.Api(429, "", ApiErrorKind.RateLimited) to AuthErrorKind.RateLimited,
            AppError.Api(500, "", ApiErrorKind.Server) to AuthErrorKind.Server,
            AppError.Timeout to AuthErrorKind.Timeout,
            AppError.NetworkUnavailable to AuthErrorKind.Network,
            AppError.LoginRequired to AuthErrorKind.Unauthorized,
            AppError.Http(500) to AuthErrorKind.Server,
            AppError.Http(401) to AuthErrorKind.Unauthorized,
            AppError.Parse("path", "bad") to AuthErrorKind.Parse,
            AppError.Media(-101, MediaErrorKind.LoginRequired) to AuthErrorKind.Unauthorized,
            AppError.Media(-404, MediaErrorKind.Network) to AuthErrorKind.Unknown,
        )
        cases.forEach { (error, expected) ->
            assertEquals(expected, error.toAuthErrorKind(), "error=$error")
        }
    }

    @Test
    fun `typed auth error preserves original app error`() {
        val error = AppError.Api(-629, "账号或密码错误", ApiErrorKind.Unknown)
        val typed = error.toTypedAuthError()
        assertEquals(AuthErrorKind.InvalidCredentials, typed.kind)
        assertEquals(error, typed.error)
        assertEquals("账号或密码错误", typed.message)
    }
}
