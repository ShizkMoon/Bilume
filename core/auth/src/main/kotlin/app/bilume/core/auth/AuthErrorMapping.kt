package app.bilume.core.auth

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError

internal fun AppError.toTypedAuthError(): AuthError.TypedError =
    AuthError.TypedError(
        kind = toAuthErrorKind(),
        error = this,
        message = userMessageOrNull(),
    )

internal fun AppError.toAuthErrorKind(): AuthErrorKind = when (this) {
    is AppError.Api -> when (code) {
        -629 -> AuthErrorKind.InvalidCredentials
        -105 -> AuthErrorKind.CaptchaInvalid
        -653, -400, -2001 -> AuthErrorKind.ParameterInvalid
        -662 -> AuthErrorKind.SubmitTimeout
        -2100 -> AuthErrorKind.PhoneBindingRequired
        2400, 86000 -> AuthErrorKind.KeyError
        2406 -> AuthErrorKind.CaptchaServiceError
        1002 -> AuthErrorKind.PhoneInvalid
        1003 -> AuthErrorKind.SmsAlreadySent
        1025 -> AuthErrorKind.SmsBanned
        86203 -> AuthErrorKind.SmsRateLimited
        1006 -> AuthErrorKind.SmsCodeInvalid
        1007 -> AuthErrorKind.SmsCodeExpired
        -101, -111 -> AuthErrorKind.Unauthorized
        -352, -412, -799 -> AuthErrorKind.RiskChallenge
        else -> when (kind) {
            ApiErrorKind.RiskControl -> AuthErrorKind.RiskChallenge
            ApiErrorKind.Unauthorized -> AuthErrorKind.Unauthorized
            ApiErrorKind.RateLimited -> AuthErrorKind.RateLimited
            ApiErrorKind.Server -> AuthErrorKind.Server
            else -> AuthErrorKind.Unknown
        }
    }

    AppError.Timeout -> AuthErrorKind.Timeout
    AppError.NetworkUnavailable -> AuthErrorKind.Network
    AppError.LoginRequired -> AuthErrorKind.Unauthorized
    is AppError.Http -> when (status) {
        401 -> AuthErrorKind.Unauthorized
        429 -> AuthErrorKind.RateLimited
        in 500..599 -> AuthErrorKind.Server
        else -> AuthErrorKind.Unknown
    }

    is AppError.Media -> if (code == -101 || code == -111) {
        AuthErrorKind.Unauthorized
    } else {
        AuthErrorKind.Unknown
    }

    is AppError.Parse -> AuthErrorKind.Parse
    is AppError.Unknown -> AuthErrorKind.Unknown
}

internal fun AppError.userMessageOrNull(): String? = when (this) {
    is AppError.Api -> message.takeIf { it.isNotBlank() }
    is AppError.Http -> "HTTP $status"
    is AppError.Parse -> "解析失败：$path"
    is AppError.Media -> "请求受限（$code）"
    is AppError.Unknown -> cause?.message?.takeIf { it.isNotBlank() }
    AppError.NetworkUnavailable -> "网络不可用"
    AppError.Timeout -> "请求超时"
    AppError.LoginRequired -> "需要登录"
}

internal fun AuthError.toAppError(): AppError = when (this) {
    is AuthError.CaptchaRequired -> AppError.Api(-105, reason ?: "需要完成极验验证", ApiErrorKind.Unknown)
    is AuthError.TypedError -> error
}
