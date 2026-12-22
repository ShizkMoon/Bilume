package app.bilume.core.common

/**
 * 统一错误模型（docs/technical-design.md §5.1）。
 *
 * 网络层负责把协议与 HTTP 错误映射到本类型；UI 层集中消费并映射文案（见 core:ui）。
 */
sealed interface AppError {
    data object NetworkUnavailable : AppError

    data object Timeout : AppError

    data class Http(val status: Int) : AppError

    data class Api(
        val code: Int,
        val message: String,
        val kind: ApiErrorKind,
    ) : AppError

    data class Parse(
        val path: String,
        val cause: String,
    ) : AppError

    data class Media(
        val code: Int,
        val kind: MediaErrorKind,
    ) : AppError

    data object LoginRequired : AppError

    data class Unknown(val cause: Throwable?) : AppError
}

enum class ApiErrorKind {
    Unauthorized,
    RiskControl,
    Forbidden,
    NotFound,
    RateLimited,
    Server,
    Unknown,
}

/**
 * 媒体错误分类，覆盖 VID-09 与 PGC-03 的提示分支。
 *
 * 取值含义：
 * - [Network]：流请求失败或网络不可用；
 * - [Decode]：解码失败，可尝试回退解码器或画质；
 * - [Copyright]：版权限制；
 * - [Region]：地区或分区不可用；
 * - [LoginRequired]：当前身份未登录，登录后可能可播；
 * - [VipRequired]：需要大会员；
 * - [PaidRequired]：需要付费或充电；
 * - [PreviewOnly]：仅可试看片段；
 * - [Expired]：播放地址签名过期，需要重新取流；
 * - [DrmUnsupported]：DRM 内容，1.0 不支持；
 * - [UnsupportedFormat]：编码、清晰度或封装不受支持；
 * - [Unknown]：无法归类的媒体错误。
 */
enum class MediaErrorKind {
    Network,
    Decode,
    Copyright,
    Region,
    LoginRequired,
    VipRequired,
    PaidRequired,
    PreviewOnly,
    Expired,
    DrmUnsupported,
    UnsupportedFormat,
    Unknown,
}

/**
 * 携带 [AppError] 的异常，供仓库层在协程中抛出并由 [CursorPager] 还原分类。
 */
class AppException(
    val error: AppError,
    cause: Throwable? = null,
) : Exception(error.toString(), cause)

fun AppError.asException(): AppException = AppException(this)

/**
 * 把异常还原为 [AppError]；未知异常归入 [AppError.Unknown]。
 */
fun Throwable.toAppError(): AppError = when (this) {
    is AppException -> error
    else -> AppError.Unknown(this)
}
