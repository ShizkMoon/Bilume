package app.bilume.core.network

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.MediaErrorKind
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

/**
 * 调用上下文：决定同一错误码在账号接口与取流接口上的不同语义。
 */
enum class BiliCallScope {
    General,

    /** playurl：-101/-111 表示当前身份无权请求该资源/清晰度，不触发全局登出。 */
    PlayUrl,
}

/**
 * 业务码分类结果。`AppError.Api` 本身不能携带标记字段，因此需要
 * loginRequired / playUrlPermissionDenied 标记的调用方使用 [BiliErrorMapper.classify]。
 */
data class BiliApiErrorInfo(
    val code: Int,
    val message: String,
    val kind: ApiErrorKind,
    val loginRequired: Boolean = false,
    val playUrlPermissionDenied: Boolean = false,
) {
    fun toAppError(): AppError.Api = AppError.Api(code = code, message = message, kind = kind)
}

/**
 * 协议错误映射（docs/technical-design.md §5.1）。
 *
 * | 条件 | 结果 |
 * |---|---|
 * | -101/-111，非 playurl | `AppError.Api(Unauthorized)`，`loginRequired=true` |
 * | -101/-111，playurl | `AppError.Media(-101/-111, LoginRequired)`，不表示全局登出 |
 * | -352/-412/-799 | `AppError.Api(RiskControl)` |
 * | -403 | `AppError.Api(Forbidden)` |
 * | -404/62002/62004 | `AppError.Api(NotFound)` |
 * | 412 | `AppError.Api(RiskControl)` |
 * | 429 | `AppError.Api(RateLimited)` |
 * | 5xx / HTTP 5xx | `AppError.Api(Server)` |
 * | 其余非 0 | `AppError.Api(Unknown)` |
 */
object BiliErrorMapper {
    fun classify(
        code: Int,
        message: String,
        scope: BiliCallScope = BiliCallScope.General,
    ): BiliApiErrorInfo? {
        if (code == 0) return null
        if (code in ProtocolConfig.LOGIN_REQUIRED_CODES) {
            return if (scope == BiliCallScope.PlayUrl) {
                BiliApiErrorInfo(
                    code = code,
                    message = message,
                    kind = ApiErrorKind.Unauthorized,
                    loginRequired = false,
                    playUrlPermissionDenied = true,
                )
            } else {
                BiliApiErrorInfo(
                    code = code,
                    message = message,
                    kind = ApiErrorKind.Unauthorized,
                    loginRequired = true,
                    playUrlPermissionDenied = false,
                )
            }
        }
        val kind = when {
            code in ProtocolConfig.RISK_CONTROL_CODES -> ApiErrorKind.RiskControl
            code == ProtocolConfig.CODE_FORBIDDEN -> ApiErrorKind.Forbidden
            code in ProtocolConfig.NOT_FOUND_CODES -> ApiErrorKind.NotFound
            code == 429 -> ApiErrorKind.RateLimited
            code in 500..599 -> ApiErrorKind.Server
            else -> ApiErrorKind.Unknown
        }
        return BiliApiErrorInfo(code = code, message = message, kind = kind)
    }

    fun map(
        code: Int,
        message: String,
        scope: BiliCallScope = BiliCallScope.General,
    ): AppError? {
        val info = classify(code, message, scope) ?: return null
        return if (info.playUrlPermissionDenied) {
            AppError.Media(code = code, kind = MediaErrorKind.LoginRequired)
        } else {
            info.toAppError()
        }
    }

    fun mapHttpStatus(status: Int, bodySnippet: String = ""): AppError {
        val trimmed = bodySnippet.trim().take(200)
        val message = if (trimmed.isEmpty()) "HTTP $status" else "HTTP $status: $trimmed".take(200)
        val kind = when (status) {
            401 -> ApiErrorKind.Unauthorized
            403 -> ApiErrorKind.Forbidden
            404 -> ApiErrorKind.NotFound
            412 -> ApiErrorKind.RiskControl
            429 -> ApiErrorKind.RateLimited
            in 500..599 -> ApiErrorKind.Server
            else -> return AppError.Http(status)
        }
        return AppError.Api(status, message, kind)
    }

    fun mapThrowable(throwable: Throwable): AppError = when (throwable) {
        is AppException -> throwable.error
        is HttpRequestTimeoutException, is ConnectTimeoutException, is SocketTimeoutException -> AppError.Timeout
        is InterruptedIOException ->
            if (throwable.message?.contains("timeout", ignoreCase = true) == true) {
                AppError.Timeout
            } else {
                AppError.NetworkUnavailable
            }
        is IOException -> AppError.NetworkUnavailable
        else -> AppError.Unknown(throwable)
    }
}

/**
 * 账号类接口 -101/-111 的 loginRequired 标记：调用方据此切游客态并让会话失效。
 * playurl 的 -101/-111 映射为 `AppError.Media(LoginRequired)`，不会命中本属性。
 */
val AppError.Api.loginRequired: Boolean
    get() = kind == ApiErrorKind.Unauthorized && code in ProtocolConfig.LOGIN_REQUIRED_CODES

/**
 * 是否可按幂等 GET 策略重试：仅网络不可用、超时与 5xx。
 */
internal fun AppError.isRetryableTransportFailure(): Boolean = when (this) {
    is AppError.Timeout, is AppError.NetworkUnavailable -> true
    is AppError.Api -> kind == ApiErrorKind.Server && code in 500..599
    else -> false
}
