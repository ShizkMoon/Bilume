package app.bilume.core.auth

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.datastore.SessionData
import app.bilume.core.network.CookieRefreshInfo
import app.bilume.core.network.CookieRefreshResult
import app.bilume.core.network.LoginResult
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.QrGenerate
import app.bilume.core.network.QrPoll
import app.bilume.core.network.QrPollStatus
import app.bilume.core.network.StoredCookie
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class HoldableDispatcher(
    private val delegate: ExecutorCoroutineDispatcher,
) : CoroutineDispatcher() {
    private val lock = Any()
    private var holdNext = false
    private var held: Pair<CoroutineContext, Runnable>? = null
    val heldLatch = CountDownLatch(1)

    fun holdNextDispatch() {
        synchronized(lock) { holdNext = true }
    }

    fun releaseHeld() {
        val task = synchronized(lock) {
            held.also { held = null }
        } ?: error("没有挂起的派发任务")
        delegate.dispatch(task.first, task.second)
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        val shouldHold = synchronized(lock) {
            if (!holdNext) {
                false
            } else {
                holdNext = false
                true
            }
        }
        if (shouldHold) {
            synchronized(lock) { held = context to block }
            heldLatch.countDown()
        } else {
            delegate.dispatch(context, block)
        }
    }
}

class DefaultAuthLoginRecoveryTest {
    private fun cookie(name: String, value: String) = StoredCookie(
        name = name,
        value = value,
        domain = ProtocolConfig.COOKIE_DOMAIN,
        path = "/",
    )

    private val oldCookies = listOf(
        cookie("SESSDATA", "sess-b"),
        cookie("DedeUserID", "2002"),
        cookie("bili_jct", "csrf-b"),
        cookie("buvid3", "anon-buvid"),
        cookie("bili_ticket", "anon-ticket"),
    )

    private val oldSession = SessionData(
        mid = 2002L,
        uname = "B",
        avatarUrl = "https://i0.hdslb.com/2002.png",
        cookies = oldCookies,
    )

    private val navB = sampleNav.copy(
        mid = 2002L,
        uname = "B",
        face = "https://i0.hdslb.com/2002.png",
    )

    private suspend fun AuthHarness.restoreB() {
        api.navHandler = { AppResult.Success(navB) }
        repository.restore()
        assertEquals(AuthState.LoggedIn(2002L, "B", "https://i0.hdslb.com/2002.png"), repository.authState.value)
    }

