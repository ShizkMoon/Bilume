package app.bilume.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.auth.AuthError
import app.bilume.core.auth.AuthErrorKind
import app.bilume.core.auth.AuthRepository
import app.bilume.core.auth.AuthResult
import app.bilume.core.auth.AuthState
import app.bilume.core.auth.GeetestSolveResult
import app.bilume.core.auth.QR_LOGIN_TIMEOUT_MS
import app.bilume.core.auth.QR_POLL_INTERVAL_MS
import app.bilume.core.auth.QrLoginMode
import app.bilume.core.auth.QrLoginState
import app.bilume.core.auth.QrLoginTicket
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.GeetestResult
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.RiskSmsSendResult
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 登录页状态机：扫码为主流程，同时维护密码表单与风控二次验证（AUTH-01/07/10）。
 *
 * - 进入页面（[onScreenStarted]）才申请二维码；离开/后台（[onScreenStopped]）立即取消轮询。
 * - 扫码状态通过 [AuthRepository.awaitQrLogin] 轮询，重复 Waiting 不刷新界面。
 * - 密码安全验证失败只呈现说明并引导扫码，不伪造成功，也不自动重试。
 */
class LoginViewModel(
    private val authRepository: AuthRepository,
    private val qrEncoder: (String) -> QrImage = QrEncoder::encode,
    private val encoderDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val pollIntervalMs: Long = QR_POLL_INTERVAL_MS,
    private val qrTimeoutMs: Long = QR_LOGIN_TIMEOUT_MS,
    private val riskCooldownSeconds: Int = RISK_COOLDOWN_SECONDS,
    private val smsCooldownSeconds: Int = SMS_COUNTDOWN_SECONDS,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private val _effects = Channel<LoginEffect>(Channel.BUFFERED)
    val effects: Flow<LoginEffect> = _effects.receiveAsFlow()

    private var screenActive: Boolean = false
    private var qrJob: Job? = null
    private var qrTicket: QrLoginTicket? = null
    private var qrTicketIssuedAtMs: Long = 0L
    private var passwordJob: Job? = null
    private var smsSendJob: Job? = null
    private var smsLoginJob: Job? = null
    private var smsCountdownJob: Job? = null
    private var countriesJob: Job? = null
    private var countriesLoaded: Boolean = false
    private var riskSendJob: Job? = null
    private var riskVerifyJob: Job? = null
    private var riskCountdownJob: Job? = null
    private var pendingCaptcha: PendingCaptcha? = null

    private val captchaFailureMessage: UiMessage =
        UiMessage(title = "安全验证失败", description = "请重试", canRetry = true)

    private data class PendingCaptcha(
        val deferred: CompletableDeferred<GeetestSolveResult>,
        val token: String,
    )

    // ---- 生命周期 ----

    fun onScreenStarted() {
        if (authRepository.authState.value is AuthState.LoggedIn) {
            _effects.trySend(LoginEffect.LoggedIn)
            return
        }
        screenActive = true
        when (_uiState.value.selectedTab) {
            LoginTab.Qr -> resumeOrStartQr()
            LoginTab.Password -> Unit
            LoginTab.Sms -> {
                ensureCountriesLoaded()
                resumeSmsCountdownIfNeeded()
            }
        }
        resumeRiskCountdownIfNeeded()
    }

    fun onScreenStopped() {
        screenActive = false
        qrJob?.cancel()
        qrJob = null
        passwordJob?.cancel()
        passwordJob = null
        smsSendJob?.cancel()
        smsSendJob = null
        smsLoginJob?.cancel()
        smsLoginJob = null
        smsCountdownJob?.cancel()
        smsCountdownJob = null
        countriesJob?.cancel()
        countriesJob = null
        riskSendJob?.cancel()
        riskSendJob = null
        riskVerifyJob?.cancel()
        riskVerifyJob = null
        riskCountdownJob?.cancel()
        riskCountdownJob = null
        cancelCaptchaFlow()
        _uiState.update { state ->
            state.copy(
                password = state.password.copy(isSubmitting = false),
                sms = state.sms.copy(
                    isSending = false,
                    isSubmitting = false,
                    isLoadingCountries = false,
                ),
                riskVerification = state.riskVerification?.copy(
                    isSending = false,
                    isSubmitting = false,
                ),
            )
        }
    }

    override fun onCleared() {
        cancelCaptchaFlow()
        super.onCleared()
    }

    // ---- 标签页 ----

    fun onTabSelected(tab: LoginTab) {
        val previous = _uiState.value.selectedTab
        if (previous == tab) {
            if (tab == LoginTab.Qr) resumeOrStartQr()
            return
        }
        cancelFormFlows()
        cancelRiskFlow()
        cancelCaptchaFlow()
        _uiState.update {
            it.copy(
                selectedTab = tab,
                securityChallenge = null,
                riskVerification = null,
                password = it.password.copy(isSubmitting = false),
                sms = it.sms.copy(isSending = false, isSubmitting = false),
            )
        }
        if (previous == LoginTab.Qr) {
            qrJob?.cancel()
            qrJob = null
        }
        when (tab) {
            LoginTab.Qr -> resumeOrStartQr()
            LoginTab.Password -> Unit
            LoginTab.Sms -> {
                ensureCountriesLoaded()
                resumeSmsCountdownIfNeeded()
            }
        }
    }

    /** 切换扫码协议：TV（默认）或网页手机扫码。 */
    fun onQrModeSelected(mode: QrLoginMode) {
        if (_uiState.value.qrMode == mode) return
        qrJob?.cancel()
        qrJob = null
        qrTicket = null
        _uiState.update { state ->
            state.copy(
                qrMode = mode,
                qr = QrCodeState.Idle,
            )
        }
        if (_uiState.value.selectedTab == LoginTab.Qr && screenActive) requestNewQr()
    }

    /** 从安全验证说明或过期态切回扫码，并立即生成新二维码。 */
    fun onUseQrInstead() {
        cancelFormFlows()
        cancelRiskFlow()
        cancelCaptchaFlow()
        _uiState.update { state ->
            state.copy(
                selectedTab = LoginTab.Qr,
                securityChallenge = null,
                riskVerification = null,
                password = state.password.copy(isSubmitting = false, error = null),
                sms = state.sms.copy(isSending = false, isSubmitting = false, error = null),
            )
        }
        qrJob?.cancel()
        qrJob = null
        qrTicket = null
        if (screenActive) requestNewQr() else _uiState.update { it.copy(qr = QrCodeState.Idle) }
    }

    // ---- 扫码登录 ----

    fun onQrRefresh() {
        qrJob?.cancel()
        qrJob = null
        qrTicket = null
        _uiState.update { it.copy(qr = QrCodeState.LoadingQr) }
        if (screenActive) requestNewQr() else _uiState.update { it.copy(qr = QrCodeState.Idle) }
    }

    private fun resumeOrStartQr() {
        if (!screenActive || qrJob?.isActive == true) return
        when (_uiState.value.qr) {
            QrCodeState.Idle, QrCodeState.LoadingQr -> requestNewQr()
            is QrCodeState.QrReady -> {
                val ticket = qrTicket
                if (ticket == null) {
                    requestNewQr()
                    return
                }
                val elapsed = (clock() - qrTicketIssuedAtMs).coerceAtLeast(0L)
                val remaining = qrTimeoutMs - elapsed
                if (remaining <= 0L) {
                    qrTicket = null
                    _uiState.update { it.copy(qr = QrCodeState.Expired) }
                } else {
                    qrJob = viewModelScope.launch { runQrPoll(ticket, remaining) }
                }
            }

            QrCodeState.Expired, is QrCodeState.Error -> Unit
        }
    }

    private fun requestNewQr() {
        if (!screenActive) {
            _uiState.update { it.copy(qr = QrCodeState.Idle) }
            return
        }
        if (qrJob?.isActive == true) return
        qrTicket = null
        _uiState.update { it.copy(qr = QrCodeState.LoadingQr) }
        qrJob = viewModelScope.launch {
            var pendingTicket: QrLoginTicket? = null
            var pollingStarted = false
            try {
                val request = requestWithTimeout(
                    onTimeout = { AppResult.Failure(AppError.Timeout) },
                    onFailure = { AppResult.Failure(AppError.Unknown(null)) },
                ) {
                    val result = authRepository.requestQrLogin(_uiState.value.qrMode)
                    if (result is AppResult.Success) pendingTicket = result.value
                    result
                }
                currentCoroutineContext().ensureActive()
                when (request) {
                    is AppResult.Failure -> _uiState.update {
                        it.copy(qr = QrCodeState.Error(request.error.toUiMessage()))
                    }

                    is AppResult.Success -> {
                        val ticket = request.value
                        qrTicket = ticket
                        qrTicketIssuedAtMs = clock()
                        val image = try {
                            withContext(encoderDispatcher) { qrEncoder(ticket.qrUrl) }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Throwable) {
                            qrTicket = null
                            _uiState.update {
                                it.copy(
                                    qr = QrCodeState.Error(
                                        UiMessage(
                                            title = "无法生成二维码",
                                            description = "点击重试，或改用密码登录",
                                            canRetry = true,
                                        ),
                                    ),
                                )
                            }
                            return@launch
                        }
                        currentCoroutineContext().ensureActive()
                        _uiState.update {
                            it.copy(qr = QrCodeState.QrReady(ticket.qrUrl, image, QrScanStatus.Waiting))
                        }
                        pollingStarted = true
                        runQrPoll(ticket, qrTimeoutMs)
                    }
                }
            } finally {
                val pending = pendingTicket
                if (pending != null && !pollingStarted) {
                    withContext(NonCancellable) {
                        authRepository.abortQrLogin(pending.key, pending.mode)
                    }
                }
            }
        }
    }

    private suspend fun runQrPoll(ticket: QrLoginTicket, timeoutMs: Long) {
        val terminal = try {
            authRepository.awaitQrLogin(
                ticket = ticket,
                pollIntervalMs = pollIntervalMs,
                timeoutMs = timeoutMs,
                onState = { state ->
                    when (state) {
                        QrLoginState.Waiting -> updateQrStatus(ticket.qrUrl, QrScanStatus.Waiting)
                        QrLoginState.Scanned -> updateQrStatus(ticket.qrUrl, QrScanStatus.Scanned)
                        else -> Unit
                    }
                },
            )
        } catch (timeout: TimeoutCancellationException) {
            qrTicket = null
            _uiState.update { it.copy(qr = QrCodeState.Error(AppError.Timeout.toUiMessage())) }
            return
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            qrTicket = null
            _uiState.update { it.copy(qr = QrCodeState.Error(AppError.Unknown(null).toUiMessage())) }
            return
        }
        currentCoroutineContext().ensureActive()
        when (terminal) {
            QrLoginState.Confirmed -> {
                qrTicket = null
                updateQrStatus(ticket.qrUrl, QrScanStatus.Confirmed)
                _effects.send(LoginEffect.LoggedIn)
            }

            QrLoginState.Expired -> {
                qrTicket = null
                _uiState.update { it.copy(qr = QrCodeState.Expired) }
            }

            is QrLoginState.Error -> {
                qrTicket = null
                _uiState.update { it.copy(qr = QrCodeState.Error(terminal.error.toUiMessage())) }
            }

            QrLoginState.Waiting, QrLoginState.Scanned -> Unit
        }
    }

    private fun updateQrStatus(url: String, status: QrScanStatus) {
        _uiState.update { state ->
            val qr = state.qr
            if (qr is QrCodeState.QrReady && qr.url == url) {
                state.copy(qr = qr.copy(status = status))
            } else {
                state
            }
        }
    }

    // ---- 密码登录 ----

    fun onUsernameChange(value: String) {
        _uiState.update { it.copy(password = it.password.copy(username = value, error = null)) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = it.password.copy(password = value, error = null)) }
    }

    fun onTogglePasswordVisibility() {
        _uiState.update { it.copy(password = it.password.copy(passwordVisible = !it.password.passwordVisible)) }
    }

    fun onSubmitPassword() {
        val form = _uiState.value.password
        if (form.isSubmitting) return
        if (_uiState.value.captchaPrompt != null) return
        val username = form.username.trim()
        if (username.isEmpty() || form.password.isEmpty()) {
            _uiState.update {
                it.copy(
                    password = it.password.copy(
                        error = UiMessage(
                            title = "请输入账号和密码",
                            description = "账号和密码都不能为空",
                            canRetry = true,
                        ),
                    ),
                )
            }
            return
        }
        _uiState.update { it.copy(password = it.password.copy(isSubmitting = true, error = null)) }
        passwordJob?.cancel()
        passwordJob = viewModelScope.launch {
            val captchaResult = requestWithTimeout(
                onTimeout = { AppResult.Failure(AppError.Timeout) },
                onFailure = { AppResult.Failure(AppError.Unknown(null)) },
            ) { authRepository.getCaptcha() }
            currentCoroutineContext().ensureActive()
            val geetest = when (captchaResult) {
                // 取验证码失败时回退 App 密码端点（无验证码首试），保持旧行为。
                is AppResult.Failure -> null
                is AppResult.Success -> {
                    val captcha = captchaResult.value
                    when (
                        val solved = solveCaptchaWithWebView(
                            kind = CaptchaPromptKind.Password,
                            title = "密码登录安全验证",
                            gt = captcha.geetest.gt,
                            challenge = captcha.geetest.challenge,
                            token = captcha.token,
                        )
                    ) {
                        is GeetestSolveResult.Solved -> solved.result
                        is GeetestSolveResult.Failed, is GeetestSolveResult.Unsupported -> {
                            _uiState.update {
                                it.copy(
                                    password = it.password.copy(
                                        isSubmitting = false,
                                        error = captchaFailureMessage,
                                    ),
                                )
                            }
                            return@launch
                        }

                        GeetestSolveResult.Cancelled -> {
                            _uiState.update {
                                it.copy(password = it.password.copy(isSubmitting = false))
                            }
                            return@launch
                        }
                    }
                }
            }
            val result = requestWithTimeout(
                onTimeout = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Timeout, AppError.Timeout)) },
                onFailure = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Server, AppError.Unknown(null))) },
            ) {
                authRepository.loginByPassword(
                    username = username,
                    password = form.password,
                    geetest = geetest,
                )
            }
            currentCoroutineContext().ensureActive()
            when (result) {
                is AuthResult.Success -> {
                    _uiState.update { it.copy(password = it.password.copy(isSubmitting = false, error = null)) }
                    _effects.send(LoginEffect.LoggedIn)
                }

                is AuthResult.Failure -> handlePasswordFailure(result.error)
            }
        }
    }

    private fun riskChallengeFrom(error: AuthError): RiskChallengeParams? {
        val typed = error as? AuthError.TypedError
        return if (typed?.kind == AuthErrorKind.RiskChallenge) {
            parseRiskChallengeUrl(typed.riskUrl)
        } else {
            null
        }
    }

    private fun handlePasswordFailure(error: AuthError) {
        val risk = riskChallengeFrom(error)
        if (risk != null) {
            _uiState.update {
                it.copy(
                    password = it.password.copy(isSubmitting = false, error = null),
                    securityChallenge = null,
                    riskVerification = RiskVerificationState(
                        tmpToken = risk.tmpToken,
                        requestId = risk.requestId,
                        source = risk.source,
                    ),
                )
            }
            return
        }
        when (val presentation = LoginErrorMapper.present(error)) {
            is AuthFailurePresentation.Message -> _uiState.update {
                it.copy(
                    password = it.password.copy(
                        isSubmitting = false,
                        error = presentation.message,
                    ),
                )
            }

            is AuthFailurePresentation.Challenge -> _uiState.update {
                it.copy(
                    password = it.password.copy(isSubmitting = false, error = null),
                    securityChallenge = presentation.challenge,
                )
            }
        }
    }

    // ---- 短信登录 ----

    private fun ensureCountriesLoaded() {
        if (!screenActive || countriesLoaded || countriesJob?.isActive == true) return
        _uiState.update { it.copy(sms = it.sms.copy(isLoadingCountries = true, countryLoadFailed = false)) }
        countriesJob = viewModelScope.launch {
            val result = requestWithTimeout(
                onTimeout = { AppResult.Failure(AppError.Timeout) },
                onFailure = { AppResult.Failure(AppError.Unknown(null)) },
            ) { authRepository.getSmsCountries() }
            currentCoroutineContext().ensureActive()
            when (result) {
                is AppResult.Success -> {
                    val seen = HashSet<String>()
                    val options = buildList {
                        for (country in result.value.common + result.value.others) {
                            val cid = country.countryId.ifBlank { country.id.toString() }
                            val label = country.cname
                            if (cid.isBlank() || label.isBlank() || !seen.add(cid)) continue
                            add(CountryOption(cid = cid, label = "$label +$cid"))
                        }
                    }
                    val countries = options.ifEmpty { DEFAULT_COUNTRIES }
                    countriesLoaded = true
                    _uiState.update { state ->
                        val currentCid = state.sms.cid
                        val cid = if (countries.any { it.cid == currentCid }) currentCid else countries.first().cid
                        state.copy(
                            sms = state.sms.copy(
                                cid = cid,
                                countries = countries,
                                isLoadingCountries = false,
                                countryLoadFailed = false,
                            ),
                        )
                    }
                }

                is AppResult.Failure -> _uiState.update {
                    it.copy(sms = it.sms.copy(isLoadingCountries = false, countryLoadFailed = true))
                }
            }
        }
    }

    fun onReloadCountries() {
        countriesJob?.cancel()
        countriesJob = null
        countriesLoaded = false
        ensureCountriesLoaded()
    }

    fun onCountrySelected(cid: String) {
        _uiState.update {
            if (it.sms.countries.any { option -> option.cid == cid }) {
                it.copy(sms = it.sms.copy(cid = cid, error = null))
            } else {
                it
            }
        }
    }

    fun onTelChange(value: String) {
        _uiState.update { it.copy(sms = it.sms.copy(tel = value, error = null)) }
    }

    fun onSmsCodeChange(value: String) {
        _uiState.update { it.copy(sms = it.sms.copy(code = value, error = null)) }
    }

    fun onSendSmsCode() {
        val form = _uiState.value.sms
        if (form.isSending || form.isSubmitting || form.countdownSeconds > 0) return
        if (_uiState.value.captchaPrompt != null) return
        val tel = form.tel.trim()
        if (tel.isEmpty()) {
            _uiState.update {
                it.copy(
                    sms = it.sms.copy(
                        error = UiMessage(
                            title = "请输入手机号",
                            description = "填写手机号后获取验证码",
                            canRetry = true,
                        ),
                    ),
                )
            }
            return
        }
        _uiState.update {
            it.copy(sms = it.sms.copy(isSending = true, error = null, notice = null))
        }
        smsSendJob?.cancel()
        smsSendJob = viewModelScope.launch {
            val captchaResult = requestWithTimeout(
                onTimeout = { AppResult.Failure(AppError.Timeout) },
                onFailure = { AppResult.Failure(AppError.Unknown(null)) },
            ) { authRepository.getCaptcha() }
            currentCoroutineContext().ensureActive()
            val geetest = when (captchaResult) {
                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(sms = it.sms.copy(isSending = false, error = captchaFailureMessage))
                    }
                    return@launch
                }

                is AppResult.Success -> {
                    val captcha = captchaResult.value
                    when (
                        val solved = solveCaptchaWithWebView(
                            kind = CaptchaPromptKind.SmsSend,
                            title = "短信发送安全验证",
                            gt = captcha.geetest.gt,
                            challenge = captcha.geetest.challenge,
                            token = captcha.token,
                        )
                    ) {
                        is GeetestSolveResult.Solved -> solved.result
                        is GeetestSolveResult.Failed, is GeetestSolveResult.Unsupported -> {
                            _uiState.update {
                                it.copy(sms = it.sms.copy(isSending = false, error = captchaFailureMessage))
                            }
                            return@launch
                        }

                        GeetestSolveResult.Cancelled -> {
                            _uiState.update {
                                it.copy(sms = it.sms.copy(isSending = false))
                            }
                            return@launch
                        }
                    }
                }
            }
            val result = requestWithTimeout(
                onTimeout = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Timeout, AppError.Timeout)) },
                onFailure = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Server, AppError.Unknown(null))) },
            ) {
                authRepository.sendSmsCode(cid = form.cid, tel = tel, geetest = geetest)
            }
            currentCoroutineContext().ensureActive()
            when (result) {
                is AuthResult.Success -> {
                    _uiState.update {
                        it.copy(
                            sms = it.sms.copy(
                                isSending = false,
                                captchaKey = result.value.captchaKey,
                                notice = "验证码已发送，5 分钟内有效",
                                error = null,
                            ),
                        )
                    }
                    startSmsCountdown(smsCooldownSeconds)
                }

                is AuthResult.Failure -> when (val presentation = LoginErrorMapper.present(result.error)) {
                    is AuthFailurePresentation.Message -> _uiState.update {
                        it.copy(sms = it.sms.copy(isSending = false, error = presentation.message))
                    }

                    is AuthFailurePresentation.Challenge -> _uiState.update {
                        it.copy(
                            sms = it.sms.copy(isSending = false, error = null),
                            securityChallenge = presentation.challenge,
                        )
                    }
                }
            }
        }
    }

    fun onSubmitSmsLogin() {
        val form = _uiState.value.sms
        if (form.isSubmitting || form.isSending) return
        val tel = form.tel.trim()
        val code = form.code.trim()
        val captchaKey = form.captchaKey
        val validationError = when {
            tel.isEmpty() -> UiMessage("请输入手机号", "填写手机号和验证码后登录", canRetry = true)
            code.isEmpty() -> UiMessage("请输入验证码", "填写短信验证码后登录", canRetry = true)
            captchaKey.isNullOrBlank() -> UiMessage("请先获取验证码", "点击获取验证码后再登录", canRetry = true)
            else -> null
        }
        if (validationError != null) {
            _uiState.update { it.copy(sms = it.sms.copy(error = validationError)) }
            return
        }
        _uiState.update { it.copy(sms = it.sms.copy(isSubmitting = true, error = null)) }
        smsLoginJob?.cancel()
        smsLoginJob = viewModelScope.launch {
            val result = requestWithTimeout(
                onTimeout = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Timeout, AppError.Timeout)) },
                onFailure = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Server, AppError.Unknown(null))) },
            ) {
                authRepository.loginBySms(
                    cid = form.cid,
                    tel = tel,
                    code = code,
                    captchaKey = captchaKey.orEmpty(),
                )
            }
            currentCoroutineContext().ensureActive()
            when (result) {
                is AuthResult.Success -> {
                    _uiState.update { it.copy(sms = it.sms.copy(isSubmitting = false, error = null)) }
                    _effects.send(LoginEffect.LoggedIn)
                }

                is AuthResult.Failure -> handleSmsLoginFailure(result.error)
            }
        }
    }

    private fun handleSmsLoginFailure(error: AuthError) {
        val risk = riskChallengeFrom(error)
        if (risk != null) {
            _uiState.update {
                it.copy(
                    sms = it.sms.copy(isSubmitting = false, error = null),
                    securityChallenge = null,
                    riskVerification = RiskVerificationState(
                        tmpToken = risk.tmpToken,
                        requestId = risk.requestId,
                        source = risk.source,
                    ),
                )
            }
            return
        }
        when (val presentation = LoginErrorMapper.present(error)) {
            is AuthFailurePresentation.Message -> {
                val expired = error is AuthError.TypedError && error.kind == AuthErrorKind.SmsCodeExpired
                if (expired) {
                    smsCountdownJob?.cancel()
                    smsCountdownJob = null
                }
                _uiState.update { state ->
                    state.copy(
                        sms = state.sms.copy(
                            isSubmitting = false,
                            error = presentation.message,
                            captchaKey = if (expired) null else state.sms.captchaKey,
                            countdownSeconds = if (expired) 0 else state.sms.countdownSeconds,
                            notice = if (expired) null else state.sms.notice,
                        ),
                    )
                }
            }

            is AuthFailurePresentation.Challenge -> _uiState.update {
                it.copy(
                    sms = it.sms.copy(isSubmitting = false, error = null),
                    securityChallenge = presentation.challenge,
                )
            }
        }
    }

    private fun startSmsCountdown(seconds: Int) {
        smsCountdownJob?.cancel()
        smsCountdownJob = null
        _uiState.update { it.copy(sms = it.sms.copy(countdownSeconds = seconds.coerceAtLeast(0))) }
        resumeSmsCountdownIfNeeded()
    }

    private fun resumeSmsCountdownIfNeeded() {
        if (!screenActive || smsCountdownJob?.isActive == true) return
        if (_uiState.value.sms.countdownSeconds <= 0) return
        smsCountdownJob = viewModelScope.launch {
            while (true) {
                val current = _uiState.value.sms
                if (current.countdownSeconds <= 0) break
                delay(1_000L)
                _uiState.update { state ->
                    state.copy(
                        sms = state.sms.copy(
                            countdownSeconds = (state.sms.countdownSeconds - 1).coerceAtLeast(0),
                        ),
                    )
                }
            }
        }
    }

    // ---- 极验 WebView 验证码流程 ----

    fun onCaptchaSolved(validate: String, seccode: String, challenge: String) {
        val pending = pendingCaptcha ?: return
        if (!isAcceptableCaptchaField(validate) ||
            !isAcceptableCaptchaField(seccode) ||
            !isAcceptableCaptchaField(challenge)
        ) {
            onCaptchaFailed()
            return
        }
        val solved = GeetestResult(
            token = pending.token,
            challenge = challenge,
            validate = validate,
            seccode = seccode,
        )
        if (!pending.deferred.complete(GeetestSolveResult.Solved(solved))) return
        pendingCaptcha = null
        _uiState.update { it.copy(captchaPrompt = null) }
    }

    fun onCaptchaCancelled() {
        val pending = pendingCaptcha
        pendingCaptcha = null
        pending?.deferred?.complete(GeetestSolveResult.Cancelled)
        _uiState.update { state ->
            state.copy(
                captchaPrompt = null,
                password = state.password.copy(isSubmitting = false),
                sms = state.sms.copy(isSending = false),
                riskVerification = state.riskVerification?.copy(isSending = false),
            )
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun onCaptchaFailed(reason: String? = null) {
        val pending = pendingCaptcha ?: return
        if (!pending.deferred.complete(GeetestSolveResult.Failed())) return
        pendingCaptcha = null
        _uiState.update { state ->
            state.copy(
                captchaPrompt = state.captchaPrompt?.copy(
                    isLoading = false,
                    error = captchaFailureMessage,
                    retryable = true,
                ),
            )
        }
    }

    private fun isAcceptableCaptchaField(value: String): Boolean =
        value.isNotBlank() &&
            value.length <= CAPTCHA_RESULT_MAX_LENGTH &&
            value.none { it.isISOControl() }

    private suspend fun solveCaptchaWithWebView(
        kind: CaptchaPromptKind,
        title: String,
        gt: String,
        challenge: String,
        token: String,
    ): GeetestSolveResult {
        if (gt.isBlank() || challenge.isBlank()) return GeetestSolveResult.Failed()
        val deferred = CompletableDeferred<GeetestSolveResult>()
        val pending = PendingCaptcha(deferred = deferred, token = token)
        pendingCaptcha?.deferred?.complete(GeetestSolveResult.Cancelled)
        pendingCaptcha = pending
        _uiState.update { state ->
            state.copy(
                captchaPrompt = CaptchaPromptState(
                    gt = gt,
                    challenge = challenge,
                    kind = kind,
                    title = title,
                    isLoading = true,
                ),
            )
        }
        try {
            val configResult = requestWithTimeout(
                onTimeout = { AppResult.Failure(AppError.Timeout) },
                onFailure = { AppResult.Failure(AppError.Unknown(null)) },
            ) { authRepository.getGeetestClientConfig(gt, challenge) }
            currentCoroutineContext().ensureActive()
            when (configResult) {
                is AppResult.Failure -> {
                    if (pendingCaptcha !== pending) return GeetestSolveResult.Cancelled
                    pendingCaptcha = null
                    _uiState.update { state ->
                        state.copy(
                            captchaPrompt = state.captchaPrompt
                                ?.takeIf { it.gt == gt && it.challenge == challenge }
                                ?.copy(
                                    isLoading = false,
                                    error = captchaFailureMessage,
                                    retryable = true,
                                ),
                        )
                    }
                    return GeetestSolveResult.Failed(error = configResult.error)
                }

                is AppResult.Success -> {
                    if (pendingCaptcha !== pending) return GeetestSolveResult.Cancelled
                    val configJson = configResult.value.configJson
                    if (configJson.isBlank()) {
                        pendingCaptcha = null
                        _uiState.update { state ->
                            state.copy(
                                captchaPrompt = state.captchaPrompt
                                    ?.takeIf { it.gt == gt && it.challenge == challenge }
                                    ?.copy(
                                        isLoading = false,
                                        error = captchaFailureMessage,
                                        retryable = true,
                                    ),
                            )
                        }
                        return GeetestSolveResult.Failed()
                    }
                    _uiState.update { state ->
                        val prompt = state.captchaPrompt
                            ?.takeIf { it.gt == gt && it.challenge == challenge }
                            ?: return@update state
                        state.copy(
                            captchaPrompt = prompt.copy(
                                configJson = configJson,
                                isLoading = false,
                                error = null,
                            ),
                        )
                    }
                }
            }
            return deferred.await()
        } finally {
            if (pendingCaptcha === pending) pendingCaptcha = null
        }
    }

    private fun cancelCaptchaFlow() {
        val pending = pendingCaptcha
        pendingCaptcha = null
        pending?.deferred?.complete(GeetestSolveResult.Cancelled)
        _uiState.update { it.copy(captchaPrompt = null) }
    }

    private fun cancelFormFlows() {
        passwordJob?.cancel()
        passwordJob = null
        smsSendJob?.cancel()
        smsSendJob = null
        smsLoginJob?.cancel()
        smsLoginJob = null
    }

    // ---- 风控二次验证（原生手机号校验） ----

    fun onRiskCodeChange(value: String) {
        _uiState.update { state ->
            state.copy(riskVerification = state.riskVerification?.copy(code = value, error = null))
        }
    }

    fun onRiskSendCode() {
        val risk = _uiState.value.riskVerification ?: return
        if (risk.isSending || risk.isSubmitting || risk.countdownSeconds > 0) return
        if (_uiState.value.captchaPrompt != null) return
        _uiState.update {
            it.copy(
                riskVerification = it.riskVerification?.copy(
                    isSending = true,
                    error = null,
                    notice = null,
                ),
            )
        }
        riskSendJob?.cancel()
        riskSendJob = viewModelScope.launch {
            val captchaResult = requestWithTimeout(
                onTimeout = { AppResult.Failure(AppError.Timeout) },
                onFailure = { AppResult.Failure(AppError.Unknown(null)) },
            ) { authRepository.riskCaptcha() }
            currentCoroutineContext().ensureActive()
            val captcha = when (captchaResult) {
                is AppResult.Failure -> {
                    _uiState.update { state ->
                        state.copy(
                            riskVerification = state.riskVerification?.copy(
                                isSending = false,
                                error = LoginErrorMapper.riskSendFailure(captchaResult.error),
                            ),
                        )
                    }
                    return@launch
                }

                is AppResult.Success -> captchaResult.value
            }
            val type = captcha.recaptchaType.trim().lowercase()
            if (type !in SUPPORTED_RISK_CAPTCHA_TYPES) {
                _uiState.update { state ->
                    state.copy(
                        riskVerification = state.riskVerification?.copy(
                            isSending = false,
                            error = UiMessage(
                                title = "暂不支持该安全验证",
                                description = "请改用扫码登录",
                                canRetry = true,
                            ),
                        ),
                    )
                }
                return@launch
            }
            if (captcha.gt.isBlank() || captcha.challenge.isBlank()) {
                _uiState.update { state ->
                    state.copy(
                        riskVerification = state.riskVerification?.copy(
                            isSending = false,
                            error = UiMessage(
                                title = "安全验证参数无效",
                                description = "请关闭后重试或改用扫码登录",
                                canRetry = true,
                            ),
                        ),
                    )
                }
                return@launch
            }
            val solved = solveCaptchaWithWebView(
                kind = CaptchaPromptKind.RiskSms,
                title = "手机号验证安全验证",
                gt = captcha.gt,
                challenge = captcha.challenge,
                token = captcha.recaptchaToken,
            )
            val result: AppResult<RiskSmsSendResult> = when (solved) {
                is GeetestSolveResult.Solved -> requestWithTimeout(
                    onTimeout = { AppResult.Failure(AppError.Timeout) },
                    onFailure = { AppResult.Failure(AppError.Unknown(null)) },
                ) {
                    authRepository.riskSmsSend(
                        tmpCode = risk.tmpToken,
                        recaptchaToken = captcha.recaptchaToken,
                        geeChallenge = solved.result.challenge,
                        geeValidate = solved.result.validate,
                        geeSeccode = solved.result.seccode,
                    )
                }

                is GeetestSolveResult.Failed, is GeetestSolveResult.Unsupported -> {
                    _uiState.update { state ->
                        state.copy(
                            riskVerification = state.riskVerification?.copy(
                                isSending = false,
                                error = captchaFailureMessage,
                            ),
                        )
                    }
                    return@launch
                }

                GeetestSolveResult.Cancelled -> {
                    _uiState.update { state ->
                        state.copy(
                            riskVerification = state.riskVerification?.copy(isSending = false),
                        )
                    }
                    return@launch
                }
            }
            currentCoroutineContext().ensureActive()
            when (result) {
                is AppResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            riskVerification = state.riskVerification?.copy(
                                isSending = false,
                                captchaKey = result.value.captchaKey,
                                notice = "验证码已发送，5 分钟内有效",
                                error = null,
                            ),
                        )
                    }
                    if (_uiState.value.riskVerification != null) startRiskCountdown(riskCooldownSeconds)
                }

                is AppResult.Failure -> _uiState.update { state ->
                    state.copy(
                        riskVerification = state.riskVerification?.copy(
                            isSending = false,
                            error = LoginErrorMapper.riskSendFailure(result.error),
                        ),
                    )
                }
            }
        }
    }

    fun onRiskVerifySubmit() {
        val risk = _uiState.value.riskVerification ?: return
        if (risk.isSubmitting || risk.isSending) return
        val code = risk.code.trim()
        val captchaKey = risk.captchaKey
        val validationError = when {
            code.isEmpty() -> UiMessage("请输入验证码", "填写短信验证码后继续", canRetry = true)
            captchaKey.isNullOrBlank() -> UiMessage("请先获取验证码", "点击获取验证码后再验证", canRetry = true)
            else -> null
        }
        if (validationError != null) {
            _uiState.update { state ->
                state.copy(
                    riskVerification = state.riskVerification?.copy(error = validationError),
                )
            }
            return
        }
        _uiState.update { state ->
            state.copy(
                riskVerification = state.riskVerification?.copy(
                    isSubmitting = true,
                    error = null,
                ),
            )
        }
        riskVerifyJob?.cancel()
        riskVerifyJob = viewModelScope.launch {
            val verified = requestWithTimeout(
                onTimeout = { AppResult.Failure(AppError.Timeout) },
                onFailure = { AppResult.Failure(AppError.Unknown(null)) },
            ) {
                authRepository.riskTelVerify(
                    tmpCode = risk.tmpToken,
                    captchaKey = captchaKey.orEmpty(),
                    code = code,
                    requestId = risk.requestId,
                )
            }
            currentCoroutineContext().ensureActive()
            val verifyCode = when (verified) {
                is AppResult.Failure -> {
                    _uiState.update { state ->
                        state.copy(
                            riskVerification = state.riskVerification?.copy(
                                isSubmitting = false,
                                error = LoginErrorMapper.riskVerifyFailure(verified.error),
                            ),
                        )
                    }
                    return@launch
                }

                is AppResult.Success -> verified.value.code
            }
            if (verifyCode.isBlank()) {
                _uiState.update { state ->
                    state.copy(
                        riskVerification = state.riskVerification?.copy(
                            isSubmitting = false,
                            error = UiMessage(
                                title = "安全验证失败",
                                description = "重新获取验证码或改用扫码登录",
                                canRetry = true,
                            ),
                        ),
                    )
                }
                return@launch
            }
            val exchange = requestWithTimeout(
                onTimeout = {
                    AuthResult.Failure(
                        AuthError.TypedError(AuthErrorKind.Timeout, AppError.Timeout),
                    )
                },
                onFailure = {
                    AuthResult.Failure(
                        AuthError.TypedError(AuthErrorKind.Server, AppError.Unknown(null)),
                    )
                },
            ) {
                authRepository.exchangeRiskCookie(verifyCode)
            }
            currentCoroutineContext().ensureActive()
            when (exchange) {
                is AuthResult.Success -> {
                    cancelRiskFlow()
                    _uiState.update { state ->
                        state.copy(
                            riskVerification = null,
                            password = state.password.copy(isSubmitting = false, error = null),
                        )
                    }
                    _effects.send(LoginEffect.LoggedIn)
                }

                is AuthResult.Failure -> when (val presentation = LoginErrorMapper.present(exchange.error)) {
                    is AuthFailurePresentation.Message -> _uiState.update { state ->
                        state.copy(
                            riskVerification = state.riskVerification?.copy(
                                isSubmitting = false,
                                error = presentation.message,
                            ),
                        )
                    }

                    is AuthFailurePresentation.Challenge -> {
                        cancelRiskFlow()
                        _uiState.update { state ->
                            state.copy(
                                riskVerification = null,
                                password = state.password.copy(isSubmitting = false, error = null),
                                securityChallenge = presentation.challenge,
                            )
                        }
                    }
                }
            }
        }
    }

    fun onRiskCancel() {
        cancelRiskFlow()
        _uiState.update { it.copy(riskVerification = null) }
    }

    private fun cancelRiskFlow() {
        riskSendJob?.cancel()
        riskSendJob = null
        riskVerifyJob?.cancel()
        riskVerifyJob = null
        riskCountdownJob?.cancel()
        riskCountdownJob = null
    }

    private fun startRiskCountdown(seconds: Int) {
        riskCountdownJob?.cancel()
        riskCountdownJob = null
        _uiState.update { state ->
            state.copy(
                riskVerification = state.riskVerification?.copy(
                    countdownSeconds = seconds.coerceAtLeast(0),
                ),
            )
        }
        resumeRiskCountdownIfNeeded()
    }

    private fun resumeRiskCountdownIfNeeded() {
        if (!screenActive || riskCountdownJob?.isActive == true) return
        val risk = _uiState.value.riskVerification ?: return
        if (risk.countdownSeconds <= 0) return
        riskCountdownJob = viewModelScope.launch {
            while (true) {
                val current = _uiState.value.riskVerification ?: break
                if (current.countdownSeconds <= 0) break
                delay(1_000L)
                _uiState.update { state ->
                    state.copy(
                        riskVerification = state.riskVerification?.let { current ->
                            current.copy(
                                countdownSeconds = (current.countdownSeconds - 1).coerceAtLeast(0),
                            )
                        },
                    )
                }
            }
        }
    }

    /**
     * 登录请求统一超时与异常边界：超时与业务异常分别映射到调用方提供的失败结果，
     * 协程取消原样抛出，避免把页面离开等取消当成请求失败。
     */
    private suspend fun <T : Any> requestWithTimeout(
        onTimeout: () -> T,
        onFailure: () -> T,
        block: suspend () -> T,
    ): T = try {
        withTimeoutOrNull(ProtocolConfig.REQUEST_TIMEOUT_MS) { block() } ?: onTimeout()
    } catch (timeout: TimeoutCancellationException) {
        onTimeout()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        onFailure()
    }

    fun onDismissSecurityChallenge() {
        _uiState.update { it.copy(securityChallenge = null) }
    }

    companion object {
        private val SUPPORTED_RISK_CAPTCHA_TYPES = setOf("", "geetest", "geetest3")

        fun factory(authRepository: AuthRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { LoginViewModel(authRepository) }
        }
    }
}
