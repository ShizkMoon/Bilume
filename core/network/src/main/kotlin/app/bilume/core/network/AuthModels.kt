package app.bilume.core.network

/**
 * nav 结果：登录态、用户摘要与 WBI key（key 同时写入 [WbiKeyStore]）。
 */
data class NavState(
    val isLogin: Boolean = false,
    val mid: Long = 0L,
    val uname: String = "",
    val face: String = "",
    val level: Int = 0,
    val isVip: Boolean = false,
    val vipLabel: String? = null,
    val wbiKeys: WbiKeys? = null,
)

/**
 * `/x/frontend/finger/spi` 返回的 buvid3/buvid4。
 */
data class BuvidPair(
    val buvid3: String = "",
    val buvid4: String = "",
)

/**
 * `GenWebTicket` 返回的 bili_ticket（ttl 约 3 天）。
 */
data class BiliTicketResult(
    val ticket: String,
    val createdAtSec: Long? = null,
    val ttlSec: Long? = null,
    val navImgKey: String? = null,
    val navSubKey: String? = null,
)

data class QrGenerate(
    val url: String,
    val qrcodeKey: String,
)

enum class QrPollStatus {
    /** data.code = 0：已确认登录，Cookie 由 Set-Cookie 写入。 */
    Success,

    /** data.code = 86101：未扫码。 */
    NotScanned,

    /** data.code = 86090：已扫码未确认。 */
    Scanned,

    /** data.code = 86038：二维码失效/超时。 */
    Expired,

    Unknown,
}

data class QrPoll(
    val status: QrPollStatus,
    val code: Int,
    val message: String = "",
    val url: String? = null,
    val refreshToken: String? = null,
    val timestamp: Long? = null,
    val accessToken: String? = null,
)

data class GeetestCaptcha(
    val gt: String,
    val challenge: String,
)

data class CaptchaInfo(
    val type: String,
    val token: String,
    val geetest: GeetestCaptcha,
)

data class PasswordKey(
    val hash: String,
    val key: String,
)

/**
 * 极验 WebView 客户端配置：`gettype.php` 返回的 data 合并 gt/challenge 与固定字段后的紧凑 JSON。
 */
data class GeetestClientConfig(
    val configJson: String,
)

/**
 * 极验验证结果；`seccode` 由调用方传入或由 `validate + "|jordan"` 生成。
 */
data class GeetestResult(
    val token: String,
    val challenge: String,
    val validate: String,
    val seccode: String = validate + ProtocolConfig.GEETEST_SECCODE_SUFFIX,
)

/**
 * 密码/短信登录响应。Cookie 由 Set-Cookie 写入 [BiliCookieJar]。
 *
 * `status != 0` 表示登录环境风控，需要走 safecenter 二次验证，不是网络错误。
 */
data class LoginResult(
    val status: Int = 0,
    val message: String? = null,
    val url: String? = null,
    val refreshToken: String? = null,
    val timestamp: Long? = null,
    val accessToken: String? = null,
) {
    val isSuccess: Boolean get() = status == 0

    val requiresRiskChallenge: Boolean get() = status != 0
}

data class SmsCountry(
    val id: Int,
    val cname: String,
    val countryId: String,
)

data class SmsCountries(
    val common: List<SmsCountry> = emptyList(),
    val others: List<SmsCountry> = emptyList(),
)

data class SmsSendResult(
    val captchaKey: String,
)

data class RiskCaptcha(
    val recaptchaType: String,
    val recaptchaToken: String,
    val gt: String,
    val challenge: String,
)

data class RiskSmsSendResult(
    val captchaKey: String,
)

data class RiskTelVerify(
    val code: String,
)

data class CookieRefreshInfo(
    val refresh: Boolean = false,
    val timestamp: Long? = null,
    val refreshCsrf: String? = null,
    val refreshToken: String? = null,
)

data class CookieRefreshResult(
    val refreshed: Boolean,
    val info: CookieRefreshInfo,
)
