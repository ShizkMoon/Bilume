package app.bilume.core.datastore

import app.bilume.core.network.StoredCookie
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedSessionStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newFile(name: String = "session.enc"): File = File(tempFolder.newFolder(), name)

    private val session = SessionData(
        mid = 123_456L,
        uname = "测试用户",
        avatarUrl = "https://i0.hdslb.com/bfs/face/avatar.jpg",
        accessKey = "access-key-value",
        refreshToken = "refresh-token-value",
        cookies = listOf(
            StoredCookie(
                name = "SESSDATA",
                value = "sess-secret",
                domain = "bilibili.com",
                path = "/",
                expiresAtEpochMs = 1_700_000_000_000L,
                hostOnly = false,
                secure = true,
                httpOnly = true,
            ),
        ),
    )

    @Test
    fun missingFileReturnsNull() {
        assertNull(EncryptedSessionStore(newFile(), FakeSecretCipher()).load())
    }

    @Test
    fun persistsSessionAcrossInstances() {
        val file = newFile()
        EncryptedSessionStore(file, FakeSecretCipher()).save(session)

        assertEquals(session, EncryptedSessionStore(file, FakeSecretCipher()).load())
    }

    @Test
    fun persistsSessionWithoutOptionalTokens() {
        val file = newFile()
        val minimal = SessionData(mid = 42L, uname = "guest")
        EncryptedSessionStore(file, FakeSecretCipher()).save(minimal)

        assertEquals(minimal, EncryptedSessionStore(file, FakeSecretCipher()).load())
    }

    @Test
    fun persistedFileDoesNotContainSensitivePlaintext() {
        val file = newFile()
        EncryptedSessionStore(file, FakeSecretCipher()).save(session)

        val raw = String(file.readBytes(), Charsets.ISO_8859_1)

        assertFalse(raw.contains("SESSDATA"))
        assertFalse(raw.contains("sess-secret"))
        assertFalse(raw.contains("access-key-value"))
        assertFalse(raw.contains("refresh-token-value"))
    }

    @Test
    fun clearRemovesSession() {
        val file = newFile()
        val store = EncryptedSessionStore(file, FakeSecretCipher())
        store.save(session)

        store.clear()

        assertNull(store.load())
        assertNull(EncryptedSessionStore(file, FakeSecretCipher()).load())
        assertFalse(file.exists())
    }

    @Test
    fun decryptFailureClearsSessionAndDeletesFile() {
        val file = newFile()
        EncryptedSessionStore(file, FakeSecretCipher()).save(session)
        val broken = EncryptedSessionStore(
            file = file,
            cipher = FakeSecretCipher().apply { failDecrypt = true },
        )

        assertNull(broken.load())
        assertFalse(file.exists())
    }

    @Test
    fun malformedPayloadClearsSessionAndDeletesFile() {
        val file = newFile()
        file.writeBytes(FakeSecretCipher().encrypt("{broken".toByteArray(Charsets.UTF_8)))
        val store = EncryptedSessionStore(file, FakeSecretCipher())

        assertNull(store.load())
        assertFalse(file.exists())
    }

    @Test
    fun writeFailureKeepsInMemorySession() {
        val file = newFile()
        val cipher = FakeSecretCipher().apply { failEncrypt = true }
        val store = EncryptedSessionStore(file, cipher)

        store.save(session)

        assertEquals(session, store.load())
        assertNull(EncryptedSessionStore(file, FakeSecretCipher()).load())
    }

    @Test
    fun `save failure after persisted session invalidates old session for new instances`() {
        val file = newFile()
        EncryptedSessionStore(file, FakeSecretCipher()).save(session)
        val updated = session.copy(
            uname = "新用户",
            cookies = session.cookies.map { it.copy(value = "sess-updated") },
        )
        val store = EncryptedSessionStore(
            file = file,
            cipher = FakeSecretCipher().apply { failEncrypt = true },
            writeRetryMs = 60_000L,
        )

        store.save(updated)

        assertEquals(updated, store.load())
        assertNull(EncryptedSessionStore(file, FakeSecretCipher(), writeRetryMs = 60_000L).load())
    }

    @Test
    fun `clear with delete tombstone and marker failures keeps old session unreadable across instances`() {
        val file = newFile()
        EncryptedSessionStore(file, FakeSecretCipher()).save(session)
        blockInvalidMarker(file)
        val store = EncryptedSessionStore(
            file = file,
            cipher = FakeSecretCipher().apply { failEncrypt = true },
            writeRetryMs = 60_000L,
            deleteFile = { false },
        )

        store.clear()

        assertNull(store.load())
        val raw = String(file.readBytes(), Charsets.ISO_8859_1)
        assertFalse(raw.contains("sess-secret"))
        assertFalse(raw.contains("refresh-token-value"))
        assertNull(EncryptedSessionStore(file, FakeSecretCipher(), writeRetryMs = 60_000L).load())
    }

    @Test
    fun `logout clear with delete tombstone and marker failures protects session and cookies across instances`() {
        val directory = tempFolder.newFolder()
        val cookieFile = File(directory, "cookies.enc")
        val sessionFile = File(directory, "session.enc")
        val cookieStore = EncryptedCookieStore(cookieFile, FakeSecretCipher())
        val sessionStore = EncryptedSessionStore(sessionFile, FakeSecretCipher())
        cookieStore.writeAll(session.cookies)
        sessionStore.save(session)
        blockInvalidMarker(cookieFile)
        blockInvalidMarker(sessionFile)

        val failingCipher = FakeSecretCipher().apply { failEncrypt = true }
        val failingCookieStore = EncryptedCookieStore(
            file = cookieFile,
            cipher = failingCipher,
            writeDebounceMs = 60_000L,
            deleteFile = { false },
        )
        val failingSessionStore = EncryptedSessionStore(
            file = sessionFile,
            cipher = failingCipher,
            writeRetryMs = 60_000L,
            deleteFile = { false },
        )
        val manager = SessionManager(failingSessionStore, failingCookieStore)

        manager.logout()

        assertNull(manager.load())
        assertEquals(emptyList<StoredCookie>(), failingCookieStore.readAll())
        val newCookieStore = EncryptedCookieStore(cookieFile, FakeSecretCipher(), writeDebounceMs = 60_000L)
        val newSessionStore = EncryptedSessionStore(sessionFile, FakeSecretCipher(), writeRetryMs = 60_000L)
        assertNull(newSessionStore.load())
        assertEquals(emptyList<StoredCookie>(), newCookieStore.readAll())
    }

    private fun blockInvalidMarker(file: File) {
        val marker = File(file.parentFile, "${file.name}.invalid")
        if (marker.exists()) marker.deleteRecursively()
        assertTrue(marker.mkdirs())
        File(marker, "keep").writeText("x")
    }

    @Test
    fun sessionManagerLogoutClearsCookiesAndSession() {
        val directory = tempFolder.newFolder()
        val cookieFile = File(directory, "cookies.enc")
        val sessionFile = File(directory, "session.enc")
        val cookieStore = EncryptedCookieStore(cookieFile, FakeSecretCipher())
        val sessionStore = EncryptedSessionStore(sessionFile, FakeSecretCipher())
        val manager = SessionManager(sessionStore, cookieStore)
        cookieStore.writeAll(session.cookies)
        manager.save(session)

        assertEquals(session, manager.load())
        assertEquals(session.cookies, cookieStore.readAll())

        manager.logout()

        assertNull(manager.load())
        assertEquals(emptyList<StoredCookie>(), cookieStore.readAll())
        assertNull(EncryptedSessionStore(sessionFile, FakeSecretCipher()).load())
        assertEquals(
            emptyList<StoredCookie>(),
            EncryptedCookieStore(cookieFile, FakeSecretCipher()).readAll(),
        )
        assertFalse(sessionFile.exists())
        assertFalse(cookieFile.exists())
    }
}
