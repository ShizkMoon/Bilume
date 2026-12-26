package app.bilume.core.auth

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.toAppError
import app.bilume.core.datastore.SessionData
import app.bilume.core.datastore.SessionManager
import app.bilume.core.network.AuthCookieGuard
import app.bilume.core.network.BiliApi
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.CookieStore
import app.bilume.core.network.GeetestClientConfig
import app.bilume.core.network.GeetestResult
import app.bilume.core.network.LoginResult
import app.bilume.core.network.NavState
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.QrPoll
import app.bilume.core.network.QrPollStatus
import app.bilume.core.network.RiskCaptcha
import app.bilume.core.network.RiskSmsSendResult
import app.bilume.core.network.RiskTelVerify
import app.bilume.core.network.SmsCountries
import app.bilume.core.network.SmsSendResult
import app.bilume.core.network.StoredCookie
import app.bilume.core.network.loginRequired
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * [AuthRepository] 默认实现（docs/PRD.md AUTH-01..AUTH-10、docs/technical-design.md §5.1/§5.9）。
 *
 * 构造器注入 [BiliApi]、[SessionManager]、[CookieStore] 与 [GeetestSolver]，便于用 fake 测试。
 * [cookieStore] 必须与网络层 `BiliCookieJar`、[SessionManager] 使用同一持久化存储，登录后
 * Cookie 由 jar 自动写回，本类在保存会话时把 Cookie 快照同步进 [SessionData]。
 */
