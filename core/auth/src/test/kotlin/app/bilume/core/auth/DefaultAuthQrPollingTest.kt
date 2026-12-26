package app.bilume.core.auth

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.datastore.SessionData
import app.bilume.core.network.NavState
import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.QrGenerate
import app.bilume.core.network.QrPoll
import app.bilume.core.network.QrPollStatus
import app.bilume.core.network.StoredCookie
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DefaultAuthQrPollingTest {
    private fun cookie(name: String, value: String) = StoredCookie(
        name = name,
        value = value,
        domain = ProtocolConfig.COOKIE_DOMAIN,
        path = "/",
    )

    @Test
    fun `qr polling keeps anonymous cookies and one epoch across waiting and scanned rounds`() = runTest {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "auth-io-test") }
        val ioDispatcher = executor.asCoroutineDispatcher()
        try {
            val cookieStore = FakeCookieStore(emptyList())
            val harness = AuthHarness(
                session = null,
                cookies = emptyList(),
                cookieStore = cookieStore,
                ioDispatcher = ioDispatcher,
            )
            val anonymous = listOf(
                cookie("buvid3", "buvid-anon"),
                cookie("bili_ticket", "ticket-anon"),
            )
            val epochs = mutableListOf<Long>()
            val cookiesOnEntry = mutableListOf<List<Pair<String, String>>>()
            val writesOnEntry = mutableListOf<Int>()
            var poll = 0
            harness.api.qrPollHandler = {
                poll++
                epochs += harness.cookieGuard.currentEpoch()
                cookiesOnEntry += cookieStore.cookies.map { it.name to it.value }
                writesOnEntry += cookieStore.writeCount
                when (poll) {
                    1 -> {
                        cookieStore.writeAll(anonymous)
                        AppResult.Success(QrPoll(QrPollStatus.NotScanned, 86101))
                    }

                    2 -> AppResult.Success(QrPoll(QrPollStatus.NotScanned, 86101))
                    else -> AppResult.Success(QrPoll(QrPollStatus.Scanned, 86090))
                }
            }

            assertEquals(QrLoginState.Waiting, harness.repository.pollQrLogin("qr-key"))
            val firstEpoch = harness.repository.currentAuthEpoch()
            assertEquals(QrLoginState.Waiting, harness.repository.pollQrLogin("qr-key"))
            assertEquals(QrLoginState.Scanned, harness.repository.pollQrLogin("qr-key"))

            assertEquals(listOf(firstEpoch, firstEpoch, firstEpoch), epochs)
            assertEquals(firstEpoch, harness.repository.currentAuthEpoch())
            assertEquals(emptyList(), cookiesOnEntry[0])
            assertEquals(anonymous.map { it.name to it.value }, cookiesOnEntry[1])
            assertEquals(anonymous.map { it.name to it.value }, cookiesOnEntry[2])
            assertEquals(1, writesOnEntry[0], "首次轮询只清理一次旧 Cookie")
            assertEquals(2, writesOnEntry[1], "Waiting 轮询不得清空匿名 Cookie")
            assertEquals(2, writesOnEntry[2], "Scanned 轮询不得清空匿名 Cookie")
            assertEquals(2, cookieStore.writeCount)

            assertEquals("buvid-anon", harness.cookieJar.cookieValue("buvid3"))
            assertEquals("ticket-anon", harness.cookieJar.cookieValue("bili_ticket"))
            assertTrue(cookieStore.writeThreads.first() == "auth-io-test", "writeThreads=${cookieStore.writeThreads}")
            assertTrue("auth-io-test" in cookieStore.readThreads, "readThreads=${cookieStore.readThreads}")
        } finally {
            ioDispatcher.close()
        }
    }

    @Test
    fun `qr request clears old session cookies once and poll reuses that epoch until failure restores session`() = runTest {
        val oldCookies = listOf(
            cookie("SESSDATA", "sess-b"),
            cookie("DedeUserID", "2002"),
            cookie("bili_jct", "csrf-b"),
        )
        val oldSession = SessionData(
            mid = 2002L,
            uname = "B",
            avatarUrl = "",
            cookies = oldCookies,
        )
        val cookieStore = FakeCookieStore(oldCookies)
        val harness = AuthHarness(
            session = oldSession,
            cookies = oldCookies,
            cookieStore = cookieStore,
        )
        harness.api.navHandler = {
            AppResult.Success(NavState(isLogin = true, mid = 2002L, uname = "B", face = ""))
        }
        harness.repository.restore()
        val beforeEpoch = harness.repository.currentAuthEpoch()

        var generateEpoch = -1L
        var cookiesOnGenerate: List<Pair<String, String>> = emptyList()
        harness.api.qrGenerateHandler = {
            generateEpoch = harness.cookieGuard.currentEpoch()
            cookiesOnGenerate = cookieStore.cookies.map { it.name to it.value }
            cookieStore.writeAll(listOf(cookie("buvid3", "anon-qr")))
            AppResult.Success(QrGenerate(url = "https://qr", qrcodeKey = "key-isolated"))
        }

        val ticket = assertIs<AppResult.Success<QrLoginTicket>>(
            harness.repository.requestQrLogin(),
        ).value
        assertEquals("key-isolated", ticket.key)
        assertTrue(cookiesOnGenerate.isEmpty(), "二维码生成请求不得携带旧会话 Cookie: $cookiesOnGenerate")
        assertTrue(generateEpoch != beforeEpoch, "发起二维码登录必须推进 epoch")
        val transactionEpoch = harness.repository.currentAuthEpoch()
        assertEquals(generateEpoch, transactionEpoch)
        assertEquals(listOf("buvid3" to "anon-qr"), cookieStore.cookies.map { it.name to it.value })

        val writesAfterGenerate = cookieStore.writeCount
        var pollEpoch = -1L
        harness.api.qrPollHandler = {
            pollEpoch = harness.cookieGuard.currentEpoch()
            AppResult.Success(QrPoll(QrPollStatus.NotScanned, 86101))
        }
        assertEquals(QrLoginState.Waiting, harness.repository.pollQrLogin(ticket.key))
        assertEquals(transactionEpoch, pollEpoch)
        assertEquals(transactionEpoch, harness.repository.currentAuthEpoch())
        assertEquals(writesAfterGenerate, cookieStore.writeCount, "Waiting 轮询不得重写 Cookie 存储")
        assertEquals(listOf("buvid3" to "anon-qr"), cookieStore.cookies.map { it.name to it.value })
        assertEquals("anon-qr", harness.cookieJar.cookieValue("buvid3"))

        harness.api.qrPollHandler = { AppResult.Failure(AppError.NetworkUnavailable) }
        assertIs<QrLoginState.Error>(harness.repository.pollQrLogin(ticket.key))

        assertEquals(
            AuthState.LoggedIn(mid = 2002L, uname = "B", avatarUrl = null),
            harness.repository.authState.value,
        )
        assertEquals(oldCookies.map { it.name to it.value }, cookieStore.cookies.map { it.name to it.value })
        assertEquals("sess-b", harness.cookieJar.cookieValue("SESSDATA"))
        assertTrue(harness.repository.currentAuthEpoch() != transactionEpoch)
    }
}
