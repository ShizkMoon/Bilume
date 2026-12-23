package app.bilume.core.ui

import androidx.compose.runtime.Immutable
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.designsystem.BilumeState

/**
 * 错误的下一步动作语义。
 *
 * - [None]：只展示文案，不提供主要动作；
 * - [Retry]：提供重试动作；
 * - [Login]：提供登录动作（例如 Api Unauthorized、LoginRequired）；
 * - [CheckNetwork]：提示检查网络后重试，可同时提供重试动作。
 */
enum class UiNextAction {
    None,
    Retry,
    Login,
    CheckNetwork,
}

/**
 * [AppError] 面向用户的错误文案与下一步语义。
 *
 * 文案遵循 DESIGN.md §6：说明发生了什么与下一步，不写“抱歉”，不泄漏堆栈、路径、
 * 服务端原始 message 或异常类名。
 *
 * @param title 短标题，例如“网络不可用”。
 * @param description 一句可行动的说明，例如“检查网络连接后重试”。
 * @param canRetry 是否适合展示重试按钮。
 * @param nextAction 下一步动作语义，供调用方决定展示登录按钮、重试按钮或网络提示。
 */
@Immutable
data class UiMessage(
    val title: String,
    val description: String,
    val canRetry: Boolean,
    val nextAction: UiNextAction = UiNextAction.None,
)

/**
 * 把通用 [AppError] 映射为中文用户文案。
 *
 * 映射集中在 core:ui（docs/technical-design.md §5.1）；重试能力由错误类型决定。
 * playurl 的 -101/-111 等特殊语义（不得全局登出，按游客或降档清晰度重试）由播放器调用方
 * 在拿到 [AppError.Api] 时自行处理，本层只给通用映射。
 */
fun AppError.toUiMessage(): UiMessage = when (this) {
    AppError.NetworkUnavailable -> UiMessage(
        title = "网络不可用",
        description = "检查网络连接后重试",
        canRetry = true,
        nextAction = UiNextAction.CheckNetwork,
    )

    AppError.Timeout -> UiMessage(
        title = "请求超时",
        description = "检查网络后重试",
        canRetry = true,
        nextAction = UiNextAction.Retry,
    )

    is AppError.Http -> httpMessage(status)

    is AppError.Api -> when (kind) {
        ApiErrorKind.Unauthorized -> unauthorizedMessage()
        ApiErrorKind.RiskControl -> UiMessage(
            title = "操作过于频繁",
            description = "完成验证后重试",
            canRetry = true,
            nextAction = UiNextAction.Retry,
        )
        ApiErrorKind.Forbidden -> forbiddenMessage()
        ApiErrorKind.NotFound -> notFoundMessage()
        ApiErrorKind.RateLimited -> UiMessage(
            title = "请求过于频繁",
            description = "请稍后重试",
            canRetry = true,
            nextAction = UiNextAction.Retry,
        )
        ApiErrorKind.Server -> serverErrorMessage()
        ApiErrorKind.Unknown -> genericFailureMessage()
    }

    is AppError.Parse -> UiMessage(
        title = "内容解析失败",
        description = "请稍后重试",
        canRetry = true,
        nextAction = UiNextAction.Retry,
    )

    is AppError.Media -> mediaMessage(kind)

    AppError.LoginRequired -> UiMessage(
        title = "需要登录",
        description = "登录后继续操作",
        canRetry = false,
        nextAction = UiNextAction.Login,
    )

    is AppError.Unknown -> genericFailureMessage()
}

/**
 * 把通用 [AppError] 映射为 designsystem 的统一状态模型。
 *
 * 网络类错误使用 [BilumeState.Offline]；其余错误使用 [BilumeState.Error]。全页与行内反馈
 * 共用同一映射，避免同一错误在不同页面得到不同文案。
 */