class DefaultAuthRepository(
    private val api: BiliApi,
    private val sessionManager: SessionManager,
    private val cookieStore: CookieStore,
    private val geetestSolver: GeetestSolver = NativeGeetestSolver(),
    private val cookieGuard: AuthCookieGuard = AuthCookieGuard(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AuthRepository {
    private val _authState = MutableStateFlow<AuthState>(AuthState.Unknown)
    override val authState: StateFlow<AuthState> = _authState.asStateFlow()

    // 整条刷新链（cookieRefresh、nav、会话写回）按 single-flight 合并，避免并发重复请求与重复写会话。
    private val refreshFlight = SingleFlight<Long, AppResult<Unit>>()

    // 启动后台校验与个人页的按需恢复可能并发，合并为一次 nav 校验，避免重复请求与状态抖动。
    private val restoreFlight = SingleFlight<Unit, Unit>()

    // 认证 epoch 与 Cookie 写入边界共用同一守卫：登出、新尝试启动、会话提交均推进 epoch，
    // 旧请求捕获的 epoch 在 Cookie 落库前被原子拒绝，阻止陈旧 Set-Cookie/JSON Cookie 回写。
    private val authLock = Any()
    private val attemptMutex = Mutex()

    private data class LoginAttempt(
        val epoch: Long,
        val cookieSnapshot: List<StoredCookie>,
    )

    private data class ActiveQrAttempt(
        val key: String,
        val mode: QrLoginMode,
        val attempt: LoginAttempt,
    )

    // 新登录事务开始前的 Cookie 快照；成功提交或失败恢复后清空。
    private var loginBaseline: List<StoredCookie>? = null

    // 当前 loginBaseline 的归属事务 epoch；只有归属者能清理，避免已中止事务误清后续事务共享的基线。
    private var loginBaselineOwnerEpoch: Long? = null
    private var activeQrAttempt: ActiveQrAttempt? = null

    // ---- 会话恢复与登出 ----

    override suspend fun restoreLocal() {
        val epoch = cookieGuard.currentEpoch()
        when (val local = loadLocalRestore()) {
            LocalRestore.Empty -> publishIfCurrent(epoch, AuthState.Guest)
            LocalRestore.Cleared -> Unit
            is LocalRestore.Ready -> publishIfCurrent(epoch, local.cached ?: AuthState.Unknown)
        }
    }

    override suspend fun restore() {
        restoreFlight.run(Unit) { performRestore() }
    }

    private suspend fun performRestore() {
        val epoch = cookieGuard.currentEpoch()
        val local = when (val loaded = loadLocalRestore()) {
            LocalRestore.Empty -> {
                publishIfCurrent(epoch, AuthState.Guest)
                return
            }

            LocalRestore.Cleared -> return
            is LocalRestore.Ready -> loaded
        }
        val nav = withContext(cookieGuard.epochContext(epoch)) { callApi { api.nav() } }
        when (nav) {
            is AppResult.Failure -> {
                if (isLoginRequired(nav.error)) {
                    clearSessionIfCurrent(epoch)
                } else {
                    // 后台校验临时失败时保留本地缓存或无缓存时的 Guest，不把已有登录态降级。
                    publishIfCurrent(epoch, local.cached ?: AuthState.Guest)
                }
            }

            is AppResult.Success -> {
                val state = nav.value
                if (state.isLogin && state.mid > 0) {
                    val merged = SessionData(
                        mid = state.mid,
                        uname = state.uname,
                        avatarUrl = state.face,
                        accessKey = local.session?.accessKey,
                        refreshToken = local.session?.refreshToken,
                        cookies = cookieStore.readAll().ifEmpty { local.effectiveCookies },
                    )
                    commitSessionIfCurrent(epoch, merged, state.toAuthState())
                } else {
                    clearSessionIfCurrent(epoch)
                }
            }
        }
    }

    private sealed interface LocalRestore {
        data object Empty : LocalRestore

        data object Cleared : LocalRestore

        data class Ready(
            val session: SessionData?,
            val effectiveCookies: List<StoredCookie>,
            val cached: AuthState.LoggedIn?,
        ) : LocalRestore
    }

    private fun loadLocalRestore(): LocalRestore = synchronized(authLock) {
        val session = sessionManager.load()
        val storedCookies = cookieStore.readAll()
        if (session == null && storedCookies.isEmpty()) return LocalRestore.Empty
        val effectiveCookies = storedCookies.ifEmpty { session?.cookies.orEmpty() }
        if (effectiveCookies.isEmpty()) {
            clearSession()
            return LocalRestore.Cleared
        }
        if (storedCookies.isEmpty()) {
            cookieStore.writeAll(effectiveCookies)
        }
        LocalRestore.Ready(
            session = session,
            effectiveCookies = effectiveCookies,
            cached = session?.toLoggedInOrNull(),
        )
    }

    override suspend fun logout() {
        attemptMutex.withLock {
            synchronized(authLock) {
                cookieGuard.advance()
                clearLoginBaselineLocked()
                activeQrAttempt = null
                _authState.value = AuthState.Guest
            }
            withContext(NonCancellable + ioDispatcher) {
                synchronized(authLock) { sessionManager.logout() }
            }
        }
    }

    override suspend fun handleAuthError(error: AppError, expectedEpoch: Long): Boolean {
        if (!isLoginRequired(error)) return false
        return clearSessionIfCurrent(expectedEpoch)
    }

    override fun currentAuthEpoch(): Long = cookieGuard.currentEpoch()

    // ---- 扫码登录 ----

    override suspend fun requestQrLogin(mode: QrLoginMode): AppResult<QrLoginTicket> {
        val path = if (mode == QrLoginMode.Tv) {
            ProtocolConfig.Paths.TV_QR_AUTH_CODE
        } else {
            ProtocolConfig.Paths.QR_GENERATE
        }
        val attempt = attemptMutex.withLock { openLoginAttemptLocked() }
        var registered = false
        try {
            val result = withContext(cookieGuard.epochContext(attempt.epoch)) {
                callApi {
                    if (mode == QrLoginMode.Tv) api.tvQrGenerate() else api.qrGenerate()
                }
            }
            return when (result) {
                is AppResult.Failure -> result
                is AppResult.Success -> {
                    val generated = result.value
                    if (generated.url.isBlank() || generated.qrcodeKey.isBlank()) {
                        AppResult.Failure(
                            AppError.Parse(path, "扫码响应缺少 url 或 key"),
                        )
                    } else {
                        val active = synchronized(authLock) {
                            if (cookieGuard.currentEpoch() != attempt.epoch) {
                                false
                            } else {
                                activeQrAttempt = ActiveQrAttempt(
                                    key = generated.qrcodeKey,
                                    mode = mode,
                                    attempt = attempt,
                                )
                                true
                            }
                        }
                        if (!active) {
                            AppResult.Failure(AppError.LoginRequired)
                        } else {
                            registered = true
                            AppResult.Success(
                                QrLoginTicket(qrUrl = generated.url, key = generated.qrcodeKey, mode = mode),
                            )
                        }
                    }
                }
            }
        } finally {
            if (!registered) {
                withContext(NonCancellable) { abortLoginAttempt(attempt) }
            }
        }
    }

    override suspend fun abortQrLogin(key: String, mode: QrLoginMode) {
        val active = synchronized(authLock) {
            activeQrAttempt?.takeIf {
                it.key == key && it.mode == mode && cookieGuard.currentEpoch() == it.attempt.epoch
            }
        } ?: return
        abortLoginAttempt(active.attempt)
    }

    override suspend fun pollQrLogin(key: String, mode: QrLoginMode): QrLoginState {
        if (key.isBlank()) {
            return QrLoginState.Error(
                AppError.Api(-400, "qrcode_key 不能为空", ApiErrorKind.Unknown),
            )
        }
        val attempt = acquireQrAttempt(key, mode)
        val state = try {
            withContext(cookieGuard.epochContext(attempt.epoch)) {
                when (
                    val result = callApi {
                        if (mode == QrLoginMode.Tv) api.tvQrPoll(key) else api.qrPoll(key)
                    }
                ) {
                    is AppResult.Failure -> QrLoginState.Error(result.error)
                    is AppResult.Success -> mapQrPoll(result.value, mode, attempt)
                }
            }
        } catch (cancellation: CancellationException) {
            withContext(NonCancellable) { abortLoginAttempt(attempt) }
            throw cancellation
        }
        return when (state) {
            QrLoginState.Waiting, QrLoginState.Scanned -> state
            QrLoginState.Confirmed -> {
                clearActiveQrAttempt(attempt)
                state
            }
            QrLoginState.Expired, is QrLoginState.Error -> {
                abortLoginAttempt(attempt)
                state
            }
        }
    }

    override suspend fun awaitQrLogin(
        ticket: QrLoginTicket,
        pollIntervalMs: Long,
        timeoutMs: Long,
        onState: suspend (QrLoginState) -> Unit,
    ): QrLoginState {
        val interval = pollIntervalMs.coerceAtLeast(1L)
        var lastNotified: QrLoginState? = null
        suspend fun notify(state: QrLoginState) {
            if (state != lastNotified) {
                lastNotified = state
                onState(state)
            }
        }
        var confirmed = false
        try {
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
            if (terminal != null) {
                confirmed = terminal is QrLoginState.Confirmed
                return terminal
            }
            val expired = QrLoginState.Expired
            notify(expired)
            return expired
        } finally {
            if (!confirmed) {
                withContext(NonCancellable) { abortActiveQrAttempt(ticket.key, ticket.mode) }
            }
        }
    }

    private suspend fun mapQrPoll(
        poll: QrPoll,
        mode: QrLoginMode,
        attempt: LoginAttempt,
    ): QrLoginState = when (poll.code) {
        QR_CODE_EXPIRED -> QrLoginState.Expired
        QR_CODE_SCANNED -> QrLoginState.Scanned
        QR_CODE_NOT_SCANNED, TV_QR_CODE_NOT_SCANNED -> QrLoginState.Waiting
        0 -> confirmQrLogin(poll, attempt)
        else -> when (poll.status) {
            QrPollStatus.Expired -> QrLoginState.Expired
            QrPollStatus.Scanned -> QrLoginState.Scanned
            QrPollStatus.NotScanned -> QrLoginState.Waiting
            QrPollStatus.Success -> confirmQrLogin(poll, attempt)
            QrPollStatus.Unknown -> QrLoginState.Error(
                AppError.Api(
                    code = poll.code,
                    message = poll.message.ifBlank {
                        if (mode == QrLoginMode.Tv) "未知扫码状态" else "未知扫码状态：${poll.code}"
                    },
                    kind = ApiErrorKind.Unknown,
                ),
            )
        }
    }

    private suspend fun confirmQrLogin(
        poll: QrPoll,
        attempt: LoginAttempt,
    ): QrLoginState =
        when (
            val outcome = completeLogin(
                attempt = attempt,
                refreshToken = poll.refreshToken,
                accessToken = poll.accessToken,
            )
        ) {
            is AuthResult.Success -> QrLoginState.Confirmed
            is AuthResult.Failure -> QrLoginState.Error(outcome.error.toAppError())
        }

    // ---- 密码与短信登录 ----

    override suspend fun getCaptcha(): AppResult<CaptchaInfo> = callApi { api.captcha() }

    override suspend fun getGeetestClientConfig(
        gt: String,
        challenge: String,
    ): AppResult<GeetestClientConfig> = callApi { api.geetestClientConfig(gt, challenge) }

    override suspend fun loginByPassword(
        username: String,
        password: String,
        geetest: GeetestResult?,
        keep: Boolean,
        goUrl: String?,
    ): AuthResult<AuthSession> {
        if (username.isBlank() || password.isEmpty()) {
            return AuthResult.Failure(
                AuthError.TypedError(
                    kind = AuthErrorKind.ParameterInvalid,
                    error = AppError.Api(-653, "用户名或密码不能为空", ApiErrorKind.Unknown),
                    message = "用户名或密码不能为空",
                ),
            )
        }
        return runLoginAttempt { attempt ->
            val solved = if (geetest == null) {
                null
            } else {
                when (val geetestResult = resolveGeetest(geetest)) {
                    is AuthResult.Failure -> return@runLoginAttempt geetestResult
                    is AuthResult.Success -> geetestResult.value
                }
            }
            val key = when (val keyResult = callApi { api.passwordKey() }) {
                is AppResult.Failure -> {
                    return@runLoginAttempt AuthResult.Failure(keyResult.error.toTypedAuthError())
                }

                is AppResult.Success -> keyResult.value
            }
            if (key.hash.isBlank() || key.key.isBlank()) {
                return@runLoginAttempt AuthResult.Failure(
                    AuthError.TypedError(
                        kind = AuthErrorKind.KeyError,
                        error = AppError.Parse(ProtocolConfig.Paths.PASSWORD_KEY, "web/key 缺少 hash 或 key"),
                        message = "登录公钥无效",
                    ),
                )
            }
            val login = callApi {
                if (solved == null) {
                    api.appPasswordLogin(
                        username = username,
                        password = password,
                        passwordKey = key,
                    )
                } else {
                    api.passwordLogin(
                        username = username,
                        password = password,
                        geetest = solved,
                        passwordKey = key,
                        keep = keep,
                        goUrl = goUrl,
                    )
                }
            }
            handleLoginResult(attempt, login)
        }
    }

    override suspend fun getSmsCountries(): AppResult<SmsCountries> = callApi { api.smsCountryList() }

    override suspend fun sendSmsCode(
        cid: String,
        tel: String,
        geetest: GeetestResult?,
        source: String,
    ): AuthResult<SmsSendResult> {
        if (cid.isBlank() || tel.isBlank()) {
            return AuthResult.Failure(
                AuthError.TypedError(
                    kind = AuthErrorKind.PhoneInvalid,
                    error = AppError.Api(1002, "手机号或区号不能为空", ApiErrorKind.Unknown),
                    message = "手机号或区号不能为空",
                ),
            )
        }
        val solved = when (val geetestResult = resolveGeetest(geetest)) {
            is AuthResult.Failure -> return geetestResult
            is AuthResult.Success -> geetestResult.value
        }
        val sent = callApi { api.smsSend(cid = cid, tel = tel, geetest = solved, source = source) }
        return when (sent) {
            is AppResult.Failure -> AuthResult.Failure(sent.error.toTypedAuthError())
            is AppResult.Success -> {
                if (sent.value.captchaKey.isBlank()) {
                    AuthResult.Failure(
                        AuthError.TypedError(
                            kind = AuthErrorKind.Parse,
                            error = AppError.Parse(ProtocolConfig.Paths.SMS_SEND, "sms/send 缺少 captcha_key"),
                            message = "短信发送响应无效",
                        ),
                    )
                } else {
                    AuthResult.Success(sent.value)
                }
            }
        }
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
        if (cid.isBlank() || tel.isBlank() || code.isBlank() || captchaKey.isBlank()) {
            return AuthResult.Failure(
                AuthError.TypedError(
                    kind = AuthErrorKind.ParameterInvalid,
                    error = AppError.Api(-653, "区号、手机号、验证码与 captcha_key 不能为空", ApiErrorKind.Unknown),
                    message = "短信登录参数不完整",
                ),
            )
        }
        return runLoginAttempt { attempt ->
            val login = callApi {
                api.smsLogin(
                    cid = cid,
                    tel = tel,
                    code = code,
                    captchaKey = captchaKey,
                    source = source,
                    keep = keep,
                    goUrl = goUrl,
                )
            }
            handleLoginResult(attempt, login)
        }
    }

    // ---- 会话刷新 ----

    override suspend fun refreshCookieIfNeeded(): AppResult<Unit> {
        val epoch = cookieGuard.currentEpoch()
        return refreshFlight.run(epoch) { performCookieRefresh(epoch) }
    }

    private suspend fun performCookieRefresh(epoch: Long): AppResult<Unit> {
        if (cookieGuard.currentEpoch() != epoch) {
            return AppResult.Failure(AppError.LoginRequired)
        }
        val previous = _authState.value
        if (previous !is AuthState.LoggedIn) {
            return AppResult.Failure(AppError.LoginRequired)
        }
        if (!publishIfCurrent(epoch, AuthState.Refreshing)) {
            return AppResult.Failure(AppError.LoginRequired)
        }
        return try {
            withContext(cookieGuard.epochContext(epoch)) {
                performBoundCookieRefresh(epoch, previous)
            }
        } catch (cancellation: CancellationException) {
            // 发布 Refreshing 后、进入刷新体前被取消时不会走 performBoundCookieRefresh 的回滚。
            rollbackRefreshingIfCurrent(epoch, previous)
            throw cancellation
        }
    }

    private suspend fun performBoundCookieRefresh(epoch: Long, previous: AuthState): AppResult<Unit> {
        try {
            val refreshed = when (val result = callApi { api.cookieRefresh() }) {
                is AppResult.Failure -> {
                    if (isLoginRequired(result.error)) {
                        if (!clearSessionIfCurrent(epoch)) rollbackRefreshing(previous)
                    } else if (!publishIfCurrent(epoch, previous)) {
                        rollbackRefreshing(previous)
                    }
                    return result
                }

                is AppResult.Success -> result.value
            }
            if (cookieGuard.currentEpoch() != epoch) {
                rollbackRefreshing(previous)
                return AppResult.Failure(AppError.LoginRequired)
            }
            val nav = callApi { api.nav() }
            return when (nav) {
                is AppResult.Failure -> {
                    if (isLoginRequired(nav.error)) {
                        if (!clearSessionIfCurrent(epoch)) rollbackRefreshing(previous)
                    } else if (!publishIfCurrent(epoch, previous)) {
                        rollbackRefreshing(previous)
                    }
                    nav
                }

                is AppResult.Success -> {
                    if (cookieGuard.currentEpoch() != epoch) {
                        rollbackRefreshing(previous)
                        return AppResult.Failure(AppError.LoginRequired)
                    }
                    val state = nav.value
                    if (!state.isLogin || state.mid <= 0) {
                        clearSessionIfCurrent(epoch)
                        AppResult.Failure(AppError.LoginRequired)
                    } else {
                        val existing = sessionManager.load()
                        val merged = SessionData(
                            mid = state.mid,
                            uname = state.uname,
                            avatarUrl = state.face,
                            accessKey = existing?.accessKey,
                            refreshToken = refreshed.info.refreshToken ?: existing?.refreshToken,
                            cookies = cookieStore.readAll().ifEmpty { existing?.cookies.orEmpty() },
                        )
                        if (commitSessionIfCurrent(epoch, merged, state.toAuthState())) {
                            AppResult.Success(Unit)
                        } else {
                            rollbackRefreshing(previous)
                            AppResult.Failure(AppError.LoginRequired)
                        }
                    }
                }
            }
        } catch (cancellation: CancellationException) {
            // leader 中途被取消时回退 Refreshing，接手的等待者按原登录态重新执行刷新链。
            rollbackRefreshing(previous)
            throw cancellation
        }
    }

    override suspend fun refreshToken(): AppResult<Unit> = refreshCookieIfNeeded()

    // ---- 风控二次验证原始能力 ----

    override suspend fun riskCaptcha(): AppResult<RiskCaptcha> = callApi { api.riskCaptcha() }

    override suspend fun riskSmsSend(
        tmpCode: String,
        recaptchaToken: String,
        geeChallenge: String,
        geeValidate: String,
        geeSeccode: String,
    ): AppResult<RiskSmsSendResult> = callApi {
        api.riskSmsSend(
            tmpCode = tmpCode,
            recaptchaToken = recaptchaToken,
            geeChallenge = geeChallenge,
            geeValidate = geeValidate,
            geeSeccode = geeSeccode,
        )
    }

    override suspend fun riskTelVerify(
        tmpCode: String,
        captchaKey: String,
        code: String,
        requestId: String,
    ): AppResult<RiskTelVerify> = callApi {
        api.riskTelVerify(
            tmpCode = tmpCode,
            captchaKey = captchaKey,
            code = code,
            requestId = requestId,
        )
    }

    override suspend fun exchangeRiskCookie(code: String): AuthResult<AuthSession> {
        if (code.isBlank()) {
            return AuthResult.Failure(
                AuthError.TypedError(
                    kind = AuthErrorKind.ParameterInvalid,
                    error = AppError.Api(-653, "风控校验 code 不能为空", ApiErrorKind.Unknown),
                    message = "风控校验码不能为空",
                ),
            )
        }
        return runLoginAttempt { attempt ->
            val webExchange = callApi { api.exchangeCookie(code) }
            if (webExchange is AppResult.Success) {
                completeLogin(attempt = attempt, refreshToken = null)
            } else {
                // App 密码风控返回的 code 需走 oauth2/access_token 换票；Web exchange_cookie 失败时尝试。
                val appExchange = callApi { api.appAccessToken(code) }
                when (appExchange) {
                    is AppResult.Failure -> AuthResult.Failure(
                        (webExchange as AppResult.Failure).error.toTypedAuthError(),
                    )

                    is AppResult.Success -> {
                        val token = appExchange.value
                        if (token.isSuccess) {
                            completeLogin(
                                attempt = attempt,
                                refreshToken = token.refreshToken,
                                accessToken = token.accessToken,
                            )
                        } else {
                            completeLogin(attempt = attempt, refreshToken = null)
                        }
                    }
                }
            }
        }
    }

    // ---- 内部流程 ----

    private suspend fun resolveGeetest(provided: GeetestResult?): AuthResult<GeetestResult> {
        if (provided != null) return AuthResult.Success(provided)
        val captcha = when (val result = getCaptcha()) {
            is AppResult.Failure -> return AuthResult.Failure(result.error.toTypedAuthError())
            is AppResult.Success -> result.value
        }
        val solved = try {
            geetestSolver.solve(captcha)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            GeetestSolveResult.Failed(error = throwable.toAppError(), message = throwable.message)
        }
        return when (solved) {
            is GeetestSolveResult.Solved -> AuthResult.Success(solved.result)
            is GeetestSolveResult.Unsupported -> AuthResult.Failure(
                AuthError.CaptchaRequired(
                    captcha = captcha,
                    reason = solved.reason,
                    solverUnavailable = true,
                ),
            )

            is GeetestSolveResult.Failed -> AuthResult.Failure(
                AuthError.TypedError(
                    kind = AuthErrorKind.GeetestFailed,
                    error = solved.error ?: AppError.Unknown(null),
                    message = solved.message,
                ),
            )

            GeetestSolveResult.Cancelled -> AuthResult.Failure(
                AuthError.TypedError(
                    kind = AuthErrorKind.Cancelled,
                    error = AppError.Unknown(null),
                    message = "极验已取消",
                ),
            )
        }
    }

    private suspend fun handleLoginResult(
        attempt: LoginAttempt,
        result: AppResult<LoginResult>,
    ): AuthResult<AuthSession> =
        when (result) {
            is AppResult.Failure -> AuthResult.Failure(result.error.toTypedAuthError())
            is AppResult.Success -> {
                val login = result.value
                if (login.requiresRiskChallenge) {
                    AuthResult.Failure(
                        AuthError.TypedError(
                            kind = AuthErrorKind.RiskChallenge,
                            error = AppError.Api(
                                code = 0,
                                message = login.message ?: "登录环境存在风险，需要二次验证",
                                kind = ApiErrorKind.RiskControl,
                            ),
                            message = login.message,
                            riskUrl = login.url,
                        ),
                    )
                } else {
                    completeLogin(
                        attempt = attempt,
                        refreshToken = login.refreshToken,
                        accessToken = login.accessToken,
                    )
                }
            }
        }

    /**
     * 登录成功后的统一收尾：确认 Cookie 已由 CookieJar 写回，nav 校验后保存会话并更新状态。
     * 任何失败都不假装登录成功；-101/-111 清除全部会话。
     */
    private suspend fun completeLogin(
        attempt: LoginAttempt,
        refreshToken: String?,
        accessToken: String? = null,
    ): AuthResult<AuthSession> {
        if (cookieGuard.currentEpoch() != attempt.epoch) return staleLoginFailure()
        val cookies = cookieStore.readAll()
        if (cookies.isEmpty()) {
            return AuthResult.Failure(
                AuthError.TypedError(
                    kind = AuthErrorKind.SessionInvalid,
                    error = AppError.LoginRequired,
                    message = "登录成功但未收到 Cookie",
                ),
            )
        }
        val nav = when (val result = callApi { api.nav() }) {
            is AppResult.Failure -> {
                if (cookieGuard.currentEpoch() != attempt.epoch) return staleLoginFailure()
                if (isLoginRequired(result.error)) clearSessionIfCurrent(attempt.epoch)
                return AuthResult.Failure(result.error.toTypedAuthError())
            }

            is AppResult.Success -> result.value
        }
        if (cookieGuard.currentEpoch() != attempt.epoch) return staleLoginFailure()
        if (!nav.isLogin || nav.mid <= 0) {
            clearSessionIfCurrent(attempt.epoch)
            return AuthResult.Failure(
                AuthError.TypedError(
                    kind = AuthErrorKind.SessionInvalid,
                    error = AppError.LoginRequired,
                    message = "登录校验未通过",
                ),
            )
        }
        val existing = sessionManager.load()
        val sameMid = existing?.mid == nav.mid
        val currentCookies = cookieStore.readAll().ifEmpty { cookies }
        val session = SessionData(
            mid = nav.mid,
            uname = nav.uname,
            avatarUrl = nav.face,
            accessKey = accessToken ?: existing?.accessKey?.takeIf { sameMid },
            refreshToken = refreshToken ?: existing?.refreshToken?.takeIf { sameMid },
            cookies = currentCookies,
        )
        if (!commitSessionIfCurrent(attempt.epoch, session, nav.toAuthState())) {
            return staleLoginFailure()
        }
        return AuthResult.Success(
            AuthSession(
                mid = nav.mid,
                uname = nav.uname,
                avatarUrl = nav.face.ifBlank { null },
            ),
        )
    }

    private fun clearSession() {
        synchronized(authLock) {
            cookieGuard.advance()
            clearLoginBaselineLocked()
            activeQrAttempt = null
            sessionManager.logout()
            _authState.value = AuthState.Guest
        }
    }

    private suspend fun <T> runLoginAttempt(block: suspend (LoginAttempt) -> T): T {
        val attempt = attemptMutex.withLock { openLoginAttemptLocked() }
        try {
            return withContext(cookieGuard.epochContext(attempt.epoch)) {
                block(attempt)
            }
        } finally {
            withContext(NonCancellable) { abortLoginAttempt(attempt) }
        }
    }

    private suspend fun openLoginAttemptLocked(): LoginAttempt {
        val (epoch, snapshot) = openLoginBaselineAndAdvance()
        try {
            withContext(ioDispatcher) { cookieStore.writeAll(emptyList()) }
        } catch (throwable: Throwable) {
            try {
                restoreFailedOpen(epoch, snapshot)
            } catch (restoreFailure: Throwable) {
                throwable.addSuppressed(restoreFailure)
            }
            throw throwable
        }
        return LoginAttempt(epoch = epoch, cookieSnapshot = snapshot)
    }

    /**
     * 在 authLock 内原子建立事务基线并推进 epoch。
     *
     * 已有共享基线时直接复用；需要读盘时在锁外读取，再按读取前捕获的 epoch 复核。
     * 读盘期间若有提交/登出推进 epoch，视为并发状态变化，丢弃旧快照后重试，
     * 保证新事务不会用过期基线覆盖刚提交的 Cookie 与会话。
     */
    private suspend fun openLoginBaselineAndAdvance(): Pair<Long, List<StoredCookie>> {
        while (true) {
            val existing = synchronized(authLock) {
                loginBaseline?.let { baseline -> return@synchronized openAttemptLocked(baseline) }
                null
            }
            if (existing != null) return existing
            val observedEpoch = synchronized(authLock) { cookieGuard.currentEpoch() }
            val snapshot = withContext(ioDispatcher) { cookieStore.readAll() }
            val opened = synchronized(authLock) {
                if (loginBaseline != null || cookieGuard.currentEpoch() != observedEpoch) {
                    null
                } else {
                    openAttemptLocked(snapshot)
                }
            }
            if (opened != null) return opened
        }
    }

    private fun openAttemptLocked(snapshot: List<StoredCookie>): Pair<Long, List<StoredCookie>> {
        val openedEpoch = cookieGuard.advance()
        loginBaseline = snapshot
        loginBaselineOwnerEpoch = openedEpoch
        activeQrAttempt = null
        return openedEpoch to snapshot
    }

    /**
     * 清 Cookie 阶段失败或取消后恢复事务前快照：先推进 epoch 拒绝本次事务的旧写入，
     * 再在 NonCancellable + IO 下原样写回，loginBaseline 保留到写回完成，阻止并发登出清掉既有会话。
     */
    private suspend fun restoreFailedOpen(epoch: Long, snapshot: List<StoredCookie>) {
        val restoreEpoch = synchronized(authLock) {
            if (cookieGuard.currentEpoch() == epoch) {
                cookieGuard.advance()
            } else {
                null
            }
        }
        if (restoreEpoch == null) {
            synchronized(authLock) {
                if (loginBaselineOwnerEpoch == epoch) clearLoginBaselineLocked()
            }
            return
        }
        withContext(NonCancellable + ioDispatcher) {
            try {
                synchronized(authLock) {
                    if (cookieGuard.currentEpoch() == restoreEpoch) {
                        cookieStore.writeAll(snapshot)
                    }
                }
            } finally {
                synchronized(authLock) {
                    if (loginBaselineOwnerEpoch == epoch) clearLoginBaselineLocked()
                }
            }
        }
    }

    private suspend fun acquireQrAttempt(key: String, mode: QrLoginMode): LoginAttempt =
        attemptMutex.withLock {
            val existing = synchronized(authLock) {
                activeQrAttempt?.takeIf {
                    it.key == key && it.mode == mode && cookieGuard.currentEpoch() == it.attempt.epoch
                }
            }
            if (existing != null) return@withLock existing.attempt
            val attempt = openLoginAttemptLocked()
            synchronized(authLock) {
                activeQrAttempt = ActiveQrAttempt(key = key, mode = mode, attempt = attempt)
            }
            attempt
        }

    private fun clearActiveQrAttempt(attempt: LoginAttempt) {
        synchronized(authLock) {
            if (activeQrAttempt?.attempt?.epoch == attempt.epoch) activeQrAttempt = null
        }
    }

    private suspend fun abortActiveQrAttempt(key: String, mode: QrLoginMode) {
        val active = synchronized(authLock) {
            activeQrAttempt?.takeIf { it.key == key && it.mode == mode }
        } ?: return
        abortLoginAttempt(active.attempt)
    }

    private suspend fun abortLoginAttempt(attempt: LoginAttempt) {
        val restore = synchronized(authLock) {
            if (cookieGuard.currentEpoch() != attempt.epoch) return
            val restoreEpoch = cookieGuard.advance()
            val snapshot = loginBaseline ?: attempt.cookieSnapshot
            if (activeQrAttempt?.attempt?.epoch == attempt.epoch) activeQrAttempt = null
            restoreEpoch to snapshot
        }
        val (restoreEpoch, snapshot) = restore
        withContext(NonCancellable + ioDispatcher) {
            try {
                synchronized(authLock) {
                    if (cookieGuard.currentEpoch() == restoreEpoch) {
                        cookieStore.writeAll(snapshot)
                    }
                }
            } finally {
                synchronized(authLock) {
                    if (loginBaselineOwnerEpoch == attempt.epoch) clearLoginBaselineLocked()
                }
            }
        }
    }

    private fun staleLoginFailure(): AuthResult.Failure =
        AuthResult.Failure(
            AuthError.TypedError(
                kind = AuthErrorKind.SessionInvalid,
                error = AppError.LoginRequired,
                message = "登录态已失效",
            ),
        )

    private fun clearSessionIfCurrent(epoch: Long): Boolean {
        synchronized(authLock) {
            // 登录事务进行中发生的鉴权失败不能登出原有会话；事务失败时自行恢复基线。
            if (loginBaseline != null) {
                if (!hasExistingSessionLocked()) _authState.value = AuthState.Guest
                return false
            }
            if (!cookieGuard.advanceIfCurrent(epoch)) return false
            clearLoginBaselineLocked()
            activeQrAttempt = null
            sessionManager.logout()
            _authState.value = AuthState.Guest
            return true
        }
    }

    private fun hasExistingSessionLocked(): Boolean =
        sessionManager.load() != null ||
            _authState.value is AuthState.LoggedIn ||
            _authState.value is AuthState.Refreshing

    private fun publishIfCurrent(epoch: Long, state: AuthState): Boolean = synchronized(authLock) {
        if (cookieGuard.currentEpoch() != epoch) return false
        _authState.value = state
        true
    }

    private fun commitSessionIfCurrent(epoch: Long, session: SessionData, state: AuthState): Boolean =
        synchronized(authLock) {
            if (!cookieGuard.advanceIfCurrent(epoch)) return false
            clearLoginBaselineLocked()
            activeQrAttempt = null
            sessionManager.save(session)
            _authState.value = state
            true
        }

    private fun rollbackRefreshing(previous: AuthState) {
        synchronized(authLock) {
            if (_authState.value is AuthState.Refreshing) _authState.value = previous
        }
    }

    private fun rollbackRefreshingIfCurrent(epoch: Long, previous: AuthState) {
        synchronized(authLock) {
            if (cookieGuard.currentEpoch() == epoch && _authState.value is AuthState.Refreshing) {
                _authState.value = previous
            }
        }
    }

    private fun clearLoginBaselineLocked() {
        loginBaseline = null
        loginBaselineOwnerEpoch = null
    }

    private suspend fun <T> callApi(block: suspend () -> AppResult<T>): AppResult<T> = try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (throwable: Throwable) {
        AppResult.Failure(throwable.toAppError())
    }

    private fun isLoginRequired(error: AppError): Boolean = when (error) {
        is AppError.Api -> error.loginRequired
        AppError.LoginRequired -> true
        else -> false
    }

    private fun SessionData.toLoggedInOrNull(): AuthState.LoggedIn? =
        if (mid > 0) {
            AuthState.LoggedIn(mid = mid, uname = uname, avatarUrl = avatarUrl.ifBlank { null })
        } else {
            null
        }

    private fun NavState.toAuthState(): AuthState.LoggedIn =
        AuthState.LoggedIn(mid = mid, uname = uname, avatarUrl = face.ifBlank { null })

    private companion object {
        const val QR_CODE_EXPIRED = 86038
        const val QR_CODE_SCANNED = 86090
        const val QR_CODE_NOT_SCANNED = 86101
        const val TV_QR_CODE_NOT_SCANNED = 86039
    }
}
