package app.bilume.feature.login

import app.bilume.core.auth.AuthError
import app.bilume.core.auth.AuthErrorKind
import app.bilume.core.auth.AuthResult
import app.bilume.core.auth.AuthState
import app.bilume.core.auth.QR_LOGIN_TIMEOUT_MS
import app.bilume.core.auth.QR_POLL_INTERVAL_MS
import app.bilume.core.auth.QrLoginMode
import app.bilume.core.auth.QrLoginState
import app.bilume.core.common.AppError
import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppResult
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.GeetestCaptcha
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.RiskCaptcha
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeAuthRepository
    private lateinit var viewModel: LoginViewModel
    private val effects = mutableListOf<LoginEffect>()
    private var nowMs: Long = 0L

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeAuthRepository()
        nowMs = 0L
        effects.clear()
        viewModel = LoginViewModel(
            authRepository = repository,
            encoderDispatcher = dispatcher,
            clock = { nowMs },
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.collectEffects() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.collect { effect -> effects += effect }
        }
    }

    private fun captcha() = CaptchaInfo(
        type = "geetest",
        token = "token",
        geetest = GeetestCaptcha(gt = "gt", challenge = "challenge"),
    )

    private fun serverError(code: Int, message: String) = AppError.Api(code, message, ApiErrorKind.Unknown)

    // ---- 扫码登录 ----

    @Test
    fun `qr login polls every 1500 ms and emits logged in on confirm`() = runTest(dispatcher) {
        collectEffects()
        repository.qrPollResults.addAll(
            listOf(QrLoginState.Waiting, QrLoginState.Scanned, QrLoginState.Scanned, QrLoginState.Confirmed),
        )

        viewModel.onScreenStarted()
        advanceUntilIdle()

        val qr = assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        assertEquals(QrScanStatus.Confirmed, qr.status)
        assertEquals(repository.qrTicketFor(1).qrUrl, qr.url)
        assertEquals(1, repository.qrRequestCount)
        assertEquals(4, repository.qrPollCount)
        assertEquals(listOf<LoginEffect>(LoginEffect.LoggedIn), effects)
        val await = repository.awaitCalls.single()
        assertEquals(QR_POLL_INTERVAL_MS, await.pollIntervalMs)
        assertEquals(QR_LOGIN_TIMEOUT_MS, await.timeoutMs)
        assertEquals(1_500L, await.pollIntervalMs)

        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(4, repository.qrPollCount)
    }

    @Test
    fun `qr scanned state is shown and polling continues until confirm`() = runTest(dispatcher) {
        collectEffects()
        repository.qrPollResults.addAll(listOf(QrLoginState.Waiting, QrLoginState.Scanned))
        repository.qrPollDefault = QrLoginState.Scanned

        viewModel.onScreenStarted()
        runCurrent()
        assertEquals(QrScanStatus.Waiting, assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr).status)

        advanceTimeBy(QR_POLL_INTERVAL_MS)
        runCurrent()
        assertEquals(QrScanStatus.Scanned, assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr).status)
        assertTrue(effects.isEmpty())

        advanceTimeBy(QR_POLL_INTERVAL_MS * 2)
        runCurrent()
        assertEquals(QrScanStatus.Scanned, assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr).status)
        assertEquals(4, repository.qrPollCount)
        assertTrue(effects.isEmpty())

        viewModel.onScreenStopped()
    }

    @Test
    fun `qr expiry shows expired state and refresh requests a new ticket`() = runTest(dispatcher) {
        collectEffects()
        viewModel.onScreenStarted()
        advanceTimeBy(QR_LOGIN_TIMEOUT_MS - 1)
        runCurrent()
        assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(QrCodeState.Expired, viewModel.uiState.value.qr)
        assertTrue(effects.isEmpty())

        viewModel.onQrRefresh()
        runCurrent()
        val qr = assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        assertEquals(repository.qrTicketFor(2).qrUrl, qr.url)
        assertEquals(2, repository.qrRequestCount)
        assertEquals(2, repository.awaitCalls.size)
        assertEquals(QrScanStatus.Waiting, qr.status)

        viewModel.onScreenStopped()
    }

    @Test
    fun `qr request failure maps to error and retry succeeds`() = runTest(dispatcher) {
        repository.qrRequestResults.add(AppResult.Failure(AppError.NetworkUnavailable))

        viewModel.onScreenStarted()
        runCurrent()
        val error = assertIs<QrCodeState.Error>(viewModel.uiState.value.qr)
        assertEquals("网络不可用", error.message.title)
        assertEquals("检查网络连接后重试", error.message.description)
        assertTrue(repository.awaitCalls.isEmpty())

        viewModel.onQrRefresh()
        runCurrent()
        val qr = assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        assertEquals(repository.qrTicketFor(2).qrUrl, qr.url)
        assertEquals(2, repository.qrRequestCount)

        viewModel.onScreenStopped()
    }

    @Test
    fun `qr poll error maps to error and retry starts a new ticket`() = runTest(dispatcher) {
        collectEffects()
        repository.qrPollResults.add(QrLoginState.Error(AppError.Timeout))

        viewModel.onScreenStarted()
        runCurrent()
        val error = assertIs<QrCodeState.Error>(viewModel.uiState.value.qr)
        assertEquals("请求超时", error.message.title)
        assertTrue(effects.isEmpty())

        viewModel.onQrRefresh()
        runCurrent()
        val qr = assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        assertEquals(repository.qrTicketFor(2).qrUrl, qr.url)
        assertEquals(2, repository.awaitCalls.size)

        viewModel.onScreenStopped()
    }

    @Test
    fun `qr encoder failure shows retryable error`() = runTest(dispatcher) {
        viewModel = LoginViewModel(
            authRepository = repository,
            qrEncoder = { throw IllegalStateException("boom") },
            encoderDispatcher = dispatcher,
            clock = { nowMs },
        )
        viewModel.onScreenStarted()
        runCurrent()
        val error = assertIs<QrCodeState.Error>(viewModel.uiState.value.qr)
        assertEquals("无法生成二维码", error.message.title)
        assertFalse(error.message.displayText().contains("boom"))
        assertTrue(repository.awaitCalls.isEmpty())
    }

    @Test
    fun `qr encoder failure aborts qr transaction and retry succeeds`() = runTest(dispatcher) {
        var failEncoding = true
        viewModel = LoginViewModel(
            authRepository = repository,
            qrEncoder = { url ->
                if (failEncoding) throw IllegalStateException("boom")
                QrEncoder.encode(url)
            },
            encoderDispatcher = dispatcher,
            clock = { nowMs },
        )
        viewModel.onScreenStarted()
        runCurrent()

        assertIs<QrCodeState.Error>(viewModel.uiState.value.qr)
        assertEquals(listOf("key-1" to QrLoginMode.Tv), repository.abortQrCalls)
        assertTrue(repository.awaitCalls.isEmpty())

        failEncoding = false
        viewModel.onQrRefresh()
        runCurrent()

        val qr = assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        assertEquals(repository.qrTicketFor(2).qrUrl, qr.url)
        assertEquals(2, repository.qrRequestCount)
        assertEquals(1, repository.awaitCalls.size)
        assertEquals(listOf("key-1" to QrLoginMode.Tv), repository.abortQrCalls)
        viewModel.onScreenStopped()
    }

    @Test
    fun `screen stop right after qr request aborts transaction and restart succeeds`() = runTest(dispatcher) {
        repository.onQrRequested = { viewModel.onScreenStopped() }
        viewModel.onScreenStarted()
        runCurrent()

        assertEquals(listOf("key-1" to QrLoginMode.Tv), repository.abortQrCalls)
        assertTrue(repository.awaitCalls.isEmpty())
        assertEquals(1, repository.qrRequestCount)

        repository.onQrRequested = null
        viewModel.onScreenStarted()
        runCurrent()

        val qr = assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        assertEquals(repository.qrTicketFor(2).qrUrl, qr.url)
        assertEquals(2, repository.qrRequestCount)
        assertEquals(1, repository.awaitCalls.size)
        assertEquals(listOf("key-1" to QrLoginMode.Tv), repository.abortQrCalls)
        viewModel.onScreenStopped()
    }

    @Test
    fun `screen stop during qr encoding aborts transaction before polling`() = runTest(dispatcher) {
        viewModel = LoginViewModel(
            authRepository = repository,
            qrEncoder = { url ->
                viewModel.onScreenStopped()
                QrEncoder.encode(url)
            },
            encoderDispatcher = dispatcher,
            clock = { nowMs },
        )
        viewModel.onScreenStarted()
        runCurrent()

        assertEquals(listOf("key-1" to QrLoginMode.Tv), repository.abortQrCalls)
        assertTrue(repository.awaitCalls.isEmpty())
        assertEquals(QrCodeState.LoadingQr, viewModel.uiState.value.qr)
    }

    @Test
    fun `leaving screen cancels polling and resume reuses ticket with remaining timeout`() = runTest(dispatcher) {
        viewModel.onScreenStarted()
        runCurrent()
        val firstAwait = repository.awaitCalls.single()
        assertEquals(QR_LOGIN_TIMEOUT_MS, firstAwait.timeoutMs)

        advanceTimeBy(3_000)
        runCurrent()
        val pollsAtStop = repository.qrPollCount
        assertEquals(3, pollsAtStop)

        nowMs = 3_000
        viewModel.onScreenStopped()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(pollsAtStop, repository.qrPollCount)
        assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        assertEquals(1, repository.awaitCalls.size)

        nowMs = 30_000
        viewModel.onScreenStarted()
        runCurrent()
        assertEquals(2, repository.awaitCalls.size)
        val resumed = repository.awaitCalls[1]
        assertEquals(firstAwait.ticket, resumed.ticket)
        assertEquals(QR_LOGIN_TIMEOUT_MS - 30_000, resumed.timeoutMs)
        assertEquals(QrScanStatus.Waiting, assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr).status)

        viewModel.onScreenStopped()
    }

    @Test
    fun `resume after timeout window marks qr expired without polling`() = runTest(dispatcher) {
        viewModel.onScreenStarted()
        runCurrent()
        viewModel.onScreenStopped()

        nowMs = QR_LOGIN_TIMEOUT_MS + 1
        viewModel.onScreenStarted()
        runCurrent()

        assertEquals(QrCodeState.Expired, viewModel.uiState.value.qr)
        assertEquals(1, repository.awaitCalls.size)
    }

    @Test
    fun `stop during qr request cancels it and next start requests again`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        repository.qrRequestGate = gate

        viewModel.onScreenStarted()
        runCurrent()
        assertEquals(QrCodeState.LoadingQr, viewModel.uiState.value.qr)

        viewModel.onScreenStopped()
        gate.complete(Unit)
        runCurrent()
        assertEquals(QrCodeState.LoadingQr, viewModel.uiState.value.qr)
        assertTrue(repository.awaitCalls.isEmpty())

        viewModel.onScreenStarted()
        runCurrent()
        assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        assertEquals(2, repository.qrRequestCount)
        assertEquals(1, repository.awaitCalls.size)

        viewModel.onScreenStopped()
    }

    @Test
    fun `leaving qr tab cancels polling and returning resumes same ticket`() = runTest(dispatcher) {
        viewModel.onScreenStarted()
        runCurrent()
        val pollsBeforeSwitch = repository.qrPollCount

        viewModel.onTabSelected(LoginTab.Password)
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(pollsBeforeSwitch, repository.qrPollCount)

        viewModel.onTabSelected(LoginTab.Qr)
        runCurrent()
        assertEquals(2, repository.awaitCalls.size)
        assertEquals(repository.qrTicketFor(1, QrLoginMode.Tv), repository.awaitCalls[1].ticket)
        assertEquals(1, repository.qrRequestCount)

        viewModel.onScreenStopped()
    }

    @Test
    fun `screen start while logged in emits logged in without requesting qr`() = runTest(dispatcher) {
        collectEffects()
        repository.authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester", avatarUrl = null)

        viewModel.onScreenStarted()
        runCurrent()

        assertEquals(listOf<LoginEffect>(LoginEffect.LoggedIn), effects)
        assertEquals(0, repository.qrRequestCount)
    }

    @Test
    fun `screen start after logout as guest requests qr instead of emitting logged in`() = runTest(dispatcher) {
        collectEffects()
        repository.authState.value = AuthState.LoggedIn(mid = 1L, uname = "tester", avatarUrl = null)
        repository.logout()

        viewModel.onScreenStarted()
        runCurrent()

        assertTrue(effects.isEmpty())
        assertEquals(1, repository.qrRequestCount)
        assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        viewModel.onScreenStopped()
    }

    // ---- 密码登录 ----

    @Test
    fun `password submit trims username and emits logged in`() = runTest(dispatcher) {
        collectEffects()
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("  alice  ")
        viewModel.onPasswordChange("secret")
        viewModel.onTogglePasswordVisibility()
        assertTrue(viewModel.uiState.value.password.passwordVisible)

        viewModel.onSubmitPassword()
        assertTrue(viewModel.uiState.value.password.isSubmitting)
        runCurrent()
        val prompt = assertNotNull(viewModel.uiState.value.captchaPrompt)
        assertEquals(CaptchaPromptKind.Password, prompt.kind)
        assertEquals("gt", prompt.gt)
        assertEquals("challenge", prompt.challenge)
        assertFalse(prompt.isLoading)
        assertNotNull(prompt.configJson)
        assertEquals(listOf("gt" to "challenge"), repository.geetestConfigCalls)
        assertTrue(repository.passwordCalls.isEmpty())

        viewModel.onCaptchaSolved("validate-1", "seccode-1", "solved-challenge")
        advanceUntilIdle()

        val form = viewModel.uiState.value.password
        assertFalse(form.isSubmitting)
        assertNull(form.error)
        assertNull(viewModel.uiState.value.captchaPrompt)
        assertEquals(listOf("alice" to "secret"), repository.passwordCalls)
        val geetest = assertNotNull(repository.passwordGeetestCalls.single())
        assertEquals("token", geetest.token)
        assertEquals("solved-challenge", geetest.challenge)
        assertEquals("validate-1", geetest.validate)
        assertEquals("seccode-1", geetest.seccode)
        assertEquals(listOf<LoginEffect>(LoginEffect.LoggedIn), effects)
    }

    @Test
    fun `password submit validates empty fields without calling repository`() = runTest(dispatcher) {
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onSubmitPassword()
        runCurrent()

        val error = assertNotNull(viewModel.uiState.value.password.error)
        assertEquals("请输入账号和密码", error.title)
        assertTrue(repository.passwordCalls.isEmpty())
    }

    @Test
    fun `password failure maps to chinese message without raw server text`() = runTest(dispatcher) {
        collectEffects()
        repository.passwordResult = AuthResult.Failure(
            AuthError.TypedError(
                kind = AuthErrorKind.InvalidCredentials,
                error = serverError(-629, "raw-secret-server"),
                message = "raw-secret-message",
            ),
        )
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("wrong")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        advanceUntilIdle()

        val form = viewModel.uiState.value.password
        val error = assertNotNull(form.error)
        assertEquals("账号或密码错误", error.title)
        assertEquals("检查账号和密码后重试", error.description)
        assertFalse(error.displayText().contains("raw-secret"))
        assertFalse(form.isSubmitting)
        assertNull(viewModel.uiState.value.securityChallenge)
        assertTrue(effects.isEmpty())
    }

    @Test
    fun `password captcha required with unavailable solver explains and guides to qr`() = runTest(dispatcher) {
        collectEffects()
        repository.passwordResult = AuthResult.Failure(
            AuthError.CaptchaRequired(
                captcha = captcha(),
                reason = "raw-secret-reason",
                solverUnavailable = true,
            ),
        )
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onScreenStarted()
        runCurrent()
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        advanceUntilIdle()

        val challenge = assertNotNull(viewModel.uiState.value.securityChallenge)
        assertEquals(SecurityChallengeReason.Captcha, challenge.reason)
        assertTrue(challenge.solverUnavailable)
        assertEquals(LoginErrorMapper.CHALLENGE_TITLE, challenge.title)
        assertTrue(challenge.description.contains("无法"))
        assertTrue(challenge.description.contains("扫码"))
        assertFalse(challenge.description.contains("raw-secret"))
        assertNull(viewModel.uiState.value.password.error)
        assertFalse(viewModel.uiState.value.password.isSubmitting)

        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, repository.passwordCalls.size)
        assertTrue(effects.isEmpty())

        viewModel.onUseQrInstead()
        runCurrent()
        val state = viewModel.uiState.value
        assertNull(state.securityChallenge)
        assertEquals(LoginTab.Qr, state.selectedTab)
        assertIs<QrCodeState.QrReady>(state.qr)
        assertEquals(1, repository.qrRequestCount)

        viewModel.onScreenStopped()
    }

    @Test
    fun `password captcha required with available solver uses retry copy`() = runTest(dispatcher) {
        repository.passwordResult = AuthResult.Failure(
            AuthError.CaptchaRequired(captcha = captcha(), solverUnavailable = false),
        )
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        advanceUntilIdle()

        val challenge = assertNotNull(viewModel.uiState.value.securityChallenge)
        assertFalse(challenge.solverUnavailable)
        assertEquals(LoginErrorMapper.CAPTCHA_DESCRIPTION, challenge.description)
    }

    @Test
    fun `password risk challenge shows guidance without automatic retry`() = runTest(dispatcher) {
        collectEffects()
        repository.passwordResult = AuthResult.Failure(
            AuthError.TypedError(
                kind = AuthErrorKind.RiskChallenge,
                error = AppError.Api(0, "risk-raw", ApiErrorKind.RiskControl),
                message = "risk-raw",
            ),
        )
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        advanceUntilIdle()

        val challenge = assertNotNull(viewModel.uiState.value.securityChallenge)
        assertEquals(SecurityChallengeReason.RiskControl, challenge.reason)
        assertTrue(challenge.solverUnavailable)
        assertTrue(challenge.description.contains("手机号验证"))
        assertTrue(challenge.description.contains("扫码"))
        assertFalse(challenge.description.contains("risk-raw"))
        assertNull(viewModel.uiState.value.password.error)
        assertTrue(effects.isEmpty())

        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(1, repository.passwordCalls.size)
        assertTrue(effects.isEmpty())
    }

    @Test
    fun `stop during password submit cancels and clears submitting state`() = runTest(dispatcher) {
        collectEffects()
        val gate = CompletableDeferred<Unit>()
        repository.passwordGate = gate
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        runCurrent()
        assertTrue(viewModel.uiState.value.password.isSubmitting)

        viewModel.onScreenStopped()
        gate.complete(Unit)
        runCurrent()

        assertFalse(viewModel.uiState.value.password.isSubmitting)
        assertNull(viewModel.uiState.value.password.error)
        assertTrue(effects.isEmpty())
        assertEquals(1, repository.passwordCalls.size)
    }

    @Test
    fun `password exception maps to retryable error and clears submitting`() = runTest(dispatcher) {
        repository.passwordFailure = IllegalStateException("boom")
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        runCurrent()

        val form = viewModel.uiState.value.password
        assertFalse(form.isSubmitting)
        assertEquals("服务暂时不可用", assertNotNull(form.error).title)
        assertTrue(form.error!!.canRetry)
    }

    @Test
    fun `password request times out and clears submitting`() = runTest(dispatcher) {
        repository.passwordGate = CompletableDeferred()
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        runCurrent()
        assertTrue(viewModel.uiState.value.password.isSubmitting)

        advanceTimeBy(ProtocolConfig.REQUEST_TIMEOUT_MS + 1)
        runCurrent()

        val form = viewModel.uiState.value.password
        assertFalse(form.isSubmitting)
        assertEquals("请求超时", assertNotNull(form.error).title)
    }

    @Test
    fun `qr defaults to tv mode and switching mode requests new ticket`() = runTest(dispatcher) {
        viewModel.onScreenStarted()
        runCurrent()
        assertEquals(QrLoginMode.Tv, viewModel.uiState.value.qrMode)
        assertEquals(listOf(QrLoginMode.Tv), repository.qrRequestModes)
        assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)

        viewModel.onQrModeSelected(QrLoginMode.Web)
        runCurrent()
        assertEquals(QrLoginMode.Web, viewModel.uiState.value.qrMode)
        assertEquals(listOf(QrLoginMode.Tv, QrLoginMode.Web), repository.qrRequestModes)
        assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        assertTrue(repository.qrPollModes.contains(QrLoginMode.Web))
        viewModel.onScreenStopped()
    }

    @Test
    fun `password risk response with risk url opens native risk verification`() = runTest(dispatcher) {
        collectEffects()
        val riskUrl = "https://passport.bilibili.com/h5-app/passport/risk/verify?tmp_token=tmp-1&request_id=req-1&source=risk"
        repository.passwordResult = AuthResult.Failure(
            AuthError.TypedError(
                kind = AuthErrorKind.RiskChallenge,
                error = AppError.Api(0, "risk-raw", ApiErrorKind.RiskControl),
                message = "risk-raw",
                riskUrl = riskUrl,
            ),
        )
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onScreenStarted()
        runCurrent()
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        advanceUntilIdle()

        val risk = assertNotNull(viewModel.uiState.value.riskVerification)
        assertEquals("tmp-1", risk.tmpToken)
        assertEquals("req-1", risk.requestId)
        assertEquals("risk", risk.source)
        assertNull(viewModel.uiState.value.securityChallenge)
        assertNull(viewModel.uiState.value.password.error)
        assertFalse(viewModel.uiState.value.password.isSubmitting)
        assertTrue(effects.isEmpty())
        assertEquals(1, repository.passwordCalls.size)
        viewModel.onScreenStopped()
    }

    @Test
    fun `risk verification sends code verifies and exchanges then emits logged in`() = runTest(dispatcher) {
        collectEffects()
        openRiskFlow()
        sendRiskCodeAndSolve()
        runCurrent()

        val sent = assertNotNull(viewModel.uiState.value.riskVerification)
        assertFalse(sent.isSending)
        assertEquals("risk-captcha-key", sent.captchaKey)
        assertTrue(assertNotNull(sent.notice).contains("验证码"))
        assertEquals(60, sent.countdownSeconds)
        assertEquals(
            listOf(listOf("tmp-1", "recaptcha-token", "gee-challenge", "gee-validate", "gee-seccode")),
            repository.riskSmsSendCalls,
        )

        viewModel.onRiskCodeChange("123456")
        viewModel.onRiskVerifySubmit()
        runCurrent()

        assertNull(viewModel.uiState.value.riskVerification)
        assertEquals(1, repository.riskTelVerifyCalls.size)
        assertEquals(
            listOf("tmp-1", "risk-captcha-key", "123456", "req-1"),
            repository.riskTelVerifyCalls.single(),
        )
        assertEquals(listOf("exchange-code"), repository.exchangeRiskCodes)
        assertEquals(listOf<LoginEffect>(LoginEffect.LoggedIn), effects)
        viewModel.onScreenStopped()
    }

    @Test
    fun `risk send captcha failure maps to actionable error and allows qr fallback`() = runTest(dispatcher) {
        openRiskFlow()
        repository.riskSmsSendResult = AppResult.Failure(serverError(-105, "raw-captcha-needed"))
        sendRiskCodeAndSolve()
        runCurrent()

        val risk = assertNotNull(viewModel.uiState.value.riskVerification)
        assertFalse(risk.isSending)
        assertEquals(0, risk.countdownSeconds)
        assertEquals("需要完成安全验证", assertNotNull(risk.error).title)
        assertFalse(risk.error.displayText().contains("raw-captcha-needed"))

        viewModel.onUseQrInstead()
        runCurrent()
        assertNull(viewModel.uiState.value.riskVerification)
        assertNull(viewModel.uiState.value.securityChallenge)
        assertEquals(LoginTab.Qr, viewModel.uiState.value.selectedTab)
        assertIs<QrCodeState.QrReady>(viewModel.uiState.value.qr)
        viewModel.onScreenStopped()
    }

    @Test
    fun `risk verification validates fields and keeps native sheet on sms error`() = runTest(dispatcher) {
        openRiskFlow()
        viewModel.onRiskVerifySubmit()
        runCurrent()
        assertEquals("请输入验证码", assertNotNull(viewModel.uiState.value.riskVerification?.error).title)
        assertTrue(repository.riskTelVerifyCalls.isEmpty())

        sendRiskCodeAndSolve()
        runCurrent()
        viewModel.onRiskCodeChange("000000")
        repository.riskTelVerifyResult = AppResult.Failure(serverError(1006, "raw-invalid-code"))
        viewModel.onRiskVerifySubmit()
        runCurrent()

        val risk = assertNotNull(viewModel.uiState.value.riskVerification)
        assertFalse(risk.isSubmitting)
        assertEquals("验证码错误", assertNotNull(risk.error).title)
        assertTrue(repository.exchangeRiskCodes.isEmpty())

        viewModel.onRiskCancel()
        assertNull(viewModel.uiState.value.riskVerification)
        viewModel.onScreenStopped()
    }

    @Test
    fun `risk exchange failure keeps sheet and does not emit logged in`() = runTest(dispatcher) {
        collectEffects()
        openRiskFlow()
        sendRiskCodeAndSolve()
        runCurrent()
        viewModel.onRiskCodeChange("123456")
        repository.exchangeRiskResult = AuthResult.Failure(
            AuthError.TypedError(AuthErrorKind.Unauthorized, serverError(-101, "raw-unauthorized")),
        )
        viewModel.onRiskVerifySubmit()
        runCurrent()

        val risk = assertNotNull(viewModel.uiState.value.riskVerification)
        assertEquals("登录状态已失效", assertNotNull(risk.error).title)
        assertTrue(effects.isEmpty())
        viewModel.onScreenStopped()
    }

    @Test
    fun `risk countdown pauses when screen stops and resumes on start`() = runTest(dispatcher) {
        openRiskFlow()
        sendRiskCodeAndSolve()
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(50, viewModel.uiState.value.riskVerification?.countdownSeconds)

        viewModel.onScreenStopped()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(50, viewModel.uiState.value.riskVerification?.countdownSeconds)

        viewModel.onScreenStarted()
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(45, viewModel.uiState.value.riskVerification?.countdownSeconds)
        viewModel.onScreenStopped()
    }

    private fun TestScope.sendRiskCodeAndSolve(
        validate: String = "gee-validate",
        seccode: String = "gee-seccode",
        challenge: String = "gee-challenge",
    ) {
        viewModel.onRiskSendCode()
        runCurrent()
        val prompt = assertNotNull(viewModel.uiState.value.captchaPrompt)
        assertEquals(CaptchaPromptKind.RiskSms, prompt.kind)
        viewModel.onCaptchaSolved(validate, seccode, challenge)
        runCurrent()
    }

    private suspend fun TestScope.openRiskFlow() {
        val riskUrl = "https://passport.bilibili.com/h5-app/passport/risk/verify?tmp_token=tmp-1&request_id=req-1&source=risk"
        repository.passwordResult = AuthResult.Failure(
            AuthError.TypedError(
                kind = AuthErrorKind.RiskChallenge,
                error = AppError.Api(0, "risk-raw", ApiErrorKind.RiskControl),
                riskUrl = riskUrl,
            ),
        )
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onScreenStarted()
        runCurrent()
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.riskVerification)
    }

    @Test
    fun `dismissing security challenge clears it`() = runTest(dispatcher) {
        repository.passwordResult = AuthResult.Failure(
            AuthError.TypedError(AuthErrorKind.RiskChallenge, AppError.Api(0, "risk", ApiErrorKind.RiskControl)),
        )
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.securityChallenge)

        viewModel.onDismissSecurityChallenge()
        assertNull(viewModel.uiState.value.securityChallenge)
        assertEquals(LoginTab.Password, viewModel.uiState.value.selectedTab)
    }

    // ---- 极验 WebView 流程 ----

    @Test
    fun `password captcha fetch failure falls back to app password endpoint without geetest`() = runTest(dispatcher) {
        collectEffects()
        repository.captchaResult = AppResult.Failure(AppError.NetworkUnavailable)
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.captchaPrompt)
        assertNull(viewModel.uiState.value.password.error)
        assertEquals(1, repository.captchaCalls)
        assertTrue(repository.geetestConfigCalls.isEmpty())
        assertEquals(1, repository.passwordGeetestCalls.size)
        assertNull(repository.passwordGeetestCalls.single())
        assertEquals(listOf<LoginEffect>(LoginEffect.LoggedIn), effects)
    }

    @Test
    fun `password captcha cancellation does not submit or send code`() = runTest(dispatcher) {
        collectEffects()
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)

        viewModel.onCaptchaCancelled()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.captchaPrompt)
        assertFalse(viewModel.uiState.value.password.isSubmitting)
        assertNull(viewModel.uiState.value.password.error)
        assertTrue(repository.passwordCalls.isEmpty())
        assertTrue(effects.isEmpty())
    }

    @Test
    fun `password webview failure shows generic retryable error and does not submit`() = runTest(dispatcher) {
        collectEffects()
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)

        viewModel.onCaptchaFailed("raw-js-detail")
        advanceUntilIdle()

        val prompt = assertNotNull(viewModel.uiState.value.captchaPrompt)
        assertFalse(prompt.isLoading)
        assertTrue(prompt.retryable)
        val promptError = assertNotNull(prompt.error)
        assertEquals("安全验证失败", promptError.title)
        assertEquals("请重试", promptError.description)
        assertFalse(promptError.displayText().contains("raw-js-detail"))
        assertNotNull(viewModel.uiState.value.password.error)
        assertFalse(viewModel.uiState.value.password.isSubmitting)
        assertTrue(repository.passwordCalls.isEmpty())
        assertTrue(effects.isEmpty())

        viewModel.onCaptchaCancelled()
        assertNull(viewModel.uiState.value.captchaPrompt)
        assertNotNull(viewModel.uiState.value.password.error)
    }

    @Test
    fun `password config load failure shows retryable error and does not submit`() = runTest(dispatcher) {
        repository.geetestConfigResult = AppResult.Failure(
            AppError.Parse("api.geetest.com/gettype.php", "极验配置无效"),
        )
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()

        val prompt = assertNotNull(viewModel.uiState.value.captchaPrompt)
        assertFalse(prompt.isLoading)
        assertNull(prompt.configJson)
        assertTrue(prompt.retryable)
        val error = assertNotNull(prompt.error)
        assertEquals("安全验证失败", error.title)
        assertEquals("请重试", error.description)
        assertFalse(viewModel.uiState.value.password.isSubmitting)
        assertNotNull(viewModel.uiState.value.password.error)
        assertTrue(repository.passwordCalls.isEmpty())
        assertEquals(listOf("gt" to "challenge"), repository.geetestConfigCalls)
    }

    @Test
    fun `password captcha prompt shows loading until config arrives`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        repository.geetestConfigGate = gate
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()

        val loading = assertNotNull(viewModel.uiState.value.captchaPrompt)
        assertTrue(loading.isLoading)
        assertNull(loading.configJson)
        assertNull(loading.error)

        gate.complete(Unit)
        runCurrent()
        val ready = assertNotNull(viewModel.uiState.value.captchaPrompt)
        assertFalse(ready.isLoading)
        assertNotNull(ready.configJson)
        viewModel.onCaptchaCancelled()
        advanceUntilIdle()
    }

    @Test
    fun `cancel while config is loading restores state and ignores late failure`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        repository.geetestConfigGate = gate
        repository.geetestConfigResult = AppResult.Failure(
            AppError.Parse("api.geetest.com/gettype.php", "极验配置无效"),
        )
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)

        viewModel.onCaptchaCancelled()
        assertNull(viewModel.uiState.value.captchaPrompt)
        assertFalse(viewModel.uiState.value.password.isSubmitting)
        assertNull(viewModel.uiState.value.password.error)

        gate.complete(Unit)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.captchaPrompt)
        assertNull(viewModel.uiState.value.password.error)
        assertFalse(viewModel.uiState.value.password.isSubmitting)
        assertTrue(repository.passwordCalls.isEmpty())
    }

    @Test
    fun `password duplicate captcha callbacks are accepted only once`() = runTest(dispatcher) {
        collectEffects()
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()

        viewModel.onCaptchaSolved("validate-1", "seccode-1", "solved-1")
        viewModel.onCaptchaSolved("validate-2", "seccode-2", "solved-2")
        viewModel.onCaptchaFailed("late-error")
        viewModel.onCaptchaCancelled()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.captchaPrompt)
        assertEquals(1, repository.passwordCalls.size)
        val geetest = assertNotNull(repository.passwordGeetestCalls.single())
        assertEquals("validate-1", geetest.validate)
        assertEquals("solved-1", geetest.challenge)
        assertEquals(listOf<LoginEffect>(LoginEffect.LoggedIn), effects)
    }

    @Test
    fun `password blank captcha result is rejected`() = runTest(dispatcher) {
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()

        viewModel.onCaptchaSolved("", "seccode-1", "challenge")
        advanceUntilIdle()

        assertTrue(repository.passwordCalls.isEmpty())
        assertEquals("安全验证失败", assertNotNull(viewModel.uiState.value.captchaPrompt?.error).title)
        assertFalse(viewModel.uiState.value.password.isSubmitting)
    }

    @Test
    fun `password oversized captcha result is rejected`() = runTest(dispatcher) {
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()

        viewModel.onCaptchaSolved("v".repeat(CAPTCHA_RESULT_MAX_LENGTH + 1), "seccode-1", "challenge")
        advanceUntilIdle()

        assertTrue(repository.passwordCalls.isEmpty())
        assertNotNull(viewModel.uiState.value.captchaPrompt?.error)
    }

    @Test
    fun `stop while captcha prompt is open cancels wait and clears prompt`() = runTest(dispatcher) {
        collectEffects()
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onScreenStarted()
        runCurrent()
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)

        viewModel.onScreenStopped()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.captchaPrompt)
        assertFalse(viewModel.uiState.value.password.isSubmitting)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        advanceUntilIdle()
        assertTrue(repository.passwordCalls.isEmpty())
        assertTrue(effects.isEmpty())
    }

    @Test
    fun `switching tab cancels pending captcha and clears prompt`() = runTest(dispatcher) {
        viewModel.onTabSelected(LoginTab.Password)
        viewModel.onUsernameChange("alice")
        viewModel.onPasswordChange("secret")
        viewModel.onSubmitPassword()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)

        viewModel.onTabSelected(LoginTab.Qr)
        runCurrent()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.captchaPrompt)
        assertFalse(viewModel.uiState.value.password.isSubmitting)
        assertEquals(LoginTab.Qr, viewModel.uiState.value.selectedTab)
        viewModel.onCaptchaSolved("validate-1", "seccode-1", "challenge")
        advanceUntilIdle()
        assertTrue(repository.passwordCalls.isEmpty())
    }

    // ---- 短信登录 ----

    private fun TestScope.prepareSmsCaptchaKey(tel: String = "13800138000") {
        viewModel.onTabSelected(LoginTab.Sms)
        viewModel.onScreenStarted()
        runCurrent()
        viewModel.onTelChange(tel)
        viewModel.onSendSmsCode()
        runCurrent()
        val prompt = assertNotNull(viewModel.uiState.value.captchaPrompt)
        assertEquals(CaptchaPromptKind.SmsSend, prompt.kind)
        viewModel.onCaptchaSolved("sms-validate", "sms-seccode", "sms-challenge")
        runCurrent()
        assertEquals("sms-captcha-key", viewModel.uiState.value.sms.captchaKey)
    }

    @Test
    fun `sms send code requests captcha then sends with solved geetest and starts countdown`() = runTest(dispatcher) {
        viewModel.onTabSelected(LoginTab.Sms)
        viewModel.onScreenStarted()
        runCurrent()
        assertEquals(1, repository.smsCountriesCalls)
        val countries = viewModel.uiState.value.sms.countries
        assertTrue(countries.any { it.cid == "86" })
        assertTrue(countries.any { it.cid == "852" })
        viewModel.onCountrySelected("852")
        viewModel.onTelChange("13800138000")
        viewModel.onSendSmsCode()
        runCurrent()

        val prompt = assertNotNull(viewModel.uiState.value.captchaPrompt)
        assertEquals(CaptchaPromptKind.SmsSend, prompt.kind)
        assertFalse(prompt.isLoading)
        assertNotNull(prompt.configJson)
        assertTrue(repository.smsSendCalls.isEmpty())

        viewModel.onCaptchaSolved("sms-validate", "sms-seccode", "sms-challenge")
        runCurrent()

        val call = repository.smsSendCalls.single()
        assertEquals("852", call.cid)
        assertEquals("13800138000", call.tel)
        val geetest = assertNotNull(call.geetest)
        assertEquals("token", geetest.token)
        assertEquals("sms-validate", geetest.validate)
        assertEquals("sms-seccode", geetest.seccode)
        assertEquals("sms-challenge", geetest.challenge)
        val sms = viewModel.uiState.value.sms
        assertFalse(sms.isSending)
        assertEquals("sms-captcha-key", sms.captchaKey)
        assertTrue(assertNotNull(sms.notice).contains("验证码"))
        assertEquals(60, sms.countdownSeconds)
        assertNull(sms.error)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(59, viewModel.uiState.value.sms.countdownSeconds)
        viewModel.onScreenStopped()
    }

    @Test
    fun `sms send code cancellation does not call send sms`() = runTest(dispatcher) {
        viewModel.onTabSelected(LoginTab.Sms)
        viewModel.onScreenStarted()
        runCurrent()
        viewModel.onTelChange("13800138000")
        viewModel.onSendSmsCode()
        runCurrent()
        assertNotNull(viewModel.uiState.value.captchaPrompt)

        viewModel.onCaptchaCancelled()
        advanceUntilIdle()

        assertTrue(repository.smsSendCalls.isEmpty())
        assertFalse(viewModel.uiState.value.sms.isSending)
        assertNull(viewModel.uiState.value.sms.error)
        assertNull(viewModel.uiState.value.captchaPrompt)
    }

    @Test
    fun `sms send failure maps to chinese message without raw server text`() = runTest(dispatcher) {
        viewModel.onTabSelected(LoginTab.Sms)
        viewModel.onScreenStarted()
        runCurrent()
        repository.smsSendResult = AuthResult.Failure(
            AuthError.TypedError(
                kind = AuthErrorKind.SmsRateLimited,
                error = serverError(86203, "raw-server-secret"),
                message = "raw-server-secret",
            ),
        )
        viewModel.onTelChange("13800138000")
        viewModel.onSendSmsCode()
        runCurrent()
        viewModel.onCaptchaSolved("sms-validate", "sms-seccode", "sms-challenge")
        runCurrent()

        val sms = viewModel.uiState.value.sms
        assertFalse(sms.isSending)
        val error = assertNotNull(sms.error)
        assertEquals("发送过于频繁", error.title)
        assertFalse(error.displayText().contains("raw-server-secret"))
        assertNull(sms.captchaKey)
        assertEquals(0, sms.countdownSeconds)
    }

    @Test
    fun `sms country load failure keeps default country and retry reloads`() = runTest(dispatcher) {
        repository.smsCountriesResult = AppResult.Failure(AppError.NetworkUnavailable)
        viewModel.onTabSelected(LoginTab.Sms)
        viewModel.onScreenStarted()
        runCurrent()

        val failed = viewModel.uiState.value.sms
        assertTrue(failed.countryLoadFailed)
        assertFalse(failed.isLoadingCountries)
        assertEquals(DEFAULT_COUNTRY_ID, failed.cid)
        assertEquals(DEFAULT_COUNTRIES, failed.countries)

        repository.smsCountriesResult = AppResult.Success(
            app.bilume.core.network.SmsCountries(
                common = listOf(app.bilume.core.network.SmsCountry(1, "中国大陆", "86")),
                others = listOf(app.bilume.core.network.SmsCountry(2, "中国香港", "852")),
            ),
        )
        viewModel.onReloadCountries()
        runCurrent()

        val reloaded = viewModel.uiState.value.sms
        assertFalse(reloaded.countryLoadFailed)
        assertEquals(2, reloaded.countries.size)
        assertEquals(2, repository.smsCountriesCalls)
        viewModel.onScreenStopped()
    }

    @Test
    fun `sms login validates code and captcha key before calling repository`() = runTest(dispatcher) {
        viewModel.onTabSelected(LoginTab.Sms)
        viewModel.onTelChange("13800138000")
        viewModel.onSubmitSmsLogin()
        runCurrent()
        assertEquals("请输入验证码", assertNotNull(viewModel.uiState.value.sms.error).title)

        viewModel.onSmsCodeChange("123456")
        viewModel.onSubmitSmsLogin()
        runCurrent()
        assertEquals("请先获取验证码", assertNotNull(viewModel.uiState.value.sms.error).title)
        assertTrue(repository.smsLoginCalls.isEmpty())
    }

    @Test
    fun `sms login success sends captcha key and emits logged in`() = runTest(dispatcher) {
        collectEffects()
        prepareSmsCaptchaKey()
        viewModel.onSmsCodeChange("123456")
        viewModel.onSubmitSmsLogin()
        runCurrent()

        val call = repository.smsLoginCalls.single()
        assertEquals("86", call.cid)
        assertEquals("13800138000", call.tel)
        assertEquals("123456", call.code)
        assertEquals("sms-captcha-key", call.captchaKey)
        assertFalse(viewModel.uiState.value.sms.isSubmitting)
        assertNull(viewModel.uiState.value.sms.error)
        assertEquals(listOf<LoginEffect>(LoginEffect.LoggedIn), effects)
        viewModel.onScreenStopped()
    }

    @Test
    fun `sms login risk response opens native risk verification`() = runTest(dispatcher) {
        collectEffects()
        prepareSmsCaptchaKey()
        val riskUrl = "https://passport.bilibili.com/h5-app/passport/risk/verify?tmp_token=sms-tmp&request_id=sms-req&source=sms"
        repository.smsLoginResult = AuthResult.Failure(
            AuthError.TypedError(
                kind = AuthErrorKind.RiskChallenge,
                error = AppError.Api(0, "risk-raw", ApiErrorKind.RiskControl),
                message = "risk-raw",
                riskUrl = riskUrl,
            ),
        )
        viewModel.onSmsCodeChange("123456")
        viewModel.onSubmitSmsLogin()
        runCurrent()

        val risk = assertNotNull(viewModel.uiState.value.riskVerification)
        assertEquals("sms-tmp", risk.tmpToken)
        assertEquals("sms-req", risk.requestId)
        assertEquals("sms", risk.source)
        assertNull(viewModel.uiState.value.sms.error)
        assertFalse(viewModel.uiState.value.sms.isSubmitting)
        assertTrue(effects.isEmpty())
        viewModel.onScreenStopped()
    }

    @Test
    fun `risk captcha unsupported type reports error without calling risk sms send`() = runTest(dispatcher) {
        openRiskFlow()
        repository.riskCaptchaResult = AppResult.Success(
            RiskCaptcha(
                recaptchaType = "geetest4",
                recaptchaToken = "recaptcha-token",
                gt = "gee-gt",
                challenge = "gee-challenge",
            ),
        )
        viewModel.onRiskSendCode()
        runCurrent()

        val risk = assertNotNull(viewModel.uiState.value.riskVerification)
        assertFalse(risk.isSending)
        val error = assertNotNull(risk.error)
        assertEquals("暂不支持该安全验证", error.title)
        assertTrue(error.description.contains("扫码"))
        assertNull(viewModel.uiState.value.captchaPrompt)
        assertTrue(repository.riskSmsSendCalls.isEmpty())
        viewModel.onUseQrInstead()
        assertNull(viewModel.uiState.value.riskVerification)
        assertEquals(LoginTab.Qr, viewModel.uiState.value.selectedTab)
        viewModel.onScreenStopped()
    }

    @Test
    fun `risk captcha missing gt reports error without calling risk sms send`() = runTest(dispatcher) {
        openRiskFlow()
        repository.riskCaptchaResult = AppResult.Success(
            RiskCaptcha(
                recaptchaType = "geetest",
                recaptchaToken = "recaptcha-token",
                gt = "",
                challenge = "gee-challenge",
            ),
        )
        viewModel.onRiskSendCode()
        runCurrent()

        val risk = assertNotNull(viewModel.uiState.value.riskVerification)
        assertFalse(risk.isSending)
        val error = assertNotNull(risk.error)
        assertEquals("安全验证参数无效", error.title)
        assertTrue(error.description.contains("扫码"))
        assertNull(viewModel.uiState.value.captchaPrompt)
        assertTrue(repository.riskSmsSendCalls.isEmpty())
        viewModel.onScreenStopped()
    }

    @Test
    fun `risk captcha fetch failure maps to actionable error without prompt`() = runTest(dispatcher) {
        openRiskFlow()
        repository.riskCaptchaResult = AppResult.Failure(AppError.NetworkUnavailable)
        viewModel.onRiskSendCode()
        runCurrent()

        val risk = assertNotNull(viewModel.uiState.value.riskVerification)
        assertFalse(risk.isSending)
        assertEquals("网络不可用", assertNotNull(risk.error).title)
        assertNull(viewModel.uiState.value.captchaPrompt)
        assertTrue(repository.riskSmsSendCalls.isEmpty())
        viewModel.onScreenStopped()
    }
}
