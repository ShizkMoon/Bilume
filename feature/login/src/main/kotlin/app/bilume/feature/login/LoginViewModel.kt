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
import app.bilume.core.auth.QR_LOGIN_TIMEOUT_MS
import app.bilume.core.auth.QR_POLL_INTERVAL_MS
import app.bilume.core.auth.QrLoginState
import app.bilume.core.auth.QrLoginTicket
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.ui.UiMessage
import app.bilume.core.ui.toUiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
 * 登录页状态机：扫码为主流程，同时维护密码与短信表单（AUTH-01/07/08/10）。
 *
 * - 进入页面（[onScreenStarted]）才申请二维码；离开/后台（[onScreenStopped]）立即取消轮询。
 * - 扫码状态通过 [AuthRepository.awaitQrLogin] 轮询，重复 Waiting 不刷新界面。
 * - 密码/短信安全验证失败只呈现说明并引导扫码，不伪造成功，也不自动重试。
 */
class LoginViewModel(
    private val authRepository: AuthRepository,
    private val qrEncoder: (String) -> QrImage = QrEncoder::encode,
    private val encoderDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val pollIntervalMs: Long = QR_POLL_INTERVAL_MS,
    private val qrTimeoutMs: Long = QR_LOGIN_TIMEOUT_MS,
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
    private var countdownJob: Job? = null
    private var countriesJob: Job? = null
    private var countriesLoaded: Boolean = false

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
                resumeCountdownIfNeeded()
            }
        }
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
        countdownJob?.cancel()
        countdownJob = null
        countriesJob?.cancel()
        countriesJob = null
        _uiState.update { state ->
            state.copy(
                password = state.password.copy(isSubmitting = false),
                sms = state.sms.copy(
                    isSending = false,
                    isSubmitting = false,
                    isLoadingCountries = false,
                ),
            )
        }
    }

    // ---- 标签页 ----

    fun onTabSelected(tab: LoginTab) {
        val previous = _uiState.value.selectedTab
        if (previous == tab) {
            if (tab == LoginTab.Qr) resumeOrStartQr()
            return
        }
        _uiState.update { it.copy(selectedTab = tab, securityChallenge = null) }
        if (previous == LoginTab.Qr) {
            qrJob?.cancel()
            qrJob = null
        }
        when (tab) {
            LoginTab.Qr -> resumeOrStartQr()
            LoginTab.Password -> Unit
            LoginTab.Sms -> {
                ensureCountriesLoaded()
                resumeCountdownIfNeeded()
            }
        }
    }

    /** 从安全验证说明或过期态切回扫码，并立即生成新二维码。 */
    fun onUseQrInstead() {
        _uiState.update { state ->
            state.copy(
                selectedTab = LoginTab.Qr,
                securityChallenge = null,
                password = state.password.copy(error = null),
                sms = state.sms.copy(error = null),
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
            val request = requestWithTimeout(
                onTimeout = { AppResult.Failure(AppError.Timeout) },
                onFailure = { AppResult.Failure(AppError.Unknown(null)) },
            ) { authRepository.requestQrLogin() }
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
                                        description = "点击重试，或改用密码、短信登录",
                                        canRetry = true,
                                    ),
                                ),
                            )
                        }
                        return@launch
                    }
                    _uiState.update {
                        it.copy(qr = QrCodeState.QrReady(ticket.qrUrl, image, QrScanStatus.Waiting))
                    }
                    runQrPoll(ticket, qrTimeoutMs)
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
            val result = requestWithTimeout(
                onTimeout = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Timeout, AppError.Timeout)) },
                onFailure = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Server, AppError.Unknown(null))) },
            ) { authRepository.loginByPassword(username = username, password = form.password) }
            currentCoroutineContext().ensureActive()
            when (result) {
                is AuthResult.Success -> {
                    _uiState.update { it.copy(password = it.password.copy(isSubmitting = false, error = null)) }
                    _effects.send(LoginEffect.LoggedIn)
                }

                is AuthResult.Failure -> when (val presentation = LoginErrorMapper.present(result.error)) {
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
            val result = requestWithTimeout(
                onTimeout = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Timeout, AppError.Timeout)) },
                onFailure = { AuthResult.Failure(AuthError.TypedError(AuthErrorKind.Server, AppError.Unknown(null))) },
            ) { authRepository.sendSmsCode(cid = form.cid, tel = tel) }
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
                    startCountdown(smsCooldownSeconds)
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
        when (val presentation = LoginErrorMapper.present(error)) {
            is AuthFailurePresentation.Message -> {
                val expired = error is AuthError.TypedError && error.kind == AuthErrorKind.SmsCodeExpired
                if (expired) {
                    countdownJob?.cancel()
                    countdownJob = null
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

    private fun startCountdown(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = null
        _uiState.update { it.copy(sms = it.sms.copy(countdownSeconds = seconds.coerceAtLeast(0))) }
        resumeCountdownIfNeeded()
    }

    private fun resumeCountdownIfNeeded() {
        if (!screenActive || countdownJob?.isActive == true) return
        if (_uiState.value.sms.countdownSeconds <= 0) return
        countdownJob = viewModelScope.launch {
            while (_uiState.value.sms.countdownSeconds > 0) {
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

    fun onDismissSecurityChallenge() {
        _uiState.update { it.copy(securityChallenge = null) }
    }

    companion object {
        fun factory(authRepository: AuthRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { LoginViewModel(authRepository) }
        }
    }
}
