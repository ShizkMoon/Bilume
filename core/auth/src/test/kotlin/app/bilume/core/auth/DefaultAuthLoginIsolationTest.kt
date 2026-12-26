package app.bilume.core.auth

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.datastore.SessionData
import app.bilume.core.network.CookieRefreshInfo
import app.bilume.core.network.CookieRefreshResult
import app.bilume.core.network.LoginResult
import app.bilume.core.network.NavState
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.StoredCookie
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultAuthLoginIsolationTest {
    private fun cookie(name: String, value: String) = StoredCookie(
        name = name,
        value = value,
        domain = ProtocolConfig.COOKIE_DOMAIN,
        path = "/",
    )

    private fun session(
        mid: Long,
        uname: String,
        cookies: List<StoredCookie>,
        accessKey: String? = null,
        refreshToken: String? = null,
    ) = SessionData(
        mid = mid,
        uname = uname,
        avatarUrl = "https://i0.hdslb.com/$mid.png",
        accessKey = accessKey,
        refreshToken = refreshToken,
        cookies = cookies,
    )

    private fun nav(mid: Long, uname: String) = NavState(
        isLogin = true,
        mid = mid,
        uname = uname,
        face = "https://i0.hdslb.com/$mid.png",
    )

    private val oldCookies = listOf(
        cookie("SESSDATA", "sess-old"),
        cookie("DedeUserID", "1001"),
        cookie("bili_jct", "csrf-old"),
        cookie("buvid3", "buvid-old"),
        cookie("bili_ticket", "ticket-old"),
    )

    @Test
    fun `new login keeps only new cookies and drops residual old cookies`() = runTest {
        val harness = AuthHarness(
            session = session(1001L, "A", oldCookies, accessKey = "a-access", refreshToken = "a-refresh"),
            cookies = oldCookies,
        )
        harness.api.navHandler = { AppResult.Success(nav(1001L, "A")) }
        harness.repository.restore()
        assertIs<AuthState.LoggedIn>(harness.repository.authState.value)

        val newCookies = listOf(
            cookie("SESSDATA", "sess-new"),
            cookie("DedeUserID", "3003"),
            cookie("bili_jct", "csrf-new"),
            cookie("buvid4", "buvid-new"),
        )
        harness.api.smsLoginHandler = {
            harness.cookieStore.writeAll(newCookies)
            AppResult.Success(
                LoginResult(
                    status = 0,
                    accessToken = "new-access",
                    refreshToken = "new-refresh",
                ),
            )
        }
        harness.api.navHandler = { AppResult.Success(nav(3003L, "新用户")) }

        val result = harness.repository.loginBySms(
            cid = "86",
            tel = "13800000000",
            code = "123456",
            captchaKey = "captcha-key",
        )

        val loggedIn = assertIs<AuthResult.Success<AuthSession>>(result).value
        assertEquals(3003L, loggedIn.mid)
        val stored = assertIs<SessionData>(harness.sessionStore.stored)
        assertEquals(3003L, stored.mid)
        assertEquals("new-access", stored.accessKey)
        assertEquals("new-refresh", stored.refreshToken)
        assertEquals(newCookies.map { it.name to it.value }, stored.cookies.map { it.name to it.value })
        assertEquals(newCookies.map { it.name to it.value }, harness.cookieStore.cookies.map { it.name to it.value })
        assertEquals("sess-new", harness.cookieJar.cookieValue("SESSDATA"))
        assertNull(harness.cookieJar.cookieValue("bili_ticket"))
        assertTrue(harness.cookieStore.cookies.none { it.value == "sess-old" || it.value == "csrf-old" || it.value == "ticket-old" })
    }

    @Test
    fun `new login does not inherit tokens from a different mid when response has no token`() = runTest {
        val harness = AuthHarness(
            session = session(1001L, "A", oldCookies, accessKey = "a-access", refreshToken = "a-refresh"),
            cookies = oldCookies,
        )
        harness.api.navHandler = { AppResult.Success(nav(1001L, "A")) }
        harness.repository.restore()

        val newCookies = listOf(
            cookie("SESSDATA", "sess-b"),
            cookie("DedeUserID", "2002"),
            cookie("bili_jct", "csrf-b"),
        )
        harness.api.smsLoginHandler = {
            harness.cookieStore.writeAll(newCookies)
            AppResult.Success(LoginResult(status = 0))
        }
        harness.api.navHandler = { AppResult.Success(nav(2002L, "B")) }

        val result = harness.repository.loginBySms(
            cid = "86",
            tel = "13800000001",
            code = "654321",
            captchaKey = "captcha-key",
        )

        assertIs<AuthResult.Success<AuthSession>>(result)
        val stored = assertIs<SessionData>(harness.sessionStore.stored)
        assertEquals(2002L, stored.mid)
        assertNull(stored.accessKey)
        assertNull(stored.refreshToken)
        assertEquals(newCookies.map { it.name to it.value }, stored.cookies.map { it.name to it.value })
    }

    @Test
    fun `failed login cookies are rolled back and existing session stays intact`() = runTest {
        val oldSession = session(
            2002L,
            "B",
            oldCookies,
            accessKey = "b-access",
            refreshToken = "b-refresh",
        )
        val harness = AuthHarness(session = oldSession, cookies = oldCookies)
        harness.api.navHandler = { AppResult.Success(nav(2002L, "B")) }
        harness.repository.restore()
        val beforeEpoch = harness.repository.currentAuthEpoch()
        val beforeState = harness.repository.authState.value

        harness.api.smsLoginHandler = {
            harness.cookieStore.writeAll(
                listOf(
                    cookie("SESSDATA", "sess-failed"),
                    cookie("DedeUserID", "9999"),
                    cookie("bili_jct", "csrf-failed"),
                    cookie("injected", "bad"),
                ),
            )
            AppResult.Failure(AppError.Api(-105, "验证码错误", ApiErrorKind.Unknown))
        }

        val result = harness.repository.loginBySms(
            cid = "86",
            tel = "13800000002",
            code = "000000",
            captchaKey = "captcha-key",
        )

        assertIs<AuthResult.Failure>(result)
        assertEquals(beforeState, harness.repository.authState.value)
        assertEquals(beforeState, AuthState.LoggedIn(mid = 2002L, uname = "B", avatarUrl = "https://i0.hdslb.com/2002.png"))
        assertEquals(oldSession, harness.sessionStore.stored)
        assertEquals(oldCookies.map { it.name to it.value }, harness.cookieStore.cookies.map { it.name to it.value })
        assertEquals("sess-old", harness.cookieJar.cookieValue("SESSDATA"))
        assertEquals("1001", harness.cookieJar.cookieValue("DedeUserID"))
        assertEquals("csrf-old", harness.cookieJar.cookieValue("bili_jct"))
        assertNull(harness.cookieJar.cookieValue("injected"))
        assertTrue(harness.repository.currentAuthEpoch() != beforeEpoch)
    }

    @Test
    fun `new login during refreshing old session does not reuse old cookies or tokens`() = runTest {
        val harness = AuthHarness(
            session = session(1001L, "A", oldCookies, accessKey = "a-access", refreshToken = "a-refresh"),
            cookies = oldCookies,
        )
        harness.api.navHandler = { AppResult.Success(nav(1001L, "A")) }
        harness.repository.restore()

        val refreshStarted = CompletableDeferred<Unit>()
        val releaseRefresh = CompletableDeferred<Unit>()
        harness.api.cookieRefreshHandler = {
            refreshStarted.complete(Unit)
            releaseRefresh.await()
            AppResult.Success(
                CookieRefreshResult(
                    refreshed = true,
                    info = CookieRefreshInfo(refresh = true, refreshToken = "a-refresh-new"),
                ),
            )
        }
        val refreshJob = async { harness.repository.refreshCookieIfNeeded() }
        refreshStarted.await()
        assertIs<AuthState.Refreshing>(harness.repository.authState.value)

        val newCookies = listOf(
            cookie("SESSDATA", "sess-b"),
            cookie("DedeUserID", "2002"),
            cookie("bili_jct", "csrf-b"),
        )
        harness.api.smsLoginHandler = {
            harness.cookieStore.writeAll(newCookies)
            AppResult.Success(LoginResult(status = 0))
        }
        harness.api.navHandler = { AppResult.Success(nav(2002L, "B")) }

        val login = harness.repository.loginBySms(
            cid = "86",
            tel = "13800000003",
            code = "111111",
            captchaKey = "captcha-key",
        )
        assertIs<AuthResult.Success<AuthSession>>(login)

        releaseRefresh.complete(Unit)
        val refreshResult = refreshJob.await()
        assertIs<AppResult.Failure>(refreshResult)

        val state = assertIs<AuthState.LoggedIn>(harness.repository.authState.value)
        assertEquals(2002L, state.mid)
        val stored = assertIs<SessionData>(harness.sessionStore.stored)
        assertEquals(2002L, stored.mid)
        assertNull(stored.accessKey)
        assertNull(stored.refreshToken)
        assertEquals(newCookies.map { it.name to it.value }, stored.cookies.map { it.name to it.value })
        assertEquals(newCookies.map { it.name to it.value }, harness.cookieStore.cookies.map { it.name to it.value })
    }

    @Test
    fun `failed login auth callback does not log out existing session or corrupt cookies`() = runTest {
        val oldSession = session(
            2002L,
            "B",
            oldCookies,
            accessKey = "b-access",
            refreshToken = "b-refresh",
        )
        val harness = AuthHarness(session = oldSession, cookies = oldCookies)
        harness.api.navHandler = { AppResult.Success(nav(2002L, "B")) }
        harness.repository.restore()
        val beforeEpoch = harness.repository.currentAuthEpoch()
        val authError = AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized)

        harness.api.smsLoginHandler = {
            harness.cookieStore.writeAll(
                listOf(
                    cookie("SESSDATA", "sess-failed"),
                    cookie("DedeUserID", "9999"),
                ),
            )
            assertTrue(
                !harness.repository.handleAuthError(authError, harness.repository.currentAuthEpoch()),
                "登录事务期间的 -101 不得清掉旧会话",
            )
            assertIs<AuthState.LoggedIn>(harness.repository.authState.value)
            AppResult.Failure(authError)
        }

        val result = harness.repository.loginBySms(
            cid = "86",
            tel = "13800000004",
            code = "000000",
            captchaKey = "captcha-key",
        )

        assertIs<AuthResult.Failure>(result)
        assertEquals(
            AuthState.LoggedIn(mid = 2002L, uname = "B", avatarUrl = "https://i0.hdslb.com/2002.png"),
            harness.repository.authState.value,
        )
        assertEquals(oldSession, harness.sessionStore.stored)
        assertEquals(oldCookies.map { it.name to it.value }, harness.cookieStore.cookies.map { it.name to it.value })
        assertEquals("sess-old", harness.cookieJar.cookieValue("SESSDATA"))
        assertTrue(harness.repository.currentAuthEpoch() != beforeEpoch)
    }
}
