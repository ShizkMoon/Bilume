package app.bilume.feature.login

import app.bilume.core.auth.AuthError
import app.bilume.core.auth.AuthErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.ui.UiMessage

/** 登录失败在页面上的两种呈现：表单错误文案，或二次安全验证说明。 */
sealed interface AuthFailurePresentation {
    data class Message(val message: UiMessage) : AuthFailurePresentation

    data class Challenge(val challenge: SecurityChallengeState) : AuthFailurePresentation
}

/**
 * 把 [AuthError] 映射为中文可行动文案（AUTH-07/08/10）。
 *
 * 不展示服务端原始 message、错误码、异常类名或堆栈；扫码始终是可用的回退方式。
 */
object LoginErrorMapper {
    const val CHALLENGE_TITLE: String = "需要安全验证"
    const val SOLVER_UNAVAILABLE_DESCRIPTION: String =
        "当前无法在应用内完成极验验证，请改用扫码登录。"
    const val CAPTCHA_DESCRIPTION: String =
        "需要完成安全验证后重试，或改用扫码登录。"
    const val RISK_DESCRIPTION: String =
        "登录环境存在风险，请完成手机号验证或改用扫码登录。"

    fun present(error: AuthError): AuthFailurePresentation = when (error) {
        is AuthError.CaptchaRequired -> AuthFailurePresentation.Challenge(
            SecurityChallengeState(
                reason = SecurityChallengeReason.Captcha,
                title = CHALLENGE_TITLE,
                description = if (error.solverUnavailable) SOLVER_UNAVAILABLE_DESCRIPTION else CAPTCHA_DESCRIPTION,
                solverUnavailable = error.solverUnavailable,
            ),
        )

        is AuthError.TypedError -> if (error.kind == AuthErrorKind.RiskChallenge) {
            AuthFailurePresentation.Challenge(
                SecurityChallengeState(
                    reason = SecurityChallengeReason.RiskControl,
                    title = CHALLENGE_TITLE,
                    description = RISK_DESCRIPTION,
                    solverUnavailable = true,
                ),
            )
        } else {
            AuthFailurePresentation.Message(messageFor(error.kind, error.error))
        }
    }

    fun messageFor(kind: AuthErrorKind, error: AppError): UiMessage = when (kind) {
        AuthErrorKind.InvalidCredentials -> UiMessage(
            title = "账号或密码错误",
            description = "检查账号和密码后重试",
            canRetry = true,
        )

        AuthErrorKind.CaptchaInvalid -> UiMessage(
            title = "安全验证未通过",
            description = "重新提交或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.CaptchaServiceError -> UiMessage(
            title = "验证服务暂时不可用",
            description = "稍后重试或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.ParameterInvalid -> UiMessage(
            title = "填写信息有误",
            description = "检查填写内容后重试",
            canRetry = true,
        )

        AuthErrorKind.SubmitTimeout -> UiMessage(
            title = "提交超时",
            description = "检查网络后重试",
            canRetry = true,
        )

        AuthErrorKind.PhoneBindingRequired -> UiMessage(
            title = "该账号需要绑定手机号",
            description = "绑定手机号后再登录，或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.KeyError -> UiMessage(
            title = "登录服务异常",
            description = "稍后重试或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.PhoneInvalid -> UiMessage(
            title = "手机号格式不正确",
            description = "检查区号和手机号后重试",
            canRetry = true,
        )

        AuthErrorKind.SmsAlreadySent -> UiMessage(
            title = "验证码已发送",
            description = "请等待倒计时结束后再试",
            canRetry = true,
        )

        AuthErrorKind.SmsBanned -> UiMessage(
            title = "该手机号暂时无法接收验证码",
            description = "稍后重试或改用其他登录方式",
            canRetry = true,
        )

        AuthErrorKind.SmsRateLimited -> UiMessage(
            title = "发送过于频繁",
            description = "稍后重试或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.SmsCodeInvalid -> UiMessage(
            title = "验证码错误",
            description = "检查验证码后重新输入",
            canRetry = true,
        )

        AuthErrorKind.SmsCodeExpired -> UiMessage(
            title = "验证码已过期",
            description = "重新获取验证码后再试",
            canRetry = true,
        )

        AuthErrorKind.RiskChallenge -> UiMessage(
            title = CHALLENGE_TITLE,
            description = RISK_DESCRIPTION,
            canRetry = false,
        )

        AuthErrorKind.Unauthorized -> UiMessage(
            title = "登录状态已失效",
            description = "重新登录后重试",
            canRetry = true,
        )

        AuthErrorKind.Network -> UiMessage(
            title = "网络不可用",
            description = "检查网络连接后重试",
            canRetry = true,
        )

        AuthErrorKind.Timeout -> UiMessage(
            title = "请求超时",
            description = "检查网络后重试",
            canRetry = true,
        )

        AuthErrorKind.Server -> UiMessage(
            title = "服务暂时不可用",
            description = "稍后重试或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.RateLimited -> UiMessage(
            title = "操作过于频繁",
            description = "稍后重试或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.Parse -> UiMessage(
            title = "服务响应异常",
            description = "稍后重试或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.GeetestFailed -> UiMessage(
            title = "安全验证失败",
            description = "重新提交或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.Cancelled -> UiMessage(
            title = "已取消登录",
            description = "可以重新提交或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.SessionInvalid -> UiMessage(
            title = "登录校验未通过",
            description = "重新登录或改用扫码登录",
            canRetry = true,
        )

        AuthErrorKind.Unknown -> UiMessage(
            title = "登录失败",
            description = "请稍后重试，或改用扫码登录",
            canRetry = true,
        )
    }

