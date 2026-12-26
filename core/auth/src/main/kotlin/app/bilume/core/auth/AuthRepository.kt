package app.bilume.core.auth

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.GeetestClientConfig
import app.bilume.core.network.GeetestResult
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.RiskCaptcha
import app.bilume.core.network.RiskSmsSendResult
import app.bilume.core.network.RiskTelVerify
import app.bilume.core.network.SmsCountries
import app.bilume.core.network.SmsSendResult
import kotlinx.coroutines.flow.StateFlow

/**
 * 账号与登录仓库（docs/PRD.md AUTH-01..AUTH-10、docs/technical-design.md §5.1/§5.9）。
 *
 * - 所有登录成功路径都经 `nav` 校验后写入 SessionManager，再把 Cookie 快照写入会话。
 * - 不打印 Cookie、token、密码、极验结果或短信验证码。
 * - 协程取消异常原样抛出，不转换为 [AuthResult.Failure] 或 [QrLoginState.Error]。
 */
interface AuthRepository {
    /** 全局登录态；[AuthState.Unknown] 为初始值，调用 [restore] 后进入 Guest/LoggedIn。 */
    val authState: StateFlow<AuthState>

    /**
     * 从 SessionManager 恢复登录态（AUTH-02）。
     *
     * - 无会话且无 Cookie → Guest。
     * - 有会话或 Cookie → 调 nav 验证并刷新资料；成功后更新会话。
     * - nav 返回 -101/-111 或非登录态 → 清会话并转 Guest。
     * - 网络/超时等非鉴权失败 → 保留本地会话的离线 LoggedIn；无本地资料则 Guest。
     *
     * 已有本地缓存时不会先降级为 [AuthState.Refreshing]，远端校验期间保留当前 LoggedIn/Unknown，
     * 避免后台恢复导致界面跳变。
     */
    suspend fun restore()

    /**
     * 仅从本地会话与 Cookie 恢复登录态，不发起网络请求。
     *
     * 启动阶段先用本地状态驱动首页与骨架，远端校验由 [restore] 在后台完成；
     * 默认实现不修改状态，便于测试替身保持兼容。
     */
    suspend fun restoreLocal() {}

    /** 清除 Cookie、会话快照与内存态，转为 Guest（AUTH-02）。 */
    suspend fun logout()

    /** 当前认证 epoch；请求发起时捕获，供 [handleAuthError] 拒绝陈旧回调。 */
    fun currentAuthEpoch(): Long = 0L

    /**
     * 收到任意接口 [error] 时调用：仅当当前 epoch 仍等于 [expectedEpoch] 时清除会话并转 Guest；
     * -101/-111 清除并返回 true，陈旧回调与其他错误返回 false。
     */
    suspend fun handleAuthError(error: AppError, expectedEpoch: Long): Boolean

    // ---- 扫码登录（AUTH-01） ----

    /** 申请二维码；[mode] 默认网页协议，TV 模式走 App 签名接口。 */
    suspend fun requestQrLogin(mode: QrLoginMode = QrLoginMode.Web): AppResult<QrLoginTicket>

    /**
     * 放弃尚未进入轮询的扫码事务并恢复登录前 Cookie。
     *
     * 仅当活动事务的 key、mode 与当前 epoch 匹配时生效；已提交、已恢复或重复调用不产生效果。
     */
    suspend fun abortQrLogin(key: String, mode: QrLoginMode = QrLoginMode.Web) {}

    /** 轮询一次扫码状态；code 0 且 Cookie/nav 校验成功时返回 [QrLoginState.Confirmed] 并落盘会话。 */
    suspend fun pollQrLogin(key: String, mode: QrLoginMode = QrLoginMode.Web): QrLoginState

    /**
     * 按 [pollIntervalMs] 轮询直到 Confirmed/Expired/Error 或 [timeoutMs] 超时。
     *
     * 取消协程立即停止轮询；超时返回 [QrLoginState.Expired]。状态变化时回调 [onState]，
     * 重复的 Waiting/Scanned 不重复回调。过期后调用 [requestQrLogin] 重新生成二维码。
     */
    suspend fun awaitQrLogin(
        ticket: QrLoginTicket,
        pollIntervalMs: Long = QR_POLL_INTERVAL_MS,
        timeoutMs: Long = QR_LOGIN_TIMEOUT_MS,
        onState: suspend (QrLoginState) -> Unit = {},
    ): QrLoginState

