package app.bilume.core.auth

import app.bilume.core.datastore.SessionData
import app.bilume.core.datastore.SessionManager
import app.bilume.core.datastore.SessionStore
import app.bilume.core.network.AuthCookieGuard
import app.bilume.core.network.BiliCookieJar
import app.bilume.core.network.CaptchaInfo
import app.bilume.core.network.CookieStore
import app.bilume.core.network.StoredCookie
import app.bilume.core.network.ProtocolConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal class FakeSessionStore(
    var stored: SessionData? = null,
) : SessionStore {
    var clearCount: Int = 0
        private set
    var saveCount: Int = 0
        private set

    override fun load(): SessionData? = stored

    override fun save(session: SessionData) {
        saveCount++
        stored = session
    }

    override fun clear() {
        clearCount++
        stored = null
    }
}

internal class FakeCookieStore(
    initial: List<StoredCookie> = emptyList(),
) : CookieStore {
    var cookies: List<StoredCookie> = initial.toList()
        private set
    var writeCount: Int = 0
        private set
    val readThreads: MutableList<String> = mutableListOf()
    val writeThreads: MutableList<String> = mutableListOf()
    val attemptedWrites: MutableList<List<StoredCookie>> = mutableListOf()
    val writtenSnapshots: MutableList<List<StoredCookie>> = mutableListOf()
    var writeHook: ((List<StoredCookie>) -> Unit)? = null
    var readHook: ((List<StoredCookie>) -> Unit)? = null

    override fun readAll(): List<StoredCookie> {
        val snapshot = cookies
        synchronized(readThreads) { readThreads += Thread.currentThread().name }
        readHook?.invoke(snapshot)
        return snapshot
    }

    override fun writeAll(cookies: List<StoredCookie>) {
        writeCount++
        synchronized(writeThreads) { writeThreads += Thread.currentThread().name }
        synchronized(attemptedWrites) { attemptedWrites += cookies.toList() }
        writeHook?.invoke(cookies)
        synchronized(writtenSnapshots) { writtenSnapshots += cookies.toList() }
        this.cookies = cookies.toList()
    }
}

internal class FakeGeetestSolver(
    var result: GeetestSolveResult = GeetestSolveResult.Unsupported(),
) : GeetestSolver {
    var calls: Int = 0
        private set
    var lastCaptcha: CaptchaInfo? = null
        private set

    override suspend fun solve(captcha: CaptchaInfo): GeetestSolveResult {
        calls++
        lastCaptcha = captcha
        return result
    }
}

internal fun sessionCookie(
    name: String = "SESSDATA",
    value: String = "fixture-sessdata",
): StoredCookie = StoredCookie(
    name = name,
    value = value,
    domain = ProtocolConfig.COOKIE_DOMAIN,
    path = "/",
)

internal fun storedSession(
    mid: Long = 1001L,
    uname: String = "缓存用户",
    avatarUrl: String = "https://i0.hdslb.com/avatar.png",
    cookies: List<StoredCookie> = listOf(sessionCookie()),
): SessionData = SessionData(
    mid = mid,
    uname = uname,
    avatarUrl = avatarUrl,
    cookies = cookies,
)

internal class AuthHarness(
    session: SessionData? = null,
    cookies: List<StoredCookie> = listOf(sessionCookie()),
    solverResult: GeetestSolveResult = GeetestSolveResult.Unsupported(),
    val cookieStore: FakeCookieStore = FakeCookieStore(cookies),
    ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
) {
    val api = FakeBiliApi()
    val sessionStore = FakeSessionStore(session)
    val cookieGuard = AuthCookieGuard()
    val cookieJar = BiliCookieJar(cookieStore, authGuard = cookieGuard)
    val sessionManager = SessionManager(sessionStore, cookieStore)
    val solver = FakeGeetestSolver(solverResult)
    val repository = DefaultAuthRepository(
        api = api,
        sessionManager = sessionManager,
        cookieStore = cookieStore,
        geetestSolver = solver,
        cookieGuard = cookieGuard,
        ioDispatcher = ioDispatcher,
    )
}

internal val sampleCaptcha = CaptchaInfo(
    type = "geetest",
    token = "captcha-token-fixture",
    geetest = app.bilume.core.network.GeetestCaptcha(gt = "gt-fixture", challenge = "challenge-fixture"),
)

internal val sampleGeetest = app.bilume.core.network.GeetestResult(
    token = "captcha-token-fixture",
    challenge = "challenge-fixture",
    validate = "validate-fixture",
)

internal val sampleNav = app.bilume.core.network.NavState(
    isLogin = true,
    mid = 1001L,
    uname = "测试用户",
    face = "https://i0.hdslb.com/face.png",
)

internal fun <T> app.bilume.core.common.AppResult<T>.requireValue(): T = when (this) {
    is app.bilume.core.common.AppResult.Success -> value
    is app.bilume.core.common.AppResult.Failure -> error("expected AppResult.Success, was $error")
}

internal fun <T> app.bilume.core.common.AppResult<T>.requireError(): app.bilume.core.common.AppError = when (this) {
    is app.bilume.core.common.AppResult.Failure -> error
    is app.bilume.core.common.AppResult.Success -> error("expected AppResult.Failure, was $value")
}
