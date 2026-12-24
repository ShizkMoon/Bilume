package app.bilume.core.auth

import app.bilume.core.common.AppError
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.GeetestResult

const val NATIVE_GEETEST_UNAVAILABLE_REASON: String =
    "当前无法在应用内完成极验验证，请改用扫码登录"

/** 极验求解结果（AUTH-07/08；AUTH-09 条件回退由 feature:login 在门禁通过后实现）。 */
sealed interface GeetestSolveResult {
    data class Solved(val result: GeetestResult) : GeetestSolveResult

    data class Unsupported(
        val reason: String = NATIVE_GEETEST_UNAVAILABLE_REASON,
    ) : GeetestSolveResult

    data class Failed(
        val error: AppError? = null,
        val message: String? = null,
    ) : GeetestSolveResult

    data object Cancelled : GeetestSolveResult
}

/**
 * 极验求解器抽象。
 *
 * `:core:auth` 只依赖本接口，不创建、不引用 WebView，也不依赖 Android WebView API。
 */
interface GeetestSolver {
    suspend fun solve(captcha: CaptchaInfo): GeetestSolveResult
}

/**
 * 默认实现：不提供原生极验，明确返回 [GeetestSolveResult.Unsupported]，
 * 由上层转为 [AuthError.CaptchaRequired] 并引导改用扫码登录，不伪造 validate。
 */
class NativeGeetestSolver : GeetestSolver {
    override suspend fun solve(captcha: CaptchaInfo): GeetestSolveResult =
        GeetestSolveResult.Unsupported()
}
