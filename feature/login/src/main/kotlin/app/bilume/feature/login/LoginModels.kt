package app.bilume.feature.login

import androidx.compose.runtime.Immutable
import app.bilume.core.auth.QrLoginMode
import app.bilume.core.ui.UiMessage

/** 登录方式的选项（扫码、密码、短信）；默认使用扫码登录（docs/PRD.md AUTH-01）。 */
enum class LoginTab {
    Qr,
    Password,
    Sms,
}

/** 扫码单步状态（由 [app.bilume.core.auth.QrLoginState] 映射而来）。 */
enum class QrScanStatus {
    Waiting,
    Scanned,
    Confirmed,
}

/**
 * 扫码面板状态机（AUTH-01）。
 *
 * [QrReady] 保存生成好的二维码位图像素，页面在任意主题下都以白底黑码展示，确保可扫描。
 */
sealed interface QrCodeState {
    data object Idle : QrCodeState

    data object LoadingQr : QrCodeState

    data class QrReady(
        val url: String,
        val image: QrImage,
        val status: QrScanStatus = QrScanStatus.Waiting,
    ) : QrCodeState

    data object Expired : QrCodeState

    data class Error(val message: UiMessage) : QrCodeState
}

/**
 * 纯 JVM 的二维码位图数据，ARGB_8888、不透明、白底黑码。
 *
 * 不持有 Android Bitmap，便于在 JVM 单测中验证编码边界；页面通过 `asImageBitmap()` 绘制。
 */
@Immutable
class QrImage internal constructor(
    val width: Int,
    val height: Int,
    internal val pixels: IntArray,
) {
    init {
        require(width > 0 && height > 0) { "QrImage dimensions must be positive" }
        require(pixels.size == width * height) { "QrImage pixel count does not match dimensions" }
    }

    override fun equals(other: Any?): Boolean =
        other is QrImage && width == other.width && height == other.height && pixels.contentEquals(other.pixels)

    override fun hashCode(): Int = 31 * (31 * width + height) + pixels.contentHashCode()

    override fun toString(): String = "QrImage(${width}x$height)"
}

/** 密码表单状态（AUTH-07）。 */
data class PasswordFormState(
    val username: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val isSubmitting: Boolean = false,
    val error: UiMessage? = null,
)

/** 国际区号选项，[cid] 为短信接口的 `cid`（国际冠字码）。 */
data class CountryOption(
    val cid: String,
    val label: String,
)

const val DEFAULT_COUNTRY_ID: String = "86"
const val SMS_COUNTDOWN_SECONDS: Int = 60
const val CAPTCHA_RESULT_MAX_LENGTH: Int = 2048

val DEFAULT_COUNTRIES: List<CountryOption> = listOf(CountryOption(DEFAULT_COUNTRY_ID, "中国大陆 +86"))

/** 短信表单状态（AUTH-08）。 */
data class SmsFormState(
    val cid: String = DEFAULT_COUNTRY_ID,
    val countries: List<CountryOption> = DEFAULT_COUNTRIES,
    val isLoadingCountries: Boolean = false,
    val countryLoadFailed: Boolean = false,
    val tel: String = "",
    val code: String = "",
    val isSending: Boolean = false,
    val countdownSeconds: Int = 0,
    val captchaKey: String? = null,
    val notice: String? = null,
    val isSubmitting: Boolean = false,
    val error: UiMessage? = null,
)

/** 弹出极验 WebView 的业务阶段。 */
enum class CaptchaPromptKind {
    Password,
    SmsSend,
    RiskSms,
}

/**
 * 极验安全验证弹窗状态。
 *
 * [configJson] 为 null 且 [isLoading] 时正在预取 gettype 配置；[error] 非空时展示可关闭的错误态。
 */
data class CaptchaPromptState(
    val gt: String,
    val challenge: String,
    val kind: CaptchaPromptKind,
    val title: String,
    val configJson: String? = null,
    val isLoading: Boolean = true,
    val error: UiMessage? = null,
    val retryable: Boolean = true,
)

const val RISK_COOLDOWN_SECONDS: Int = 60

enum class SecurityChallengeReason {
    Captcha,
    RiskControl,
}

/**
 * 二次安全验证说明（AUTH-07/08/10）。
 *
 * 原生极验或风控验证当前不可用时，只说明原因并引导扫码，不伪造成功，也不自动重试。
 */
data class SecurityChallengeState(
    val reason: SecurityChallengeReason,
    val title: String,
    val description: String,
    val solverUnavailable: Boolean,
)

/** 密码登录触发风控后的原生二次验证状态（safecenter 手机号校验）。 */
data class RiskVerificationState(
    val tmpToken: String,
    val requestId: String,
    val source: String = "risk",
    val code: String = "",
    val captchaKey: String? = null,
    val isSending: Boolean = false,
    val isSubmitting: Boolean = false,
    val countdownSeconds: Int = 0,
    val notice: String? = null,
    val error: UiMessage? = null,
)

data class LoginUiState(
    val selectedTab: LoginTab = LoginTab.Qr,
    val qrMode: QrLoginMode = QrLoginMode.Tv,
    val qr: QrCodeState = QrCodeState.Idle,
    val password: PasswordFormState = PasswordFormState(),
    val sms: SmsFormState = SmsFormState(),
    val captchaPrompt: CaptchaPromptState? = null,
    val securityChallenge: SecurityChallengeState? = null,
    val riskVerification: RiskVerificationState? = null,
)

/** 一次性登录事件，由页面消费后执行导航。 */
sealed interface LoginEffect {
    data object LoggedIn : LoginEffect
}

/** 错误文案的单行展示形式：标题与可行动说明用冒号连接，避免分成两个语义节点。 */
fun UiMessage.displayText(): String =
    if (description.isBlank()) title else "$title：$description"
