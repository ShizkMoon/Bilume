package app.bilume.core.auth

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.network.CookieRefreshInfo
import app.bilume.core.network.CookieRefreshResult
import app.bilume.core.network.LoginResult
import app.bilume.core.network.PasswordKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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
            cookieStore.writeAll(listOf(sessionCookie(value = "b-cookie")))
            AppResult.Success(LoginResult(status = 0, refreshToken = "b-refresh", accessToken = "b-access"))
        }
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        api.cookieRefreshHandler = {
            started.complete(Unit)
            release.await()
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

}
