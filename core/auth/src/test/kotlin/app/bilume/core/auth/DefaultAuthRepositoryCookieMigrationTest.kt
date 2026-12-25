package app.bilume.core.auth

import app.bilume.core.common.ApiErrorKind
import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.datastore.EncryptedCookieStore
import app.bilume.core.datastore.SecretCipher
import app.bilume.core.datastore.SessionManager
import app.bilume.core.network.BiliCookieJar
import java.io.File
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * 真实 BiliCookieJar + EncryptedCookieStore：启动迁移写入后，首次 nav 必须立即携带迁移 Cookie。
 */
class DefaultAuthRepositoryCookieMigrationTest {
    private class XorCipher : SecretCipher {
        override fun encrypt(plaintext: ByteArray): ByteArray =
            ByteArray(plaintext.size) { index -> (plaintext[index].toInt() xor 0x5A).toByte() }

        override fun decrypt(ciphertext: ByteArray): ByteArray =
            ByteArray(ciphertext.size) { index -> (ciphertext[index].toInt() xor 0x5A).toByte() }
    }

    @Test
    fun `migrated session cookies are sent on first nav even when jar was built empty`() = runTest {
        val file = File.createTempFile("bilume-cookies", ".enc").apply { delete() }
        try {
            val store = EncryptedCookieStore(file, XorCipher(), writeDebounceMs = 60_000L)
            val jar = BiliCookieJar(store)
            val apiUrl = "https://api.bilibili.com/x/web-interface/nav".toHttpUrl()
            // jar 先构造并缓存空结果，模拟网络层早于会话恢复启动。
            assertTrue(jar.loadForRequest(apiUrl).isEmpty())

            val sessionStore = FakeSessionStore(
                storedSession(uname = "迁移用户", cookies = listOf(sessionCookie(value = "migrated-sess"))),
            )
            val api = FakeBiliApi()
            var navCookieValues: List<String> = emptyList()
            api.navHandler = {
                val cookies = jar.loadForRequest(apiUrl)
                navCookieValues = cookies.map { it.value }
                if (cookies.any { it.name == "SESSDATA" }) {
                    AppResult.Success(sampleNav)
                } else {
                    AppResult.Failure(AppError.Api(-101, "账号未登录", ApiErrorKind.Unauthorized))
                }
            }
            val repository = DefaultAuthRepository(
                api = api,
                sessionManager = SessionManager(sessionStore, store),
                cookieStore = store,
                geetestSolver = FakeGeetestSolver(),
            )

            repository.restore()

            assertEquals(listOf("migrated-sess"), navCookieValues)
            assertEquals(
                AuthState.LoggedIn(1001L, "测试用户", "https://i0.hdslb.com/face.png"),
                repository.authState.value,
            )
            assertEquals(listOf("migrated-sess"), sessionStore.stored?.cookies?.map { it.value })
        } finally {
            file.delete()
        }
    }
}
