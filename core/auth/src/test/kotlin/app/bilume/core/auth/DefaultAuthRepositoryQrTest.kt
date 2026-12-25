package app.bilume.core.auth

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.network.NavState
import app.bilume.core.network.QrGenerate
import app.bilume.core.network.QrPoll
import app.bilume.core.network.QrPollStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultAuthRepositoryQrTest {
    @Test
    fun `requestQrLogin returns ticket and rejects blank payload`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.qrGenerateResult = AppResult.Success(
            QrGenerate(url = "https://passport.bilibili.com/h5-app/passport/login/scan?navhide=1&qrcode_key=key-1", qrcodeKey = "key-1"),
        )

        val ticket = harness.repository.requestQrLogin()
        assertIs<AppResult.Success<QrLoginTicket>>(ticket)
        assertEquals("key-1", ticket.value.key)
        assertTrue(ticket.value.qrUrl.startsWith("https://passport.bilibili.com/"))

        harness.api.qrGenerateResult = AppResult.Success(QrGenerate(url = "", qrcodeKey = "key-1"))
        val invalid = harness.repository.requestQrLogin()
        assertIs<AppResult.Failure>(invalid)
        assertIs<AppError.Parse>(invalid.error)
    }

    @Test
    fun `pollQrLogin maps waiting scanned expired and unknown codes`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        val responses = mapOf(
            "key-wait" to QrPoll(status = QrPollStatus.NotScanned, code = 86101),
            "key-scan" to QrPoll(status = QrPollStatus.Scanned, code = 86090),
            "key-expired" to QrPoll(status = QrPollStatus.Expired, code = 86038),
            "key-future" to QrPoll(status = QrPollStatus.Unknown, code = 99999, message = "未知状态"),
        )
        harness.api.qrPollHandler = { key -> AppResult.Success(responses.getValue(key)) }

        assertEquals(QrLoginState.Waiting, harness.repository.pollQrLogin("key-wait"))
        assertEquals(QrLoginState.Scanned, harness.repository.pollQrLogin("key-scan"))
        assertEquals(QrLoginState.Expired, harness.repository.pollQrLogin("key-expired"))

        val unknown = harness.repository.pollQrLogin("key-future")
        assertIs<QrLoginState.Error>(unknown)
        assertIs<AppError.Api>(unknown.error)
        assertEquals(99999, unknown.error.code)
        assertEquals("未知状态", unknown.error.message)

        val blank = harness.repository.pollQrLogin(" ")
        assertIs<QrLoginState.Error>(blank)
        assertIs<AppError.Api>(blank.error)
        assertEquals(-400, blank.error.code)
    }

    @Test
    fun `pollQrLogin maps network failure to Error and propagates cancellation`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.qrPollHandler = { AppResult.Failure(AppError.NetworkUnavailable) }
        assertEquals(
            QrLoginState.Error(AppError.NetworkUnavailable),
            harness.repository.pollQrLogin("key-network"),
        )

        harness.api.qrPollHandler = { throw CancellationException("cancel poll") }
        assertFailsWith<CancellationException> {
            harness.repository.pollQrLogin("key-cancel")
        }
    }

    @Test
    fun `pollQrLogin confirmed stores cookie and session after nav verification`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.api.qrPollHandler = {
            harness.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(
                QrPoll(
                    status = QrPollStatus.Success,
                    code = 0,
                    url = "https://passport.biligame.com/x/passport-login/web/crossDomain?DedeUserID=1001",
                    refreshToken = "qr-refresh",
                    timestamp = 1_700_000_000L,
                ),
            )
        }

        val state = harness.repository.pollQrLogin("key-confirm")
        assertEquals(QrLoginState.Confirmed, state)
        assertEquals(AuthState.LoggedIn(mid = 1001L, uname = "测试用户", avatarUrl = "https://i0.hdslb.com/face.png"), harness.repository.authState.value)
        assertEquals(1, harness.api.navCalls)
        val session = harness.sessionStore.stored
        assertIs<app.bilume.core.datastore.SessionData>(session)
        assertEquals(1001L, session.mid)
        assertEquals("测试用户", session.uname)
        assertEquals("https://i0.hdslb.com/face.png", session.avatarUrl)
        assertEquals("qr-refresh", session.refreshToken)
        assertEquals(listOf("SESSDATA"), session.cookies.map { it.name })
    }

    @Test
    fun `pollQrLogin confirmed without cookie or with guest nav does not log in`() = runTest {
        val noCookie = AuthHarness(session = null, cookies = emptyList())
        noCookie.api.navHandler = { AppResult.Success(sampleNav) }
        noCookie.api.qrPollHandler = { AppResult.Success(QrPoll(QrPollStatus.Success, 0)) }
        val missingCookie = noCookie.repository.pollQrLogin("key-no-cookie")
        assertEquals(QrLoginState.Error(AppError.LoginRequired), missingCookie)
        assertEquals(0, noCookie.api.navCalls)
        assertNull(noCookie.sessionStore.stored)
        assertEquals(AuthState.Unknown, noCookie.repository.authState.value)

        val guestNav = AuthHarness(session = null, cookies = emptyList())
        guestNav.api.navHandler = { AppResult.Success(NavState(isLogin = false)) }
        guestNav.api.qrPollHandler = {
            guestNav.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(QrPoll(QrPollStatus.Success, 0))
        }
        val invalid = guestNav.repository.pollQrLogin("key-guest")
        assertEquals(QrLoginState.Error(AppError.LoginRequired), invalid)
        assertEquals(AuthState.Guest, guestNav.repository.authState.value)
        assertNull(guestNav.sessionStore.stored)
        assertTrue(guestNav.cookieStore.cookies.isEmpty())
    }

    @Test
    fun `awaitQrLogin emits only state changes and completes on confirmed`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        val queue = ArrayDeque(
            listOf(
                QrPoll(QrPollStatus.NotScanned, 86101),
                QrPoll(QrPollStatus.NotScanned, 86101),
                QrPoll(QrPollStatus.Scanned, 86090),
                QrPoll(QrPollStatus.Scanned, 86090),
                QrPoll(QrPollStatus.Success, 0, refreshToken = "qr-refresh"),
            ),
        )
        harness.api.qrPollHandler = {
            val next = queue.removeFirst()
            if (next.code == 0) harness.cookieStore.writeAll(listOf(sessionCookie()))
            AppResult.Success(next)
        }
        val states = mutableListOf<QrLoginState>()

        val result = harness.repository.awaitQrLogin(
            ticket = QrLoginTicket("https://qr", "key-1"),
            pollIntervalMs = 1_000L,
            timeoutMs = 10_000L,
        ) { states += it }

        assertEquals(QrLoginState.Confirmed, result)
        assertEquals(listOf(QrLoginState.Waiting, QrLoginState.Scanned, QrLoginState.Confirmed), states)
        assertEquals(List(5) { "key-1" }, harness.api.qrPollKeys)
    }

    @Test
    fun `awaitQrLogin returns expired on timeout`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.qrPollHandler = { AppResult.Success(QrPoll(QrPollStatus.NotScanned, 86101)) }
        val states = mutableListOf<QrLoginState>()

        val result = harness.repository.awaitQrLogin(
            ticket = QrLoginTicket("https://qr", "key-timeout"),
            pollIntervalMs = 1_000L,
            timeoutMs = 2_500L,
        ) { states += it }

        assertEquals(QrLoginState.Expired, result)
        assertEquals(listOf(QrLoginState.Waiting, QrLoginState.Expired), states)
    }

    @Test
    fun `awaitQrLogin stops on error and cancellation propagates`() = runTest {
        val failing = AuthHarness(session = null, cookies = emptyList())
        failing.api.qrPollHandler = { AppResult.Failure(AppError.Timeout) }
        val states = mutableListOf<QrLoginState>()
        val errorResult = failing.repository.awaitQrLogin(
            ticket = QrLoginTicket("https://qr", "key-error"),
            pollIntervalMs = 1_000L,
            timeoutMs = 10_000L,
        ) { states += it }
        assertEquals(QrLoginState.Error(AppError.Timeout), errorResult)
        assertEquals(listOf<QrLoginState>(QrLoginState.Error(AppError.Timeout)), states)
        assertEquals(1, failing.api.qrPollKeys.size)

        val cancelling = AuthHarness(session = null, cookies = emptyList())
        cancelling.api.qrPollHandler = { AppResult.Success(QrPoll(QrPollStatus.NotScanned, 86101)) }
        var emissions = 0
        val job = launch {
            cancelling.repository.awaitQrLogin(
                ticket = QrLoginTicket("https://qr", "key-cancel"),
                pollIntervalMs = 1_000L,
                timeoutMs = 10_000L,
            ) { emissions++ }
        }
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(1, cancelling.api.qrPollKeys.size)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(1, emissions)

        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, cancelling.api.qrPollKeys.size)
    }

    @Test
    fun `expired ticket can be regenerated and polled with a new key`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        var generation = 0
        harness.api.qrGenerateResult = AppResult.Success(QrGenerate("https://qr", "key-old"))
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.api.qrPollHandler = { key ->
            when (key) {
                "key-old" -> AppResult.Success(QrPoll(QrPollStatus.Expired, 86038))
                else -> {
                    harness.cookieStore.writeAll(listOf(sessionCookie()))
                    AppResult.Success(QrPoll(QrPollStatus.Success, 0))
                }
            }
        }

        val first = harness.repository.requestQrLogin()
        assertIs<AppResult.Success<QrLoginTicket>>(first)
        assertEquals("key-old", first.value.key)
        assertEquals(QrLoginState.Expired, harness.repository.pollQrLogin(first.value.key))

        generation++
        harness.api.qrGenerateResult = AppResult.Success(QrGenerate("https://qr", "key-new-$generation"))
        val second = harness.repository.requestQrLogin()
        assertIs<AppResult.Success<QrLoginTicket>>(second)
        assertEquals("key-new-1", second.value.key)
        assertEquals(QrLoginState.Confirmed, harness.repository.pollQrLogin(second.value.key))
        assertEquals(listOf("key-old", "key-new-1"), harness.api.qrPollKeys)
        assertEquals(1001L, harness.sessionStore.stored?.mid)
    }

    @Test
    fun `requestQrLogin tv mode uses tv auth code and marks ticket`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.qrGenerateResult = AppResult.Failure(AppError.Api(-404, "web disabled", app.bilume.core.common.ApiErrorKind.Unknown))
        harness.api.tvQrGenerateResult = AppResult.Success(
            QrGenerate(url = "https://passport.bilibili.com/h5-app/passport/login/scan?auth_code=tv-1", qrcodeKey = "tv-1"),
        )

        val ticket = harness.repository.requestQrLogin(QrLoginMode.Tv)
        val value = assertIs<AppResult.Success<QrLoginTicket>>(ticket).value
        assertEquals("tv-1", value.key)
        assertEquals(QrLoginMode.Tv, value.mode)

        harness.api.tvQrGenerateResult = AppResult.Success(QrGenerate(url = "", qrcodeKey = "tv-1"))
        val invalid = harness.repository.requestQrLogin(QrLoginMode.Tv)
        val error = assertIs<AppError.Parse>(assertIs<AppResult.Failure>(invalid).error)
        assertEquals(app.bilume.core.network.ProtocolConfig.Paths.TV_QR_AUTH_CODE, error.path)
    }

    @Test
    fun `pollQrLogin tv mode maps status and persists access token on confirmation`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.qrPollHandler = { AppResult.Failure(AppError.Api(-404, "web disabled", app.bilume.core.common.ApiErrorKind.Unknown)) }
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.api.tvQrPollHandler = { code ->
            when (code) {
                "tv-wait" -> AppResult.Success(QrPoll(QrPollStatus.NotScanned, 86039))
                "tv-scan" -> AppResult.Success(QrPoll(QrPollStatus.Scanned, 86090))
                "tv-expired" -> AppResult.Success(QrPoll(QrPollStatus.Expired, 86038))
                else -> {
                    harness.cookieStore.writeAll(listOf(sessionCookie()))
                    AppResult.Success(
                        QrPoll(
                            status = QrPollStatus.Success,
                            code = 0,
                            refreshToken = "tv-refresh",
                            accessToken = "tv-access",
                            timestamp = 1_700_000_000L,
                        ),
                    )
                }
            }
        }

        assertEquals(QrLoginState.Waiting, harness.repository.pollQrLogin("tv-wait", QrLoginMode.Tv))
        assertEquals(QrLoginState.Scanned, harness.repository.pollQrLogin("tv-scan", QrLoginMode.Tv))
        assertEquals(QrLoginState.Expired, harness.repository.pollQrLogin("tv-expired", QrLoginMode.Tv))
        assertEquals(QrLoginState.Confirmed, harness.repository.pollQrLogin("tv-confirm", QrLoginMode.Tv))
        assertEquals(listOf("tv-wait", "tv-scan", "tv-expired", "tv-confirm"), harness.api.tvQrPollCodes)
        assertTrue(harness.api.qrPollKeys.isEmpty())

        val stored = assertNotNull(harness.sessionStore.stored)
        assertEquals("tv-refresh", stored.refreshToken)
        assertEquals("tv-access", stored.accessKey)
    }

    @Test
    fun `awaitQrLogin polls tv ticket with its mode`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.api.tvQrPollHandler = { key ->
            if (key == "tv-key") {
                harness.cookieStore.writeAll(listOf(sessionCookie()))
                AppResult.Success(QrPoll(QrPollStatus.Success, 0, accessToken = "tv-access"))
            } else {
                AppResult.Success(QrPoll(QrPollStatus.NotScanned, 86039))
            }
        }
        val ticket = QrLoginTicket(qrUrl = "https://qr", key = "tv-key", mode = QrLoginMode.Tv)

        val result = harness.repository.awaitQrLogin(ticket, pollIntervalMs = 10L, timeoutMs = 1_000L) {}

        assertEquals(QrLoginState.Confirmed, result)
        assertEquals(listOf("tv-key"), harness.api.tvQrPollCodes)
        assertTrue(harness.api.qrPollKeys.isEmpty())
    }

    @Test
    fun `logout during qr confirm rejects stale response and clears its cookie`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        harness.api.qrPollHandler = {
            val requestEpoch = harness.cookieJar.authGuard.capture()
            started.complete(Unit)
            release.await()
            harness.cookieJar.putCookies(
                listOf(sessionCookie(value = "stale-qr")),
                requestEpoch,
            )
            AppResult.Success(
                QrPoll(
                    status = QrPollStatus.Success,
                    code = 0,
                    refreshToken = "stale-qr-refresh",
                ),
            )
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val pending = async { harness.repository.pollQrLogin("key-stale") }
        started.await()
        harness.repository.logout()
        release.complete(Unit)

        assertIs<QrLoginState.Error>(pending.await())
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
        assertEquals(0, harness.api.navCalls)
    }

}