    @Test
    fun `cancelled cookie clear restores session baseline once and allows retry`() = runBlocking {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "auth-recovery-io") }
        val io = executor.asCoroutineDispatcher()
        try {
            val store = FakeCookieStore(oldCookies)
            val harness = AuthHarness(
                session = oldSession,
                cookies = oldCookies,
                cookieStore = store,
                ioDispatcher = io,
            )
            harness.restoreB()
            val beforeEpoch = harness.repository.currentAuthEpoch()

            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            store.writeHook = { written ->
                if (written.isEmpty()) {
                    entered.countDown()
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw IllegalStateException("clear latch timed out")
                    }
                }
            }

            val login = async(Dispatchers.Default) {
                harness.repository.loginBySms(
                    cid = "86",
                    tel = "13800000000",
                    code = "123456",
                    captchaKey = "captcha-key",
                )
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS), "empty cookie clear did not start")
            login.cancel()
            release.countDown()
            assertFailsWith<CancellationException> { login.await() }

            assertEquals(AuthState.LoggedIn(2002L, "B", "https://i0.hdslb.com/2002.png"), harness.repository.authState.value)
            assertEquals(oldSession, harness.sessionStore.stored)
            assertEquals(oldCookies, store.cookies)
            assertEquals("sess-b", harness.cookieJar.cookieValue("SESSDATA"))
            assertEquals("anon-buvid", harness.cookieJar.cookieValue("buvid3"))
            assertEquals("anon-ticket", harness.cookieJar.cookieValue("bili_ticket"))
            assertEquals(1, store.attemptedWrites.count { it.isEmpty() }, "失败尝试只清理一次")
            assertEquals(oldCookies, store.writtenSnapshots.last(), "恢复快照应写回完整 Cookie")
            assertEquals(2, store.writeThreads.size)
            assertTrue(store.writeThreads.all { it.startsWith("auth-recovery-io") }, "Cookie 清理线程: ${store.writeThreads}")
            assertTrue(harness.repository.currentAuthEpoch() != beforeEpoch)

            store.writeHook = null
            val newCookies = listOf(cookie("SESSDATA", "sess-c"), cookie("DedeUserID", "3003"))
            harness.api.smsLoginHandler = {
                harness.cookieStore.writeAll(newCookies)
                AppResult.Success(LoginResult(status = 0, refreshToken = "c-refresh"))
            }
            harness.api.navHandler = {
                AppResult.Success(sampleNav.copy(mid = 3003L, uname = "C", face = "https://i0.hdslb.com/3003.png"))
            }
            val retried = harness.repository.loginBySms(
                cid = "86",
                tel = "13800000000",
                code = "123456",
                captchaKey = "captcha-key",
            )

            assertIs<AuthResult.Success<AuthSession>>(retried)
            assertEquals(AuthState.LoggedIn(3003L, "C", "https://i0.hdslb.com/3003.png"), harness.repository.authState.value)
            assertEquals(3003L, harness.sessionStore.stored?.mid)
            assertEquals(newCookies, store.cookies)
            assertEquals(emptyList(), store.attemptedWrites[2], "重试应再次清理 Cookie")
            assertEquals(2, store.attemptedWrites.count { it.isEmpty() })
        } finally {
            io.close()
        }
    }

    @Test
    fun `throwing cookie clear restores session baseline and keeps retry usable`() = runTest {
        val store = FakeCookieStore(oldCookies)
        val harness = AuthHarness(session = oldSession, cookies = oldCookies, cookieStore = store)
        harness.restoreB()
        val beforeEpoch = harness.repository.currentAuthEpoch()
        store.writeHook = { written ->
            if (written.isEmpty()) throw IllegalStateException("disk full")
        }

        assertFailsWith<IllegalStateException> {
            harness.repository.loginBySms(
                cid = "86",
                tel = "13800000000",
                code = "123456",
                captchaKey = "captcha-key",
            )
        }

        assertEquals(AuthState.LoggedIn(2002L, "B", "https://i0.hdslb.com/2002.png"), harness.repository.authState.value)
        assertEquals(oldSession, harness.sessionStore.stored)
        assertEquals(oldCookies, store.cookies)
        assertEquals("anon-buvid", harness.cookieJar.cookieValue("buvid3"))
        assertEquals(2, store.writeCount)
        assertEquals(listOf(emptyList(), oldCookies), store.attemptedWrites)
        assertTrue(harness.repository.currentAuthEpoch() != beforeEpoch)

        store.writeHook = null
        val newCookies = listOf(cookie("SESSDATA", "sess-c"), cookie("DedeUserID", "3003"))
        harness.api.smsLoginHandler = {
            harness.cookieStore.writeAll(newCookies)
            AppResult.Success(LoginResult(status = 0))
        }
        harness.api.navHandler = {
            AppResult.Success(sampleNav.copy(mid = 3003L, uname = "C", face = "https://i0.hdslb.com/3003.png"))
        }
        val retried = harness.repository.loginBySms(
            cid = "86",
            tel = "13800000000",
            code = "123456",
            captchaKey = "captcha-key",
        )

        assertIs<AuthResult.Success<AuthSession>>(retried)
        assertEquals(3003L, harness.sessionStore.stored?.mid)
        assertEquals(newCookies, store.cookies)
    }

    @Test
    fun `abortQrLogin restores qr baseline once and retry clears again`() = runTest {
        val store = FakeCookieStore(oldCookies)
        val harness = AuthHarness(session = oldSession, cookies = oldCookies, cookieStore = store)
        harness.restoreB()
        harness.api.qrGenerateResult = AppResult.Success(QrGenerate("https://qr/1", "key-abort"))

        val ticket = assertIs<AppResult.Success<QrLoginTicket>>(harness.repository.requestQrLogin()).value
        val transactionEpoch = harness.repository.currentAuthEpoch()
        assertTrue(store.cookies.isEmpty(), "扫码事务开始应先清空旧 Cookie")

        harness.api.qrPollHandler = {
            harness.cookieStore.writeAll(listOf(cookie("buvid3", "anon-qr")))
            AppResult.Success(QrPoll(QrPollStatus.NotScanned, 86101))
        }
        assertEquals(QrLoginState.Waiting, harness.repository.pollQrLogin(ticket.key))
        assertEquals(transactionEpoch, harness.repository.currentAuthEpoch(), "轮询复用同一扫码事务 epoch")
        assertEquals(listOf("buvid3"), store.cookies.map { it.name })

        val writesBeforeWrongAbort = store.writeCount
        harness.repository.abortQrLogin("other-key", QrLoginMode.Web)
        harness.repository.abortQrLogin(ticket.key, QrLoginMode.Tv)
        assertEquals(writesBeforeWrongAbort, store.writeCount, "key 或 mode 不匹配不得恢复事务")
        assertEquals(transactionEpoch, harness.repository.currentAuthEpoch())

        harness.repository.abortQrLogin(ticket.key, QrLoginMode.Web)

        assertEquals(AuthState.LoggedIn(2002L, "B", "https://i0.hdslb.com/2002.png"), harness.repository.authState.value)
        assertEquals(oldSession, harness.sessionStore.stored)
        assertEquals(oldCookies, store.cookies)
        assertTrue(harness.repository.currentAuthEpoch() != transactionEpoch)

        val writesAfterAbort = store.writeCount
        val epochAfterAbort = harness.repository.currentAuthEpoch()
        harness.repository.abortQrLogin(ticket.key, QrLoginMode.Web)
        assertEquals(writesAfterAbort, store.writeCount, "重复 abort 必须幂等")
        assertEquals(epochAfterAbort, harness.repository.currentAuthEpoch())
        assertEquals(oldCookies, store.cookies)

        harness.api.qrGenerateResult = AppResult.Success(QrGenerate("https://qr/2", "key-retry"))
        val retry = assertIs<AppResult.Success<QrLoginTicket>>(harness.repository.requestQrLogin()).value
        assertEquals("key-retry", retry.key)
        assertTrue(store.cookies.isEmpty(), "重试扫码应再次清理旧 Cookie")
        assertEquals(emptyList(), store.attemptedWrites.last())
        assertEquals(2, store.attemptedWrites.count { it.isEmpty() })
    }

    @Test
    fun `aborted restore does not clear baseline owned by overlapping attempt`() = runBlocking {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "auth-owner-io") }
        val delegate = executor.asCoroutineDispatcher()
        val io = HoldableDispatcher(delegate)
        try {
            val store = FakeCookieStore(oldCookies)
            val harness = AuthHarness(
                session = oldSession,
                cookies = oldCookies,
                cookieStore = store,
                ioDispatcher = io,
            )
            harness.restoreB()

            val bInApi = CountDownLatch(1)
            val bRelease = CompletableDeferred<Unit>()
            harness.api.smsLoginHandler = { call ->
                if (call.tel == "13800000002") {
                    bInApi.countDown()
                    bRelease.await()
                }
                AppResult.Failure(AppError.Api(-105, "验证码错误", ApiErrorKind.Unknown))
            }

            harness.api.qrGenerateResult = AppResult.Success(QrGenerate("https://qr/owner", "key-owner"))
            val ticket = assertIs<AppResult.Success<QrLoginTicket>>(harness.repository.requestQrLogin()).value
            assertEquals(emptyList(), store.cookies)

            io.holdNextDispatch()
            val abortA = async(Dispatchers.Default) {
                harness.repository.abortQrLogin(ticket.key, QrLoginMode.Web)
            }
            assertTrue(io.heldLatch.await(5, TimeUnit.SECONDS), "A 的恢复写回应挂起在 ioDispatcher")

            val loginB = async(Dispatchers.Default) {
                harness.repository.loginBySms(
                    cid = "86",
                    tel = "13800000002",
                    code = "123456",
                    captchaKey = "captcha-key",
                )
            }
            assertTrue(bInApi.await(5, TimeUnit.SECONDS), "B 应已打开事务并进入登录请求")
            val epochB = harness.repository.currentAuthEpoch()

            io.releaseHeld()
            abortA.await()

            val authError = AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized)
            assertFalse(harness.repository.handleAuthError(authError, epochB), "B 事务期间鉴权失败不得清掉已有会话")
            assertEquals(AuthState.LoggedIn(2002L, "B", "https://i0.hdslb.com/2002.png"), harness.repository.authState.value)
            assertEquals(oldSession, harness.sessionStore.stored)
            assertEquals(emptyList(), store.cookies, "A 的过期恢复不得覆盖 B 已清空的 Cookie")

            val loginC = async(Dispatchers.Default) {
                harness.repository.loginBySms(
                    cid = "86",
                    tel = "13800000003",
                    code = "654321",
                    captchaKey = "captcha-key",
                )
            }
            assertIs<AuthResult.Failure>(loginC.await())
            assertEquals(oldCookies, store.cookies, "C 失败恢复应写回原旧会话 Cookie，而不是空列表")
            assertEquals(AuthState.LoggedIn(2002L, "B", "https://i0.hdslb.com/2002.png"), harness.repository.authState.value)
            assertEquals(oldSession, harness.sessionStore.stored)

            bRelease.complete(Unit)
            assertIs<AuthResult.Failure>(loginB.await())
            assertEquals(oldCookies, store.cookies)
            assertEquals(AuthState.LoggedIn(2002L, "B", "https://i0.hdslb.com/2002.png"), harness.repository.authState.value)
            assertEquals(oldSession, harness.sessionStore.stored)
        } finally {
            delegate.close()
        }
    }

    @Test
    fun `login baseline read retries after concurrent refresh commit`() = runBlocking {
        val store = FakeCookieStore(oldCookies)
        val harness = AuthHarness(session = oldSession, cookies = oldCookies, cookieStore = store)
        harness.restoreB()
        val beforeEpoch = harness.repository.currentAuthEpoch()

        val newCookies = listOf(
            cookie("SESSDATA", "sess-refreshed"),
            cookie("DedeUserID", "2002"),
            cookie("bili_jct", "csrf-refreshed"),
        )
        val readEntered = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val oneShot = AtomicBoolean(true)
        store.readHook = { snapshot ->
            if (snapshot == oldCookies && oneShot.compareAndSet(true, false)) {
                readEntered.countDown()
                if (!releaseRead.await(5, TimeUnit.SECONDS)) {
                    throw IllegalStateException("baseline read latch timed out")
                }
            }
        }

        harness.api.cookieRefreshHandler = {
            harness.cookieStore.writeAll(newCookies)
            AppResult.Success(
                CookieRefreshResult(
                    refreshed = true,
                    info = CookieRefreshInfo(refresh = true, refreshToken = "b-refresh-new"),
                ),
            )
        }
        val navB = sampleNav.copy(
            mid = 2002L,
            uname = "B",
            face = "https://i0.hdslb.com/2002.png",
        )
        harness.api.navHandler = { AppResult.Success(navB) }

        val login = async(Dispatchers.Default) {
            harness.repository.loginBySms(
                cid = "86",
                tel = "13800000000",
                code = "123456",
                captchaKey = "captcha-key",
            )
        }
        try {
            assertTrue(readEntered.await(5, TimeUnit.SECONDS), "登录事务应停在基线读取")
            val refresh = async(Dispatchers.Default) { harness.repository.refreshCookieIfNeeded() }
            assertIs<AppResult.Success<Unit>>(refresh.await())
            val committed = assertIs<SessionData>(harness.sessionStore.stored)
            assertEquals(newCookies, committed.cookies)
            assertEquals("b-refresh-new", committed.refreshToken)

            harness.api.smsLoginHandler = {
                harness.cookieStore.writeAll(
                    listOf(
                        cookie("SESSDATA", "sess-stale"),
                        cookie("bili_jct", "csrf-stale"),
                    ),
                )
                AppResult.Failure(AppError.Api(-105, "验证码错误", ApiErrorKind.Unknown))
            }
        } finally {
            releaseRead.countDown()
        }

        val result = login.await()
        assertIs<AuthResult.Failure>(result)
        assertEquals(
            newCookies,
            store.cookies,
            "失败恢复应回到并发提交后的 Cookie，而不是读取窗口里的旧快照",
        )
        assertEquals("sess-refreshed", harness.cookieJar.cookieValue("SESSDATA"))
        val stored = assertIs<SessionData>(harness.sessionStore.stored)
        assertEquals(2002L, stored.mid)
        assertEquals(newCookies, stored.cookies)
        assertTrue(harness.repository.currentAuthEpoch() != beforeEpoch)
    }

    @Test
    fun `logout clears cookie store on io dispatcher`() = runBlocking {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "auth-logout-io") }
        val io = executor.asCoroutineDispatcher()
        try {
            val store = FakeCookieStore(oldCookies)
            val harness = AuthHarness(
                session = oldSession,
                cookies = oldCookies,
                cookieStore = store,
                ioDispatcher = io,
            )
            harness.restoreB()
            val beforeEpoch = harness.repository.currentAuthEpoch()

            harness.repository.logout()

            assertEquals(AuthState.Guest, harness.repository.authState.value)
            assertNull(harness.sessionStore.stored)
            assertTrue(store.cookies.isEmpty())
            assertTrue(store.writeThreads.isNotEmpty())
            assertTrue(store.writeThreads.all { it.startsWith("auth-logout-io") }, "Cookie 清理线程: ${store.writeThreads}")
            assertTrue(harness.repository.currentAuthEpoch() != beforeEpoch)
        } finally {
            io.close()
        }
    }
}
