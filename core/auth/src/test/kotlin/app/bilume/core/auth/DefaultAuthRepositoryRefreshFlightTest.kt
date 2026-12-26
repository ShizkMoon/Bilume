package app.bilume.core.auth

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.network.CookieRefreshInfo
import app.bilume.core.network.CookieRefreshResult
import app.bilume.core.network.LoginResult
import app.bilume.core.network.PasswordKey
import app.bilume.core.network.ProtocolConfig
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultAuthRepositoryRefreshFlightTest {
    private fun refreshSuccess(refreshToken: String = "rt-new"): AppResult<CookieRefreshResult> =
        AppResult.Success(
            CookieRefreshResult(
                refreshed = true,
                info = CookieRefreshInfo(refresh = true, refreshToken = refreshToken),
            ),
        )

    private suspend fun AuthHarness.restoreLoggedIn() {
        api.navHandler = { AppResult.Success(sampleNav) }
        repository.restore()
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), repository.authState.value)
    }

    @Test
    fun `cancellation after publishing refreshing rolls back state before refresh body`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.restoreLoggedIn()
        harness.api.cookieRefreshHandler = { error("取消后不应进入刷新体") }
        val refreshJobRef = AtomicReference<Job?>()
        val collector = launch(Dispatchers.Unconfined) {
            harness.repository.authState.collect { state ->
                if (state is AuthState.Refreshing) refreshJobRef.get()?.cancel()
            }
        }
        val refreshJob = launch(Dispatchers.Default, start = CoroutineStart.LAZY) {
            harness.repository.refreshCookieIfNeeded()
        }
        refreshJobRef.set(refreshJob)
        refreshJob.start()
        refreshJob.join()

        assertTrue(refreshJob.isCancelled)
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)
        assertEquals(0, harness.api.cookieRefreshCalls)
        collector.cancel()
        collector.join()
    }

    @Test
    fun `five concurrent refreshCookieIfNeeded calls share one refresh`() = runTest {
        val harness = AuthHarness(session = storedSession(uname = "旧昵称"), cookies = listOf(sessionCookie()))
        harness.restoreLoggedIn()
        val savesBefore = harness.sessionStore.saveCount
        val navCallsBefore = harness.api.navCalls
        val gate = CompletableDeferred<Unit>()
        harness.api.cookieRefreshHandler = {
            gate.await()
            refreshSuccess()
        }
        harness.api.navHandler = { AppResult.Success(sampleNav.copy(uname = "刷新后昵称")) }

        val results = List(5) { async { harness.repository.refreshCookieIfNeeded() } }
        advanceUntilIdle()

        assertEquals(1, harness.api.cookieRefreshCalls)
        assertEquals(0, harness.api.navCalls - navCallsBefore)

        gate.complete(Unit)
        advanceUntilIdle()

        results.awaitAll().forEach { assertIs<AppResult.Success<Unit>>(it) }
        assertEquals(1, harness.api.cookieRefreshCalls)
        assertEquals(1, harness.api.navCalls - navCallsBefore)
        assertEquals(savesBefore + 1, harness.sessionStore.saveCount)
        assertEquals("刷新后昵称", harness.sessionStore.stored?.uname)
        assertEquals("rt-new", harness.sessionStore.stored?.refreshToken)
        assertEquals(
            AuthState.LoggedIn(1001L, "刷新后昵称", "https://i0.hdslb.com/face.png"),
            harness.repository.authState.value,
        )
    }

    @Test
    fun `mixed refreshCookieIfNeeded and refreshToken calls share one refresh`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.restoreLoggedIn()
        val savesBefore = harness.sessionStore.saveCount
        val gate = CompletableDeferred<Unit>()
        harness.api.cookieRefreshHandler = {
            gate.await()
            refreshSuccess()
        }
        harness.api.navHandler = { AppResult.Success(sampleNav.copy(uname = "刷新后昵称")) }

        val results = List(3) { async { harness.repository.refreshCookieIfNeeded() } } +
            List(2) { async { harness.repository.refreshToken() } }
        advanceUntilIdle()
        assertEquals(1, harness.api.cookieRefreshCalls)

        gate.complete(Unit)
        advanceUntilIdle()

        results.awaitAll().forEach { assertIs<AppResult.Success<Unit>>(it) }
        assertEquals(1, harness.api.cookieRefreshCalls)
        assertEquals(savesBefore + 1, harness.sessionStore.saveCount)
        assertEquals("rt-new", harness.sessionStore.stored?.refreshToken)
    }

    @Test
    fun `failed refresh is shared but not cached and next call retries`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.restoreLoggedIn()
        val gate = CompletableDeferred<Unit>()
        var attempts = 0
        harness.api.cookieRefreshHandler = {
            attempts++
            gate.await()
            if (attempts == 1) AppResult.Failure(AppError.NetworkUnavailable) else refreshSuccess()
        }
        harness.api.navHandler = { AppResult.Success(sampleNav.copy(uname = "刷新后昵称")) }

        val results = List(3) { async { harness.repository.refreshCookieIfNeeded() } }
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()

        results.awaitAll().forEach { assertIs<AppResult.Failure>(it) }
        assertEquals(1, harness.api.cookieRefreshCalls)
        assertEquals(
            AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"),
            harness.repository.authState.value,
        )

        val retry = harness.repository.refreshCookieIfNeeded()

        assertIs<AppResult.Success<Unit>>(retry)
        assertEquals(2, harness.api.cookieRefreshCalls)
        assertEquals("rt-new", harness.sessionStore.stored?.refreshToken)
    }

    @Test
    fun `cancelling a waiting caller does not cancel shared refresh`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.restoreLoggedIn()
        val savesBefore = harness.sessionStore.saveCount
        val gate = CompletableDeferred<Unit>()
        harness.api.cookieRefreshHandler = {
            gate.await()
            refreshSuccess()
        }
        harness.api.navHandler = { AppResult.Success(sampleNav.copy(uname = "刷新后昵称")) }

        val leader = async { harness.repository.refreshCookieIfNeeded() }
        val cancelledWaiter = async { harness.repository.refreshToken() }
        val otherWaiter = async { harness.repository.refreshCookieIfNeeded() }
        advanceUntilIdle()
        assertEquals(1, harness.api.cookieRefreshCalls)

        cancelledWaiter.cancel()
        advanceUntilIdle()
        assertTrue(cancelledWaiter.isCancelled)

        gate.complete(Unit)
        advanceUntilIdle()

        assertIs<AppResult.Success<Unit>>(leader.await())
        assertIs<AppResult.Success<Unit>>(otherWaiter.await())
        assertEquals(1, harness.api.cookieRefreshCalls)
        assertEquals(savesBefore + 1, harness.sessionStore.saveCount)
    }

    @Test
    fun `cancelling the leader lets a waiter take over and succeed`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.restoreLoggedIn()
        val savesBefore = harness.sessionStore.saveCount
        val gate = CompletableDeferred<Unit>()
        harness.api.cookieRefreshHandler = {
            gate.await()
            refreshSuccess()
        }
        harness.api.navHandler = { AppResult.Success(sampleNav.copy(uname = "刷新后昵称")) }

        val leader = async { harness.repository.refreshCookieIfNeeded() }
        val waiter = async { harness.repository.refreshToken() }
        advanceUntilIdle()
        assertEquals(1, harness.api.cookieRefreshCalls)
        assertEquals(AuthState.Refreshing, harness.repository.authState.value)

        leader.cancel()
        advanceUntilIdle()

        assertTrue(leader.isCancelled)
        assertEquals(2, harness.api.cookieRefreshCalls)
        assertEquals(AuthState.Refreshing, harness.repository.authState.value)

        gate.complete(Unit)
        advanceUntilIdle()

        assertIs<AppResult.Success<Unit>>(waiter.await())
        assertEquals(savesBefore + 1, harness.sessionStore.saveCount)
        assertEquals("rt-new", harness.sessionStore.stored?.refreshToken)
        assertEquals(
            AuthState.LoggedIn(1001L, "刷新后昵称", "https://i0.hdslb.com/face.png"),
            harness.repository.authState.value,
        )
    }

    @Test
    fun `waiter taking over refresh after login commit does not touch new session`() = runTest {
        val harness = AuthHarness(session = storedSession(uname = "A用户"), cookies = listOf(sessionCookie(value = "sess-a")))
        harness.restoreLoggedIn()
        val gate = CompletableDeferred<Unit>()
        harness.api.cookieRefreshHandler = {
            gate.await()
            refreshSuccess("a-refresh")
        }

        val leader = async { harness.repository.refreshCookieIfNeeded() }
        val waiter = async { harness.repository.refreshCookieIfNeeded() }
        advanceUntilIdle()
        assertEquals(1, harness.api.cookieRefreshCalls)
        assertEquals(AuthState.Refreshing, harness.repository.authState.value)

        harness.api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
        harness.api.appPasswordLoginHandler = {
            val requestEpoch = harness.cookieJar.authGuard.capture()
            assertTrue(harness.cookieJar.putCookies(listOf(sessionCookie(value = "sess-b")), requestEpoch))
            AppResult.Success(LoginResult(status = 0, refreshToken = "b-refresh", accessToken = "b-access"))
        }
        harness.api.navHandler = {
            AppResult.Success(sampleNav.copy(mid = 2002L, uname = "B用户", face = "https://i0.hdslb.com/b.png"))
        }
        val login = harness.repository.loginByPassword("13800000000", "pw-b")
        assertIs<AuthResult.Success<AuthSession>>(login)
        val loginEpoch = harness.repository.currentAuthEpoch()
        val navCallsAfterLogin = harness.api.navCalls
        assertEquals(AuthState.LoggedIn(2002L, "B用户", "https://i0.hdslb.com/b.png"), harness.repository.authState.value)
        assertEquals("b-refresh", harness.sessionStore.stored?.refreshToken)
        assertEquals("sess-b", harness.cookieStore.cookies.singleOrNull()?.value)

        harness.api.cookieRefreshHandler = { refreshSuccess("unexpected-b-refresh") }
        leader.cancel()
        advanceUntilIdle()

        assertTrue(leader.isCancelled)
        val waiterOutcome = waiter.await()
        assertIs<AppResult.Failure>(waiterOutcome)
        assertEquals(AppError.LoginRequired, waiterOutcome.error)
        assertEquals(1, harness.api.cookieRefreshCalls, "旧 epoch 等待者不得对已提交的新会话发起刷新")
        assertEquals(navCallsAfterLogin, harness.api.navCalls)
        assertEquals(loginEpoch, harness.repository.currentAuthEpoch())
        assertEquals(AuthState.LoggedIn(2002L, "B用户", "https://i0.hdslb.com/b.png"), harness.repository.authState.value)
        assertEquals("b-refresh", harness.sessionStore.stored?.refreshToken)
        assertEquals("b-access", harness.sessionStore.stored?.accessKey)
        assertEquals("sess-b", harness.cookieStore.cookies.singleOrNull()?.value)
    }

    private fun AuthHarness.setupRefreshRacingLoginB(
        refreshResult: AppResult<CookieRefreshResult>,
    ): Pair<CompletableDeferred<Unit>, CompletableDeferred<Unit>> {
        val navQueue = ArrayDeque(
            listOf(
                sampleNav.copy(mid = 2002L, uname = "B用户", face = "https://i0.hdslb.com/b.png"),
                sampleNav,
                sampleNav,
            ),
        )
        api.navHandler = { AppResult.Success(navQueue.removeFirst()) }
        api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
        api.appPasswordLoginHandler = {
            val requestEpoch = cookieJar.authGuard.capture()
            assertTrue(cookieJar.putCookies(listOf(sessionCookie(value = "b-cookie")), requestEpoch))
            AppResult.Success(LoginResult(status = 0, refreshToken = "b-refresh", accessToken = "b-access"))
        }
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        api.cookieRefreshHandler = {
            started.complete(Unit)
            release.await()
            // 模拟旧 refresh 响应通过 OkHttp CookieJar 写回 Set-Cookie；epoch 已失效时必须被拒绝。
            val requestEpoch = cookieJar.authGuard.sendingEpoch()
            cookieJar.withRequestEpoch(requestEpoch) {
                cookieJar.saveFromResponse(
                    "https://api.bilibili.com/x".toHttpUrl(),
                    listOf(
                        Cookie.Builder()
                            .name("SESSDATA")
                            .value("stale-refresh-cookie")
                            .domain(ProtocolConfig.COOKIE_DOMAIN)
                            .path("/")
                            .build(),
                    ),
                )
            }
            refreshResult
        }
        return started to release
    }

    private suspend fun AuthHarness.assertLoginBRacingRefresh(refreshResult: AppResult<CookieRefreshResult>) =
        coroutineScope {
            restoreLoggedIn()
            val beforeNavCalls = api.navCalls
            val (started, release) = setupRefreshRacingLoginB(refreshResult)
            val refresh = async { repository.refreshCookieIfNeeded() }
            started.await()
            assertEquals(AuthState.Refreshing, repository.authState.value)

            val login = async { repository.loginByPassword("13800000000", "pw-b") }
            val session = login.await()
            assertIs<AuthResult.Success<AuthSession>>(session)
            assertEquals(2002L, session.value.mid)

            release.complete(Unit)
            val refreshOutcome = refresh.await()

            assertIs<AppResult.Failure>(refreshOutcome)
            assertEquals(
                AuthState.LoggedIn(2002L, "B用户", "https://i0.hdslb.com/b.png"),
                repository.authState.value,
            )
            assertEquals(2002L, sessionStore.stored?.mid)
            assertEquals("b-cookie", cookieStore.cookies.singleOrNull()?.value)
            assertEquals("b-cookie", cookieJar.cookieValue("SESSDATA"))
            assertEquals(beforeNavCalls + 1, api.navCalls)
        }

    @Test
    fun `login B invalidates in-flight refresh A success and keeps B`() = runTest {
        val harness = AuthHarness(session = storedSession(uname = "A用户"), cookies = listOf(sessionCookie()))
        harness.assertLoginBRacingRefresh(refreshSuccess())
    }

    @Test
    fun `login B invalidates in-flight refresh A failure rollback and keeps B`() = runTest {
        val harness = AuthHarness(session = storedSession(uname = "A用户"), cookies = listOf(sessionCookie()))
        harness.assertLoginBRacingRefresh(AppResult.Failure(AppError.Timeout))
    }

    @Test
    fun `stale login A response during active login B is rejected when B fails`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.repository.logout()
        harness.api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
        val aStarted = CompletableDeferred<Unit>()
        val aRelease = CompletableDeferred<Unit>()
        val bStarted = CompletableDeferred<Unit>()
        val bRelease = CompletableDeferred<Unit>()
        var attempts = 0
        harness.api.appPasswordLoginHandler = {
            attempts++
            if (attempts == 1) {
                aStarted.complete(Unit)
                aRelease.await()
                val requestEpoch = harness.cookieGuard.sendingEpoch()
                assertFalse(
                    harness.cookieJar.putCookies(
                        listOf(sessionCookie(value = "stale-a")),
                        requestEpoch,
                    ),
                )
                AppResult.Success(LoginResult(status = 0, refreshToken = "a-refresh"))
            } else {
                bStarted.complete(Unit)
                bRelease.await()
                AppResult.Failure(AppError.NetworkUnavailable)
            }
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val a = async { harness.repository.loginByPassword("a", "pw-a") }
        aStarted.await()
        val b = async { harness.repository.loginByPassword("b", "pw-b") }
        bStarted.await()

        aRelease.complete(Unit)
        assertIs<AuthResult.Failure>(a.await())
        assertTrue(harness.cookieStore.cookies.isEmpty())
        assertTrue(harness.cookieJar.all().isEmpty())

        bRelease.complete(Unit)
        assertIs<AuthResult.Failure>(b.await())
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
        assertTrue(harness.cookieJar.all().isEmpty())
        assertEquals(0, harness.api.navCalls)
    }

    @Test
    fun `stale login A response after login B succeeds cannot overwrite B cookie`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.repository.logout()
        harness.api.passwordKeyResult = AppResult.Success(PasswordKey("h", "k"))
        val aStarted = CompletableDeferred<Unit>()
        val aRelease = CompletableDeferred<Unit>()
        var attempts = 0
        harness.api.appPasswordLoginHandler = {
            attempts++
            if (attempts == 1) {
                aStarted.complete(Unit)
                aRelease.await()
                val requestEpoch = harness.cookieGuard.sendingEpoch()
                harness.cookieJar.withRequestEpoch(requestEpoch) {
                    harness.cookieJar.saveFromResponse(
                        "https://api.bilibili.com/x".toHttpUrl(),
                        listOf(
                            Cookie.Builder()
                                .name("SESSDATA")
                                .value("stale-a-cookie")
                                .domain(ProtocolConfig.COOKIE_DOMAIN)
                                .path("/")
                                .build(),
                        ),
                    )
                }
                AppResult.Success(LoginResult(status = 0, refreshToken = "a-refresh"))
            } else {
                val requestEpoch = harness.cookieJar.authGuard.capture()
                assertTrue(harness.cookieJar.putCookies(listOf(sessionCookie(value = "b-cookie")), requestEpoch))
                AppResult.Success(LoginResult(status = 0, refreshToken = "b-refresh"))
            }
        }
        harness.api.navHandler = {
            AppResult.Success(sampleNav.copy(mid = 2002L, uname = "B用户", face = "https://i0.hdslb.com/b.png"))
        }

        val a = async { harness.repository.loginByPassword("a", "pw-a") }
        aStarted.await()
        val b = harness.repository.loginByPassword("b", "pw-b")
        assertIs<AuthResult.Success<AuthSession>>(b)

        aRelease.complete(Unit)
        assertIs<AuthResult.Failure>(a.await())
        assertEquals(AuthState.LoggedIn(2002L, "B用户", "https://i0.hdslb.com/b.png"), harness.repository.authState.value)
        assertEquals(2002L, harness.sessionStore.stored?.mid)
        assertEquals("b-cookie", harness.cookieStore.cookies.singleOrNull()?.value)
        assertEquals("b-cookie", harness.cookieJar.cookieValue("SESSDATA"))
        assertEquals(1, harness.api.navCalls)
    }

    @Test
    fun `login A request sent after newer B fails still carries A epoch and cannot write`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())
        harness.repository.logout()
        val aStarted = CompletableDeferred<Unit>()
        val aRelease = CompletableDeferred<Unit>()
        var keyCalls = 0
        harness.api.passwordKeyHandler = {
            keyCalls++
            if (keyCalls == 1) {
                aStarted.complete(Unit)
                aRelease.await()
            }
            AppResult.Success(PasswordKey("h", "k"))
        }
        harness.api.appPasswordLoginHandler = { call ->
            if (call.username == "a") {
                val requestEpoch = harness.cookieGuard.sendingEpoch()
                assertFalse(
                    harness.cookieJar.putCookies(
                        listOf(sessionCookie(value = "stale-a")),
                        requestEpoch,
                    ),
                )
                harness.cookieJar.withRequestEpoch(requestEpoch) {
                    harness.cookieJar.saveFromResponse(
                        "https://api.bilibili.com/x".toHttpUrl(),
                        listOf(
                            Cookie.Builder()
                                .name("SESSDATA")
                                .value("stale-a-cookie")
                                .domain(ProtocolConfig.COOKIE_DOMAIN)
                                .path("/")
                                .build(),
                        ),
                    )
                }
                AppResult.Success(LoginResult(status = 0, refreshToken = "a-refresh"))
            } else {
                AppResult.Failure(AppError.NetworkUnavailable)
            }
        }
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        val a = async { harness.repository.loginByPassword("a", "pw-a", geetest = sampleGeetest) }
        aStarted.await()
        val b = harness.repository.loginByPassword("b", "pw-b", geetest = sampleGeetest)
        assertIs<AuthResult.Failure>(b)
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertTrue(harness.cookieStore.cookies.isEmpty())

        aRelease.complete(Unit)
        assertIs<AuthResult.Failure>(a.await())
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
        assertTrue(harness.cookieJar.all().isEmpty())
        assertEquals(0, harness.api.navCalls)
    }

}
