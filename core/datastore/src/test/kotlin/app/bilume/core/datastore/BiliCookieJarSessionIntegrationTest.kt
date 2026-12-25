package app.bilume.core.datastore

import app.bilume.core.network.BiliCookieJar
import app.bilume.core.network.StoredCookie
import java.io.File
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 真实 BiliCookieJar + EncryptedCookieStore + SessionManager.logout 的失效顺序回归。
 */
class BiliCookieJarSessionIntegrationTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val apiUrl = "https://api.bilibili.com/x/web-interface/nav".toHttpUrl()

    private fun cookie(name: String, value: String): Cookie =
        Cookie.Builder()
            .name(name)
            .value(value)
            .domain("bilibili.com")
            .path("/")
            .build()

    @Test
    fun logoutClearsJarBeforeNextRequestAndPendingDeferredWriteDoesNotResurrectCookies() {
        val file = File(tempFolder.newFolder(), "cookies.enc")
        val store = EncryptedCookieStore(file, FakeSecretCipher(), writeDebounceMs = 120L)
        val sessionStore = object : SessionStore {
            var stored: SessionData? = SessionData(mid = 1L, uname = "tester")
            override fun load(): SessionData? = stored
            override fun save(session: SessionData) { stored = session }
            override fun clear() { stored = null }
        }
        val sessionManager = SessionManager(sessionStore, store)
        val jar = BiliCookieJar(store)
        jar.saveFromResponse(apiUrl, listOf(cookie("SESSDATA", "sess")))
        assertEquals(listOf("SESSDATA"), jar.loadForRequest(apiUrl).map { it.name })

        sessionManager.logout()

        assertTrue(jar.loadForRequest(apiUrl).isEmpty())
        assertTrue(jar.all().isEmpty())
        assertFalse(file.exists())
        Thread.sleep(300L)
        assertFalse(file.exists())
        assertEquals(emptyList<StoredCookie>(), store.readAll())
        assertEquals(emptyList<StoredCookie>(), EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }
}
