package app.bilume.feature.login

import app.bilume.core.auth.AuthError
import app.bilume.core.auth.AuthErrorKind
import app.bilume.core.auth.AuthRepository
import app.bilume.core.auth.AuthResult
import app.bilume.core.auth.AuthSession
import app.bilume.core.auth.AuthState
import app.bilume.core.auth.QrLoginMode
import app.bilume.core.auth.QrLoginState
import app.bilume.core.auth.QrLoginTicket
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.GeetestCaptcha
import app.bilume.core.network.GeetestResult
import app.bilume.core.network.RiskCaptcha
import app.bilume.core.network.RiskSmsSendResult
import app.bilume.core.network.RiskTelVerify
import app.bilume.core.network.SmsCountries
import app.bilume.core.network.SmsCountry
import app.bilume.core.network.SmsSendResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull

data class AwaitCall(
    val ticket: QrLoginTicket,
    val pollIntervalMs: Long,
    val timeoutMs: Long,
)

data class SmsLoginCall(
    val cid: String,
    val tel: String,
    val code: String,
    val captchaKey: String,
)

/**
 * 内存版 AuthRepository，按真实 [AuthRepository.awaitQrLogin] 的轮询/超时/去重语义实现扫码，
 * 其余接口以队列和门闩控制返回值与挂起时机。
 */
class FakeAuthRepository : AuthRepository {
    override val authState = MutableStateFlow<AuthState>(AuthState.Guest)

    var qrRequestCount: Int = 0
        private set
    val qrRequestResults = ArrayDeque<AppResult<QrLoginTicket>>()
    var qrRequestGate: CompletableDeferred<Unit>? = null
    val qrRequestModes = mutableListOf<QrLoginMode>()
    val qrPollModes = mutableListOf<QrLoginMode>()

    var qrPollCount: Int = 0
        private set
    val qrPollResults = ArrayDeque<QrLoginState>()
    var qrPollDefault: QrLoginState = QrLoginState.Waiting
    val awaitCalls = mutableListOf<AwaitCall>()

    val passwordCalls = mutableListOf<Pair<String, String>>()
    var passwordGate: CompletableDeferred<Unit>? = null
    var passwordFailure: Throwable? = null
    var passwordResult: AuthResult<AuthSession> = AuthResult.Success(DEFAULT_SESSION)

    var smsCountriesGate: CompletableDeferred<Unit>? = null
    var smsCountriesFailure: Throwable? = null
    var smsCountriesResult: AppResult<SmsCountries> = AppResult.Success(
        SmsCountries(
            common = listOf(SmsCountry(1, "中国大陆", "86")),
            others = listOf(SmsCountry(2, "美国", "1")),
        ),
    )

    val smsSendCalls = mutableListOf<Pair<String, String>>()
    var smsSendGate: CompletableDeferred<Unit>? = null
    var smsSendFailure: Throwable? = null
    var smsSendResult: AuthResult<SmsSendResult> = AuthResult.Success(SmsSendResult("captcha-key-1"))

    val smsLoginCalls = mutableListOf<SmsLoginCall>()
    var smsLoginGate: CompletableDeferred<Unit>? = null
    var smsLoginFailure: Throwable? = null
    var smsLoginResult: AuthResult<AuthSession> = AuthResult.Success(DEFAULT_SESSION)

    var riskCaptchaResult: AppResult<RiskCaptcha> = AppResult.Success(
        RiskCaptcha(
            recaptchaType = "geetest",
            recaptchaToken = "recaptcha-token",
            gt = "gee-gt",
            challenge = "gee-challenge",
        ),
    )
    val riskSmsSendCalls = mutableListOf<List<String>>()
    var riskSmsSendGate: CompletableDeferred<Unit>? = null
    var riskSmsSendResult: AppResult<RiskSmsSendResult> =
        AppResult.Success(RiskSmsSendResult(captchaKey = "risk-captcha-key"))
    val riskTelVerifyCalls = mutableListOf<List<String>>()
    var riskTelVerifyGate: CompletableDeferred<Unit>? = null
    var riskTelVerifyResult: AppResult<RiskTelVerify> =
        AppResult.Success(RiskTelVerify(code = "exchange-code"))
    val exchangeRiskCodes = mutableListOf<String>()
    var exchangeRiskResult: AuthResult<AuthSession> = AuthResult.Success(DEFAULT_SESSION)

    fun qrTicketFor(index: Int, mode: QrLoginMode = QrLoginMode.Web): QrLoginTicket = QrLoginTicket(
        qrUrl = "https://passport.bilibili.com/h5-app/passport/login/scan?qrcode_key=key-$index",
        key = "key-$index",
        mode = mode,
    )

    override suspend fun restore() = Unit

    override suspend fun logout() {
        authState.value = AuthState.Guest
    }