fun AppError.toBilumeState(): BilumeState {
    val message = toUiMessage()
    return if (message.nextAction == UiNextAction.CheckNetwork) {
        BilumeState.Offline(
            title = message.title,
            description = message.description,
            canRetry = message.canRetry,
        )
    } else {
        BilumeState.Error(
            title = message.title,
            description = message.description,
            canRetry = message.canRetry,
        )
    }
}

private fun httpMessage(status: Int): UiMessage = when {
    status == 401 -> unauthorizedMessage()
    status == 403 -> forbiddenMessage()
    status == 404 -> notFoundMessage()
    status == 408 || status == 504 -> UiMessage(
        title = "请求超时",
        description = "检查网络后重试",
        canRetry = true,
        nextAction = UiNextAction.Retry,
    )
    status == 429 -> UiMessage(
        title = "请求过于频繁",
        description = "请稍后重试",
        canRetry = true,
        nextAction = UiNextAction.Retry,
    )
    status in 500..599 -> serverErrorMessage()
    else -> genericFailureMessage()
}

private fun mediaMessage(kind: MediaErrorKind): UiMessage = when (kind) {
    MediaErrorKind.Network -> UiMessage(
        title = "网络不可用",
        description = "检查网络连接后重试",
        canRetry = true,
        nextAction = UiNextAction.CheckNetwork,
    )
    MediaErrorKind.Decode -> UiMessage(
        title = "播放失败",
        description = "切换解码方式或画质后重试",
        canRetry = true,
        nextAction = UiNextAction.Retry,
    )
    MediaErrorKind.Copyright -> UiMessage(
        title = "版权限制",
        description = "该内容暂不可播放",
        canRetry = false,
    )
    MediaErrorKind.Region -> UiMessage(
        title = "地区限制",
        description = "该内容在当前地区不可播放",
        canRetry = false,
    )
    MediaErrorKind.LoginRequired -> UiMessage(
        title = "需要登录",
        description = "登录后可播放该内容",
        canRetry = false,
        nextAction = UiNextAction.Login,
    )
    MediaErrorKind.VipRequired -> UiMessage(
        title = "需要大会员",
        description = "开通大会员后可观看",
        canRetry = false,
    )
    MediaErrorKind.PaidRequired -> UiMessage(
        title = "需要付费",
        description = "付费后可观看",
        canRetry = false,
    )
    MediaErrorKind.PreviewOnly -> UiMessage(
        title = "仅可试看",
        description = "试看结束，完整内容需付费或登录",
        canRetry = false,
    )
    MediaErrorKind.Expired -> UiMessage(
        title = "播放地址已过期",
        description = "重新获取播放地址",
        canRetry = true,
        nextAction = UiNextAction.Retry,
    )
    MediaErrorKind.DrmUnsupported -> UiMessage(
        title = "不支持 DRM 内容",
        description = "当前版本暂不支持播放该内容",
        canRetry = false,
    )
    MediaErrorKind.UnsupportedFormat -> UiMessage(
        title = "格式不支持",
        description = "尝试切换画质或使用其他播放方式",
        canRetry = false,
    )
    MediaErrorKind.Unknown -> UiMessage(
        title = "播放失败",
        description = "请稍后重试",
        canRetry = true,
        nextAction = UiNextAction.Retry,
    )
}

private fun unauthorizedMessage() = UiMessage(
    title = "登录已失效",
    description = "请重新登录后重试",
    canRetry = false,
    nextAction = UiNextAction.Login,
)

private fun forbiddenMessage() = UiMessage(
    title = "没有访问权限",
    description = "当前账号无法访问该内容",
    canRetry = false,
)

private fun notFoundMessage() = UiMessage(
    title = "内容不存在",
    description = "内容可能已删除或暂不可见",
    canRetry = false,
)

private fun serverErrorMessage() = UiMessage(
    title = "服务暂时不可用",
    description = "请稍后重试",
    canRetry = true,
    nextAction = UiNextAction.Retry,
)

private fun genericFailureMessage() = UiMessage(
    title = "请求失败",
    description = "请稍后重试",
    canRetry = true,
    nextAction = UiNextAction.Retry,
)