    // ---- 密码与短信登录（AUTH-07/08） ----

    /** 获取极验参数（captcha）；失败返回网络层 [AppError]。 */
    suspend fun getCaptcha(): AppResult<CaptchaInfo>

    /**
     * 预取极验 fullpage 客户端配置（gettype.php 归一化 JSON）。
     * 默认实现返回失败，未接入远端配置的实现保持可编译。
     */
    suspend fun getGeetestClientConfig(gt: String, challenge: String): AppResult<GeetestClientConfig> =
        AppResult.Failure(AppError.Unknown(null))

    /**
     * 密码登录。未传 [geetest] 时走 App 端 `oauth2/login`（空验证码首试，不依赖极验求解器）；
     * 传入 [geetest] 时保留网页端登录。`data.status != 0`（风控）返回
     * [AuthErrorKind.RiskChallenge] 的 [AuthError.TypedError]（含 `riskUrl`），不保存会话。
     */
    suspend fun loginByPassword(
        username: String,
        password: String,
        geetest: GeetestResult? = null,
        keep: Boolean = false,
        goUrl: String? = null,
    ): AuthResult<AuthSession>

    /** 国际区号列表；失败返回网络层 [AppError]。 */
    suspend fun getSmsCountries(): AppResult<SmsCountries>

    /**
     * 发送短信验证码。未传 [geetest] 时同密码流程先过极验；返回 captcha_key 供 [loginBySms] 使用。
     * 验证码错误、限流、封禁等错误码映射到 [AuthErrorKind]。
     */
    suspend fun sendSmsCode(
        cid: String,
        tel: String,
        geetest: GeetestResult? = null,
        source: String = ProtocolConfig.LOGIN_SOURCE_WEB,
    ): AuthResult<SmsSendResult>

    /**
     * 短信验证码登录。成功经 nav 校验后保存会话；1006/1007 等映射为
     * [AuthErrorKind.SmsCodeInvalid]/[AuthErrorKind.SmsCodeExpired]；风控不保存会话。
     */
    suspend fun loginBySms(
        cid: String,
        tel: String,
        code: String,
        captchaKey: String,
        source: String = ProtocolConfig.LOGIN_SOURCE_WEB,
        keep: Boolean = false,
        goUrl: String? = null,
    ): AuthResult<AuthSession>

    // ---- 会话维护（AUTH-03/04） ----

    /**
     * 已登录时执行 cookie 刷新链（BiliApi.cookieRefresh）并调 nav 复核。
     * - 刷新成功或无需刷新且 nav 有效 → 更新会话并保持 LoggedIn。
     * - 任一环节 -101/-111 → 清会话转 Guest，返回失败。
     * - 网络/超时等临时失败 → 保留离线 LoggedIn，返回失败。
     * - 当前非 LoggedIn → 返回 [AppError.LoginRequired]。
     */
    suspend fun refreshCookieIfNeeded(): AppResult<Unit>

    /** 刷新会话的别名，行为同 [refreshCookieIfNeeded]。 */
    suspend fun refreshToken(): AppResult<Unit>

    // ---- 风控二次验证原始能力（AUTH-10；交互流程由 feature:login 编排） ----

    /** 风控极验参数（/x/safecenter/captcha/pre）。 */
    suspend fun riskCaptcha(): AppResult<RiskCaptcha>

    /** 风控短信（/x/safecenter/common/sms/send）。 */
    suspend fun riskSmsSend(
        tmpCode: String,
        recaptchaToken: String,
        geeChallenge: String,
        geeValidate: String,
        geeSeccode: String,
    ): AppResult<RiskSmsSendResult>

    /** 风控手机号校验（/x/safecenter/login/tel/verify）。 */
    suspend fun riskTelVerify(
        tmpCode: String,
        captchaKey: String,
        code: String,
        requestId: String,
    ): AppResult<RiskTelVerify>

    /** 用风控校验返回的 code 换取 Cookie（/x/passport-login/web/exchange_cookie），校验 nav 后保存会话。 */
    suspend fun exchangeRiskCookie(code: String): AuthResult<AuthSession>
}
