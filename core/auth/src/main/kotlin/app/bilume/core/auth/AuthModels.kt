package app.bilume.core.auth

import app.bilume.core.common.AppError
import app.bilume.core.network.CaptchaInfo

/** 扫码轮询间隔（docs/technical-design.md §5.1：1.5s，可退避到 3s）。 */
const val QR_POLL_INTERVAL_MS: Long = 1_500L

/** 二维码有效期（docs/research-2026-12-22/login-pgc.md §3：180 秒）。 */
const val QR_LOGIN_TIMEOUT_MS: Long = 180_000L

/**
 * 全局登录态（AUTH-02、AUTH-03）。
 *
 * [Refreshing] 只在已有登录态需要验证/刷新时短暂出现；验证失败按语义回到 [Guest]
 * 或保留离线 [LoggedIn]。
 */
sealed interface AuthState {
    data object Unknown : AuthState

    data object Guest : AuthState

    data object Refreshing : AuthState

    data class LoggedIn(
        val mid: Long,
        val uname: String,
        val avatarUrl: String? = null,
    ) : AuthState
}

/** 登录成功后的账号摘要。 */
data class AuthSession(
    val mid: Long,
    val uname: String,
    val avatarUrl: String? = null,
)

/** 扫码协议：TV 端（默认，App 扫码确认）或网页端。 */
enum class QrLoginMode {
    Tv,
    Web,
}

/** 一次扫码登录的二维码与轮询 key。 */
data class QrLoginTicket(
    val qrUrl: String,
    val key: String,
    val mode: QrLoginMode = QrLoginMode.Web,
)

/**
 * 扫码登录单步状态（AUTH-01）。
 *
 * 映射：86101 → [Waiting]，86090 → [Scanned]，0 → [Confirmed]，86038 → [Expired]，
 * 网络/协议/校验失败 → [Error]。
 */
sealed interface QrLoginState {
    data object Waiting : QrLoginState

    data object Scanned : QrLoginState

    data object Confirmed : QrLoginState

    data object Expired : QrLoginState

    data class Error(val error: AppError) : QrLoginState
}

/** 密码与短信登录的细化错误分类（AUTH-07、AUTH-08、AUTH-10）。 */
enum class AuthErrorKind {
    InvalidCredentials,
    CaptchaInvalid,
    CaptchaServiceError,
    ParameterInvalid,
    SubmitTimeout,
    PhoneBindingRequired,
    KeyError,
    PhoneInvalid,
    SmsAlreadySent,
    SmsBanned,
    SmsRateLimited,
    SmsCodeInvalid,
    SmsCodeExpired,
    RiskChallenge,
    Unauthorized,
    Network,
    Timeout,
    Server,
    RateLimited,
    Parse,
    GeetestFailed,
    Cancelled,
    SessionInvalid,
    Unknown,
}

/**
 * 登录流程类型化错误。
 *
 * - [CaptchaRequired]：需要先完成极验；极验默认实现 `NativeGeetestSolver` 在 T04 门禁
 *   通过前返回 [GeetestSolveResult.Unsupported]，此时 [solverUnavailable] 为 true。
 * - [TypedError]：服务端错误码或传输错误，[kind] 为细化分类，[error] 保留原始 [AppError]。
 */
sealed interface AuthError {
    data class CaptchaRequired(
        val captcha: CaptchaInfo,
        val reason: String? = null,
        val solverUnavailable: Boolean = false,
    ) : AuthError

    data class TypedError(
        val kind: AuthErrorKind,
        val error: AppError,
        val message: String? = null,
        val riskUrl: String? = null,
    ) : AuthError
}

/** 登录流程结果。传输/协议错误统一映射到 [AuthError]。 */
sealed interface AuthResult<out T> {
    data class Success<T>(val value: T) : AuthResult<T>

    data class Failure(val error: AuthError) : AuthResult<Nothing>
}

val AuthResult<*>.isSuccess: Boolean
    get() = this is AuthResult.Success

fun <T> AuthResult<T>.valueOrNull(): T? = (this as? AuthResult.Success)?.value

fun AuthResult<*>.authErrorOrNull(): AuthError? = (this as? AuthResult.Failure)?.error