    override suspend fun handleAuthError(error: AppError): Boolean = false

    override suspend fun requestQrLogin(mode: QrLoginMode): AppResult<QrLoginTicket> {
        qrRequestCount += 1
        qrRequestModes += mode
        qrRequestGate?.await()
        return qrRequestResults.removeFirstOrNull() ?: AppResult.Success(qrTicketFor(qrRequestCount, mode))
    }

    override suspend fun pollQrLogin(key: String, mode: QrLoginMode): QrLoginState {
        qrPollCount += 1
        qrPollModes += mode
        return qrPollResults.removeFirstOrNull() ?: qrPollDefault
    }

    override suspend fun awaitQrLogin(
        ticket: QrLoginTicket,
        pollIntervalMs: Long,
        timeoutMs: Long,
        onState: suspend (QrLoginState) -> Unit,
    ): QrLoginState {
        awaitCalls += AwaitCall(ticket, pollIntervalMs, timeoutMs)
        val interval = pollIntervalMs.coerceAtLeast(1L)
        var lastNotified: QrLoginState? = null
        suspend fun notify(state: QrLoginState) {
            if (state != lastNotified) {
                lastNotified = state
                onState(state)
            }
        }
        val terminal = withTimeoutOrNull(timeoutMs.coerceAtLeast(0L)) {
            var finalState: QrLoginState? = null
            while (finalState == null) {
                val state = pollQrLogin(ticket.key, ticket.mode)
                notify(state)
                when (state) {
                    QrLoginState.Confirmed, QrLoginState.Expired, is QrLoginState.Error -> finalState = state
                    QrLoginState.Waiting, QrLoginState.Scanned -> delay(interval)
                }
            }
            finalState
        }
        if (terminal != null) return terminal
        notify(QrLoginState.Expired)
        return QrLoginState.Expired
    }

    override suspend fun getCaptcha(): AppResult<CaptchaInfo> = AppResult.Success(
        CaptchaInfo(
            type = "geetest",
            token = "token",
            geetest = GeetestCaptcha(gt = "gt", challenge = "challenge"),
        ),
    )

    override suspend fun loginByPassword(
        username: String,
        password: String,
        geetest: GeetestResult?,
        keep: Boolean,
        goUrl: String?,
    ): AuthResult<AuthSession> {
        passwordCalls += username to password
        passwordGate?.await()
        passwordFailure?.let { throw it }
        return passwordResult
    }

    override suspend fun getSmsCountries(): AppResult<SmsCountries> {
        smsCountriesGate?.await()
        smsCountriesFailure?.let { throw it }
        return smsCountriesResult
    }

    override suspend fun sendSmsCode(
        cid: String,
        tel: String,
        geetest: GeetestResult?,
        source: String,
    ): AuthResult<SmsSendResult> {
        smsSendCalls += cid to tel
        smsSendGate?.await()
        smsSendFailure?.let { throw it }
        return smsSendResult
    }

    override suspend fun loginBySms(
        cid: String,
        tel: String,
        code: String,
        captchaKey: String,
        source: String,
        keep: Boolean,
        goUrl: String?,
    ): AuthResult<AuthSession> {
        smsLoginCalls += SmsLoginCall(cid, tel, code, captchaKey)
        smsLoginGate?.await()
        smsLoginFailure?.let { throw it }
        return smsLoginResult
    }

    override suspend fun refreshCookieIfNeeded(): AppResult<Unit> = unused()

    override suspend fun refreshToken(): AppResult<Unit> = unused()

    override suspend fun riskCaptcha(): AppResult<RiskCaptcha> = riskCaptchaResult

    override suspend fun riskSmsSend(
        tmpCode: String,
        recaptchaToken: String,
        geeChallenge: String,
        geeValidate: String,
        geeSeccode: String,
    ): AppResult<RiskSmsSendResult> {
        riskSmsSendCalls += listOf(tmpCode, recaptchaToken, geeChallenge, geeValidate, geeSeccode)
        riskSmsSendGate?.await()
        return riskSmsSendResult
    }

    override suspend fun riskTelVerify(
        tmpCode: String,
        captchaKey: String,
        code: String,
        requestId: String,
    ): AppResult<RiskTelVerify> {
        riskTelVerifyCalls += listOf(tmpCode, captchaKey, code, requestId)
        riskTelVerifyGate?.await()
        return riskTelVerifyResult
    }

    override suspend fun exchangeRiskCookie(code: String): AuthResult<AuthSession> {
        exchangeRiskCodes += code
        return exchangeRiskResult
    }

    private fun <T> unused(): AppResult<T> = AppResult.Failure(AppError.Unknown(null))

    companion object {
        val DEFAULT_SESSION: AuthSession = AuthSession(mid = 123L, uname = "tester", avatarUrl = null)
    }
}
