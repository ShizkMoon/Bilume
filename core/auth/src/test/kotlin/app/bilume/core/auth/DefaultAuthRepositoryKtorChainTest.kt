package app.bilume.core.auth

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.datastore.SessionData
import app.bilume.core.datastore.SessionManager
import app.bilume.core.network.ApiClient
import app.bilume.core.network.ApiClientFactory
import app.bilume.core.network.AuthCookieGuard
import app.bilume.core.network.BiliCookieJar
import app.bilume.core.network.KtorBiliApi
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.RetryPolicy
import app.bilume.core.network.StoredCookie
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DefaultAuthRepositoryKtorChainTest {
    private fun cookie(name: String, value: String) = StoredCookie(
        name = name,
        value = value,
        domain = ProtocolConfig.COOKIE_DOMAIN,
        path = "/",
    )

    @Test
    fun `stale minus 101 from old request after new login keeps new session and cookies`() = runTest {
        val oldCookies = listOf(
            cookie("SESSDATA", "sess-a"),
            cookie("DedeUserID", "1001"),
            cookie("bili_jct", "csrf-a"),
        )
        val oldSession = sessionData(mid = 1001L, uname = "A", cookies = oldCookies)
        val sessionStore = FakeSessionStore(oldSession)
        val cookieStore = FakeCookieStore(oldCookies)
        val cookieGuard = AuthCookieGuard()
        val cookieJar = BiliCookieJar(cookieStore, authGuard = cookieGuard)
        val sessionManager = SessionManager(sessionStore, cookieStore)

        val oldStarted = CompletableDeferred<Unit>()
        val releaseOld = CompletableDeferred<Unit>()
        val callbacks = CopyOnWriteArrayList<Pair<AppError, Long>>()
        var navCount = 0
        val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                ProtocolConfig.Paths.NAV -> {
                    navCount++
                    val body = if (navCount == 1) {
                        """{"code":0,"message":"0","data":{"isLogin":true,"mid":1001,"uname":"A","face":"https://i0.hdslb.com/a.png"}}"""
                    } else {
                        """{"code":0,"message":"0","data":{"isLogin":true,"mid":2002,"uname":"B","face":"https://i0.hdslb.com/b.png"}}"""
                    }
                    respond(body, HttpStatusCode.OK, jsonHeaders)
                }

                ProtocolConfig.Paths.POPULAR -> {
                    oldStarted.complete(Unit)
                    releaseOld.await()
                    respond("""{"code":-101,"message":"账号未登录"}""", HttpStatusCode.OK, jsonHeaders)
                }

                ProtocolConfig.Paths.EXCHANGE_COOKIE ->
                    respond("""{"code":-400,"message":"exchange failed"}""", HttpStatusCode.OK, jsonHeaders)

                ProtocolConfig.Paths.APP_ACCESS_TOKEN -> respond(
                    """
                    {"code":0,"message":"0","data":{
                      "status":0,
                      "refresh_token":"b-refresh",
                      "timestamp":1700000000,
                      "token_info":{"access_token":"b-access","refresh_token":"b-refresh"},
                      "cookie_info":{"cookies":[
                        {"name":"SESSDATA","value":"sess-b","domain":"bilibili.com","path":"/"},
                        {"name":"DedeUserID","value":"2002","domain":"bilibili.com","path":"/"},
                        {"name":"bili_jct","value":"csrf-b","domain":"bilibili.com","path":"/"}
                      ]}
                    }}
                    """.trimIndent(),
                    HttpStatusCode.OK,
                    jsonHeaders,
                )

                else -> error("unexpected path: ${request.url.encodedPath}")
            }
        }
        val apiClient = ApiClient(
            httpClient = ApiClientFactory.createHttpClient(cookieJar = cookieJar, engine = engine),
            retryPolicy = RetryPolicy(),
            sleeper = {},
            jitter = { 0L },
        )
        try {
            lateinit var created: DefaultAuthRepository
            val api = KtorBiliApi(
                apiClient = apiClient,
                cookieJar = cookieJar,
                dispatcherProvider = DefaultDispatcherProvider(),
                clockSeconds = { 1_700_000_000L },
                clockMillis = { 1_700_000_000_000L },
                onAuthRequired = { error, epoch ->
                    callbacks += error to epoch
                    runBlocking { created.handleAuthError(error, epoch) }
                },
            )
            created = DefaultAuthRepository(
                api = api,
                sessionManager = sessionManager,
                cookieStore = cookieStore,
                cookieGuard = cookieGuard,
            )
            created.restore()
            assertIs<AuthState.LoggedIn>(created.authState.value)

            val oldRequest = async { api.popular(1) }
            oldStarted.await()

            val login = created.exchangeRiskCookie("risk-code")
            assertIs<AuthResult.Success<AuthSession>>(login)
            assertEquals(2002L, login.value.mid)

            releaseOld.complete(Unit)
            val oldResult = oldRequest.await()
            val oldError = assertIs<AppResult.Failure>(oldResult).error
            assertIs<AppError.Api>(oldError)
            assertEquals(-101, oldError.code)

            val loggedIn = assertIs<AuthState.LoggedIn>(created.authState.value)
            assertEquals(2002L, loggedIn.mid)
            assertEquals("B", loggedIn.uname)
            assertTrue(callbacks.isEmpty(), "过期 epoch 的 -101 不应触发鉴权回调: $callbacks")

            val stored = assertIs<SessionData>(sessionStore.stored)
            assertEquals(2002L, stored.mid)
            assertEquals("b-access", stored.accessKey)
            assertEquals("b-refresh", stored.refreshToken)
            assertEquals(
                mapOf("SESSDATA" to "sess-b", "DedeUserID" to "2002", "bili_jct" to "csrf-b"),
                stored.cookies.associate { it.name to it.value },
            )
            assertEquals(stored.cookies.associate { it.name to it.value }, cookieStore.cookies.associate { it.name to it.value })
            assertEquals("sess-b", cookieJar.cookieValue("SESSDATA"))
            assertEquals("2002", cookieJar.cookieValue("DedeUserID"))
            assertEquals("csrf-b", cookieJar.cookieValue("bili_jct"))
            assertTrue(cookieStore.cookies.none { it.value == "sess-a" || it.value == "csrf-a" })
        } finally {
            apiClient.close()
        }
    }

    private fun sessionData(
        mid: Long,
        uname: String,
        cookies: List<StoredCookie>,
    ): SessionData = SessionData(
        mid = mid,
        uname = uname,
        avatarUrl = "https://i0.hdslb.com/avatar.png",
        cookies = cookies,
    )
}
