package app.bilume.core.auth

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.MediaErrorKind
import app.bilume.core.datastore.SessionData
import app.bilume.core.network.CookieRefreshInfo
import app.bilume.core.network.CookieRefreshResult
import app.bilume.core.network.NavState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultAuthRepositorySessionTest {
    @Test
    fun `restoreLocal publishes cached session without calling nav`() = runTest {
        val harness = AuthHarness(
            session = storedSession(uname = "离线昵称"),
            cookies = listOf(sessionCookie()),
        )
        harness.api.navHandler = { error("restoreLocal must not call nav") }

        harness.repository.restoreLocal()

        assertEquals(
            AuthState.LoggedIn(1001L, "离线昵称", "https://i0.hdslb.com/avatar.png"),
            harness.repository.authState.value,
        )
        assertEquals(0, harness.api.navCalls)
    }

    @Test
    fun `restoreLocal without session or cookies becomes guest without calling nav`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())

        harness.repository.restoreLocal()

        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertEquals(0, harness.api.navCalls)
    }

    @Test
    fun `restoreLocal with cookie but no session keeps unknown until remote verification`() = runTest {
        val harness = AuthHarness(session = null, cookies = listOf(sessionCookie()))

        harness.repository.restoreLocal()

        assertEquals(AuthState.Unknown, harness.repository.authState.value)
        assertEquals(0, harness.api.navCalls)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `restore keeps locally restored session while slow nav is pending`() = runTest {
        val harness = AuthHarness(
            session = storedSession(uname = "旧昵称"),
            cookies = listOf(sessionCookie()),
        )
        val navGate = CompletableDeferred<Unit>()
        harness.api.navHandler = {
            navGate.await()
            AppResult.Success(sampleNav)
        }
        harness.repository.restoreLocal()

        val remote = async { harness.repository.restore() }
        runCurrent()

        assertEquals(
            AuthState.LoggedIn(1001L, "旧昵称", "https://i0.hdslb.com/avatar.png"),
            harness.repository.authState.value,
        )
        assertEquals(1, harness.api.navCalls)

        navGate.complete(Unit)
        remote.await()

        assertEquals(
            AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"),
            harness.repository.authState.value,
        )
        assertEquals("测试用户", harness.sessionStore.stored?.uname)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `concurrent restore calls share a single nav verification`() = runTest {
        val harness = AuthHarness(
            session = storedSession(uname = "旧昵称"),
            cookies = listOf(sessionCookie()),
        )
        val navGate = CompletableDeferred<Unit>()
        harness.api.navHandler = {
            navGate.await()
            AppResult.Success(sampleNav)
        }

        val first = async { harness.repository.restore() }
        val second = async { harness.repository.restore() }
        runCurrent()

        assertEquals(1, harness.api.navCalls)

        navGate.complete(Unit)
        first.await()
        second.await()

        assertEquals(1, harness.api.navCalls)
        assertEquals("测试用户", harness.repository.authState.value.let { (it as AuthState.LoggedIn).uname })
    }

    @Test
    fun `restore without session or cookies becomes guest without calling nav`() = runTest {
        val harness = AuthHarness(session = null, cookies = emptyList())

        harness.repository.restore()

        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertEquals(0, harness.api.navCalls)
    }

    @Test
    fun `restore with valid session verifies nav and refreshes profile`() = runTest {
        val harness = AuthHarness(
            session = storedSession(uname = "旧昵称", avatarUrl = "").copy(refreshToken = "rt-old"),
            cookies = listOf(sessionCookie()),
        )
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        harness.repository.restore()

        assertEquals(
            AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"),
            harness.repository.authState.value,
        )
        assertEquals(1, harness.api.navCalls)
        val stored = harness.sessionStore.stored
        assertIs<SessionData>(stored)
        assertEquals("测试用户", stored.uname)
        assertEquals("https://i0.hdslb.com/face.png", stored.avatarUrl)
        assertEquals("rt-old", stored.refreshToken)
        assertEquals(listOf(sessionCookie()), stored.cookies)
    }

    @Test
    fun `restore with cookie but no session calls nav and saves session`() = runTest {
        val harness = AuthHarness(session = null, cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        harness.repository.restore()

        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)
        assertEquals(1, harness.api.navCalls)
        assertEquals(1001L, harness.sessionStore.stored?.mid)
        assertEquals(listOf(sessionCookie()), harness.sessionStore.stored?.cookies)
    }

    @Test
    fun `restore syncs session cookie snapshot into empty cookie store`() = runTest {
        val harness = AuthHarness(
            session = storedSession(cookies = listOf(sessionCookie())),
            cookies = emptyList(),
        )
        harness.api.navHandler = { AppResult.Success(sampleNav) }

        harness.repository.restore()

        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)
        assertEquals(listOf(sessionCookie()), harness.cookieStore.cookies)
        assertEquals(listOf(sessionCookie()), harness.sessionStore.stored?.cookies)
    }

    @Test
    fun `restore with expired cookie session clears and becomes guest`() = runTest {
        val harness = AuthHarness(
            session = storedSession(uname = "旧账号"),
            cookies = listOf(sessionCookie()),
        )
        harness.api.navHandler = { AppResult.Failure(AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized)) }

        harness.repository.restore()

        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
        assertEquals(1, harness.sessionStore.clearCount)
    }

    @Test
    fun `restore clears session when nav says not logged in`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Success(NavState(isLogin = false)) }

        harness.repository.restore()

        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
    }

    @Test
    fun `restore transient failure keeps offline session`() = runTest {
        val harness = AuthHarness(
            session = storedSession(uname = "离线昵称"),
            cookies = listOf(sessionCookie()),
        )
        harness.api.navHandler = { AppResult.Failure(AppError.NetworkUnavailable) }

        harness.repository.restore()

        assertEquals(
            AuthState.LoggedIn(1001L, "离线昵称", "https://i0.hdslb.com/avatar.png"),
            harness.repository.authState.value,
        )
        assertEquals("离线昵称", harness.sessionStore.stored?.uname)
        assertEquals(listOf(sessionCookie()), harness.cookieStore.cookies)
    }

    @Test
    fun `restore transient failure without cached session becomes guest`() = runTest {
        val harness = AuthHarness(session = null, cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Failure(AppError.Timeout) }

        harness.repository.restore()

        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertEquals(listOf(sessionCookie()), harness.cookieStore.cookies)
    }

    @Test
    fun `restore session with no cookies clears without calling nav`() = runTest {
        val harness = AuthHarness(
            session = storedSession(cookies = emptyList()),
            cookies = emptyList(),
        )

        harness.repository.restore()

        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertEquals(0, harness.api.navCalls)
        assertNull(harness.sessionStore.stored)
    }

    @Test
    fun `logout clears cookie session and auth state`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.repository.restore()
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)

        harness.repository.logout()

        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
        harness.repository.logout()
        assertEquals(AuthState.Guest, harness.repository.authState.value)
    }

    @Test
    fun `refreshCookieIfNeeded refreshes and updates profile`() = runTest {
        val harness = AuthHarness(session = storedSession(uname = "旧昵称"), cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.repository.restore()
        harness.api.cookieRefreshHandler = {
            AppResult.Success(
                CookieRefreshResult(
                    refreshed = true,
                    info = CookieRefreshInfo(refresh = true, refreshToken = "rt-new"),
                ),
            )
        }
        harness.api.navHandler = { AppResult.Success(sampleNav.copy(uname = "刷新后昵称")) }

        val result = harness.repository.refreshCookieIfNeeded()

        assertIs<AppResult.Success<Unit>>(result)
        assertEquals(
            AuthState.LoggedIn(1001L, "刷新后昵称", "https://i0.hdslb.com/face.png"),
            harness.repository.authState.value,
        )
        assertEquals("刷新后昵称", harness.sessionStore.stored?.uname)
        assertEquals("rt-new", harness.sessionStore.stored?.refreshToken)
        assertEquals(2, harness.api.navCalls)
    }

    @Test
    fun `refreshToken delegates to cookie refresh`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.repository.restore()
        harness.api.cookieRefreshHandler = {
            AppResult.Success(CookieRefreshResult(refreshed = false, info = CookieRefreshInfo()))
        }

        val result = harness.repository.refreshToken()

        assertIs<AppResult.Success<Unit>>(result)
        assertTrue(harness.sessionStore.stored != null)
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)
    }

    @Test
    fun `refreshCookieIfNeeded clears session when refresh or nav returns login required`() = runTest {
        val refreshRejected = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        refreshRejected.api.navHandler = { AppResult.Success(sampleNav) }
        refreshRejected.repository.restore()
        refreshRejected.api.cookieRefreshHandler = {
            AppResult.Failure(AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized))
        }

        val rejected = refreshRejected.repository.refreshCookieIfNeeded()

        assertIs<AppResult.Failure>(rejected)
        assertEquals(AuthState.Guest, refreshRejected.repository.authState.value)
        assertNull(refreshRejected.sessionStore.stored)
        assertTrue(refreshRejected.cookieStore.cookies.isEmpty())

        val navRejected = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        navRejected.api.navHandler = { AppResult.Success(sampleNav) }
        navRejected.repository.restore()
        navRejected.api.cookieRefreshHandler = {
            AppResult.Success(CookieRefreshResult(refreshed = false, info = CookieRefreshInfo()))
        }
        navRejected.api.navHandler = {
            AppResult.Failure(AppError.Api(-111, "csrf 校验失败", ApiErrorKind.Unauthorized))
        }

        val navResult = navRejected.repository.refreshCookieIfNeeded()

        assertIs<AppResult.Failure>(navResult)
        assertEquals(AuthState.Guest, navRejected.repository.authState.value)
        assertNull(navRejected.sessionStore.stored)
        assertTrue(navRejected.cookieStore.cookies.isEmpty())
    }

    @Test
    fun `refreshCookieIfNeeded keeps offline session on transient failure`() = runTest {
        val refreshFailed = AuthHarness(session = storedSession(uname = "离线"), cookies = listOf(sessionCookie()))
        refreshFailed.api.navHandler = { AppResult.Success(sampleNav) }
        refreshFailed.repository.restore()
        refreshFailed.api.cookieRefreshHandler = { AppResult.Failure(AppError.NetworkUnavailable) }

        val refreshResult = refreshFailed.repository.refreshCookieIfNeeded()

        assertIs<AppResult.Failure>(refreshResult)
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), refreshFailed.repository.authState.value)
        assertTrue(refreshFailed.sessionStore.stored != null)

        val navFailed = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        navFailed.api.navHandler = { AppResult.Success(sampleNav) }
        navFailed.repository.restore()
        navFailed.api.cookieRefreshHandler = {
            AppResult.Success(CookieRefreshResult(refreshed = true, info = CookieRefreshInfo()))
        }
        navFailed.api.navHandler = { AppResult.Failure(AppError.Timeout) }

        val navResult = navFailed.repository.refreshCookieIfNeeded()

        assertIs<AppResult.Failure>(navResult)
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), navFailed.repository.authState.value)
        assertTrue(navFailed.sessionStore.stored != null)
    }

    @Test
    fun `refreshCookieIfNeeded requires logged in state`() = runTest {
        val harness = AuthHarness(session = null, cookies = listOf(sessionCookie()))
        harness.api.cookieRefreshHandler = {
            error("cookieRefresh must not be called when logged out")
        }

        val result = harness.repository.refreshToken()

        assertEquals(AppResult.Failure(AppError.LoginRequired), result)
        assertEquals(AuthState.Unknown, harness.repository.authState.value)
    }

    @Test
    fun `handleAuthError clears only for account login required errors`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.repository.restore()

        val mediaError = AppError.Media(-101, MediaErrorKind.LoginRequired)
        val epoch = harness.repository.currentAuthEpoch()
        assertTrue(!harness.repository.handleAuthError(mediaError, epoch))
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)
        assertTrue(harness.cookieStore.cookies.isNotEmpty())

        assertTrue(!harness.repository.handleAuthError(AppError.NetworkUnavailable, epoch))
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)

        val handled = harness.repository.handleAuthError(
            AppError.Api(-111, "csrf 校验失败", ApiErrorKind.Unauthorized),
            epoch,
        )

        assertTrue(handled)
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `logout during restore nav prevents stale success from saving session or logging in`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        val gate = CompletableDeferred<Unit>()
        harness.api.navHandler = {
            gate.await()
            AppResult.Success(sampleNav)
        }
        harness.repository.restoreLocal()

        val restore = async { harness.repository.restore() }
        runCurrent()
        harness.repository.logout()
        gate.complete(Unit)
        restore.await()

        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `logout during restore transient failure does not roll back to cached logged in`() = runTest {
        val harness = AuthHarness(session = storedSession(uname = "离线"), cookies = listOf(sessionCookie()))
        val gate = CompletableDeferred<Unit>()
        harness.api.navHandler = {
            gate.await()
            AppResult.Failure(AppError.NetworkUnavailable)
        }
        harness.repository.restoreLocal()

        val restore = async { harness.repository.restore() }
        runCurrent()
        harness.repository.logout()
        gate.complete(Unit)
        restore.await()

        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `logout during cookieRefresh nav prevents stale save and logged in publish`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.repository.restore()
        assertEquals(AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"), harness.repository.authState.value)

        val gate = CompletableDeferred<Unit>()
        harness.api.cookieRefreshHandler = {
            AppResult.Success(CookieRefreshResult(refreshed = true, info = CookieRefreshInfo()))
        }
        harness.api.navHandler = {
            gate.await()
            AppResult.Success(sampleNav)
        }
        val savedBefore = harness.sessionStore.saveCount
        val refresh = async { harness.repository.refreshCookieIfNeeded() }
        runCurrent()
        harness.repository.logout()
        gate.complete(Unit)
        val result = refresh.await()

        assertIs<AppResult.Failure>(result)
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
        assertEquals(savedBefore, harness.sessionStore.saveCount)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `logout during cookieRefresh transient failure keeps guest instead of rolling back`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.repository.restore()

        val gate = CompletableDeferred<Unit>()
        harness.api.cookieRefreshHandler = {
            AppResult.Success(CookieRefreshResult(refreshed = true, info = CookieRefreshInfo()))
        }
        harness.api.navHandler = {
            gate.await()
            AppResult.Failure(AppError.Timeout)
        }
        val refresh = async { harness.repository.refreshCookieIfNeeded() }
        runCurrent()
        harness.repository.logout()
        gate.complete(Unit)
        val result = refresh.await()

        assertEquals(AppResult.Failure(AppError.Timeout), result)
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
        assertTrue(harness.cookieStore.cookies.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `logout during cookieRefresh request skips following nav`() = runTest {
        val harness = AuthHarness(session = storedSession(), cookies = listOf(sessionCookie()))
        harness.api.navHandler = { AppResult.Success(sampleNav) }
        harness.repository.restore()
        val navCallsAfterRestore = harness.api.navCalls

        val gate = CompletableDeferred<Unit>()
        harness.api.cookieRefreshHandler = {
            gate.await()
            AppResult.Success(CookieRefreshResult(refreshed = true, info = CookieRefreshInfo()))
        }
        val refresh = async { harness.repository.refreshCookieIfNeeded() }
        runCurrent()
        harness.repository.logout()
        gate.complete(Unit)
        val result = refresh.await()

        assertIs<AppResult.Failure>(result)
        assertEquals(navCallsAfterRestore, harness.api.navCalls)
        assertEquals(AuthState.Guest, harness.repository.authState.value)
        assertNull(harness.sessionStore.stored)
    }
}