    /** 风控短信发送阶段失败：不展示服务端原始 message，引导改用扫码。 */
    fun riskSendFailure(error: AppError): UiMessage = when (error) {
        AppError.NetworkUnavailable -> UiMessage(
            title = "网络不可用",
            description = "检查网络连接后重试",
            canRetry = true,
        )

        AppError.Timeout -> UiMessage(
            title = "请求超时",
            description = "检查网络后重试",
            canRetry = true,
        )

        is AppError.Api -> when (error.code) {
            -105, 2406 -> UiMessage(
                title = "需要完成安全验证",
                description = "改用扫码登录",
                canRetry = true,
            )

            86203 -> UiMessage(
                title = "发送过于频繁",
                description = "稍后重试或改用扫码登录",
                canRetry = true,
            )

            else -> UiMessage(
                title = "验证码发送失败",
                description = "稍后重试或改用扫码登录",
                canRetry = true,
            )
        }

        else -> UiMessage(
            title = "验证码发送失败",
            description = "稍后重试或改用扫码登录",
            canRetry = true,
        )
    }

    /** 风控校验（tel/verify 或换票）失败：不展示服务端原始 message。 */
    fun riskVerifyFailure(error: AppError): UiMessage = when (error) {
        AppError.NetworkUnavailable -> UiMessage(
            title = "网络不可用",
            description = "检查网络连接后重试",
            canRetry = true,
        )

        AppError.Timeout -> UiMessage(
            title = "请求超时",
            description = "检查网络后重试",
            canRetry = true,
        )

        is AppError.Api -> when (error.code) {
            1006 -> UiMessage(
                title = "验证码错误",
                description = "检查验证码后重新输入",
                canRetry = true,
            )

            1007 -> UiMessage(
                title = "验证码已过期",
                description = "重新获取验证码后再试",
                canRetry = true,
            )

            86203 -> UiMessage(
                title = "操作过于频繁",
                description = "稍后重试或改用扫码登录",
                canRetry = true,
            )

            -105, 2406 -> UiMessage(
                title = "需要完成安全验证",
                description = "改用扫码登录",
                canRetry = true,
            )

            else -> UiMessage(
                title = "安全验证失败",
                description = "检查验证码后重试，或改用扫码登录",
                canRetry = true,
            )
        }

        else -> UiMessage(
            title = "安全验证失败",
            description = "检查验证码后重试，或改用扫码登录",
            canRetry = true,
        )
    }
}
