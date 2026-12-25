package app.bilume.core.datastore

import app.bilume.core.network.StoredCookie
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedCookieStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newFile(): File = File(tempFolder.newFolder(), "cookies.enc")

    private val sampleCookies = listOf(
        StoredCookie(
            name = "SESSDATA",
            value = "sess-value-1",
            domain = "bilibili.com",
            path = "/",
            expiresAtEpochMs = 99_999_999_999L,
            hostOnly = false,
            secure = true,
            httpOnly = true,
        ),
        StoredCookie(
            name = "bili_jct",
            value = "csrf-token",
            domain = "api.bilibili.com",
            path = "/x",
            expiresAtEpochMs = null,
            hostOnly = true,
            secure = false,
            httpOnly = false,
        ),
    )

    @Test
    fun missingFileReturnsEmpty() {
        val store = EncryptedCookieStore(newFile(), FakeSecretCipher())

        assertEquals(emptyList<StoredCookie>(), store.readAll())
    }

    @Test
    fun persistsCookiesAcrossInstances() {
        val file = newFile()
        val first = EncryptedCookieStore(file, FakeSecretCipher())
        first.writeAll(sampleCookies)

        val second = EncryptedCookieStore(file, FakeSecretCipher())

        assertEquals(sampleCookies, second.readAll())
        assertEquals(sampleCookies.first(), second.readAll().first())
    }

    @Test
    fun persistedFileDoesNotContainPlaintext() {
        val file = newFile()
        val store = EncryptedCookieStore(file, FakeSecretCipher())
        store.writeAll(sampleCookies)

        val raw = String(file.readBytes(), Charsets.ISO_8859_1)

        assertFalse(raw.contains("SESSDATA"))
        assertFalse(raw.contains("sess-value-1"))
        assertFalse(raw.contains("csrf-token"))
    }

    @Test
    fun writeAllKeepsIndependentSnapshot() {
        val store = EncryptedCookieStore(newFile(), FakeSecretCipher())
        val mutable = sampleCookies.toMutableList()
        store.writeAll(mutable)

        mutable.clear()
        val read = store.readAll()

        assertEquals(sampleCookies, read)
    }

    @Test
    fun writingEmptyListDeletesPersistedFile() {
        val file = newFile()
        val store = EncryptedCookieStore(file, FakeSecretCipher())
        store.writeAll(sampleCookies)
        assertTrue(file.exists())

        store.writeAll(emptyList())

        assertFalse(file.exists())
        assertEquals(emptyList<StoredCookie>(), EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    @Test
    fun clearDeletesPersistedCookies() {
        val file = newFile()
        val store = EncryptedCookieStore(file, FakeSecretCipher())
        store.writeAll(sampleCookies)

        store.clear()

        assertEquals(emptyList<StoredCookie>(), store.readAll())
        assertFalse(file.exists())
        assertEquals(emptyList<StoredCookie>(), EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    @Test
    fun decryptFailureFallsBackToEmptyAndDeletesFile() {
        val file = newFile()
        EncryptedCookieStore(file, FakeSecretCipher()).writeAll(sampleCookies)
        val brokenCipher = FakeSecretCipher().apply { failDecrypt = true }
        val store = EncryptedCookieStore(file, brokenCipher)

        assertEquals(emptyList<StoredCookie>(), store.readAll())
        assertFalse(file.exists())

        val recovered = EncryptedCookieStore(file, FakeSecretCipher())
        recovered.writeAll(sampleCookies.take(1))
        assertEquals(sampleCookies.take(1), EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    @Test
    fun malformedPayloadFallsBackToEmptyAndDeletesFile() {
        val file = newFile()
        file.writeBytes(FakeSecretCipher().encrypt("not-a-cookie-array".toByteArray(Charsets.UTF_8)))
        val store = EncryptedCookieStore(file, FakeSecretCipher())

        assertEquals(emptyList<StoredCookie>(), store.readAll())
        assertFalse(file.exists())
    }

    @Test
    fun writeFailureKeepsInMemoryStateAndOldPersistedValue() {
        val file = newFile()
        val cipher = FakeSecretCipher()
        val store = EncryptedCookieStore(file, cipher)
        store.writeAll(sampleCookies)

        cipher.failEncrypt = true
        val updated = sampleCookies.take(1) + sampleCookies.first().copy(name = "buvid3", value = "new")
        store.writeAll(updated)

        assertEquals(updated, store.readAll())
        assertEquals(sampleCookies, EncryptedCookieStore(file, FakeSecretCipher()).readAll())

        cipher.failEncrypt = false
        store.writeAll(updated)
        assertEquals(updated, EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    @Test
    fun deferredWriteUpdatesMemoryImmediatelyAndCoalescesDiskWrites() {
        val file = newFile()
        val cipher = FakeSecretCipher()
        val store = EncryptedCookieStore(file, cipher, writeDebounceMs = 200L)

        repeat(20) { index ->
            store.writeAllDeferred(sampleCookies + sampleCookies.first().copy(name = "c$index"))
        }

        assertEquals("c19", store.readAll().last().name)
        assertFalse(file.exists())
        assertTrue(awaitUntil { file.exists() })
        assertEquals(1, cipher.encryptCalls)
        assertEquals(store.readAll(), EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    @Test
    fun flushPersistsPendingDeferredSnapshotImmediately() {
        val file = newFile()
        val cipher = FakeSecretCipher()
        val store = EncryptedCookieStore(file, cipher, writeDebounceMs = 60_000L)
        store.writeAllDeferred(sampleCookies)

        assertFalse(file.exists())
        store.flush()

        assertTrue(file.exists())
        assertEquals(1, cipher.encryptCalls)
        assertEquals(sampleCookies, EncryptedCookieStore(file, FakeSecretCipher()).readAll())
        // 已落盘后定时任务再次运行不应重复加密写盘。
        store.flush()
        assertEquals(1, cipher.encryptCalls)
    }

    @Test
    fun deferredClearDeletesPersistedFileOnFlush() {
        val file = newFile()
        val store = EncryptedCookieStore(file, FakeSecretCipher(), writeDebounceMs = 60_000L)
        store.writeAll(sampleCookies)
        assertTrue(file.exists())

        store.writeAllDeferred(emptyList())
        assertTrue(file.exists())
        store.flush()

        assertFalse(file.exists())
        assertEquals(emptyList<StoredCookie>(), EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    @Test
    fun failedDeferredWriteKeepsMemoryAndRetriesOnFlush() {
        val file = newFile()
        val cipher = FakeSecretCipher()
        val store = EncryptedCookieStore(file, cipher, writeDebounceMs = 60_000L)
        store.writeAll(sampleCookies)
        val updated = sampleCookies.take(1)

        cipher.failEncrypt = true
        store.writeAllDeferred(updated)
        store.flush()

        assertEquals(updated, store.readAll())
        assertEquals(sampleCookies, EncryptedCookieStore(file, FakeSecretCipher()).readAll())

        cipher.failEncrypt = false
        store.flush()
        assertEquals(updated, EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    @Test
    fun snapshotVersionAdvancesOnWritesAndDeferredUpdates() {
        val store = EncryptedCookieStore(newFile(), FakeSecretCipher())
        val initial = store.snapshot()
        assertEquals(0L, initial.version)
        assertTrue(initial.cookies.isEmpty())

        store.writeAll(sampleCookies)
        val written = store.snapshot()
        assertTrue(written.version > initial.version)
        assertEquals(sampleCookies, written.cookies)

        val updated = store.updateDeferred { current ->
            current + StoredCookie(name = "buvid3", value = "new", domain = "bilibili.com")
        }
        assertTrue(updated.version > written.version)
        assertEquals(3, updated.cookies.size)

        val unchanged = store.updateDeferred { current -> current }
        assertEquals(updated.version, unchanged.version)
    }

    @Test
    fun synchronousClearCancelsPendingDeferredWriteWithoutResurrectingOldCookies() {
        val file = newFile()
        val store = EncryptedCookieStore(file, FakeSecretCipher(), writeDebounceMs = 150L)
        store.writeAll(sampleCookies)
        assertTrue(file.exists())

        store.writeAllDeferred(sampleCookies + sampleCookies.first().copy(name = "pending", value = "old"))
        store.writeAll(emptyList())

        assertFalse(file.exists())
        Thread.sleep(350L)
        assertFalse(file.exists())
        assertEquals(emptyList<StoredCookie>(), store.readAll())
        assertEquals(emptyList<StoredCookie>(), EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    @Test
    fun failedDeleteKeepsDirtyAndRetriesWithoutResurrectingCookies() {
        val file = newFile()
        val store = EncryptedCookieStore(
            file = file,
            cipher = FakeSecretCipher(),
            writeDebounceMs = 40L,
            deleteFile = { target -> !deleteFails && target.delete() },
        )
        store.writeAll(sampleCookies)
        assertTrue(file.exists())

        deleteFails = true
        store.clear()

        assertTrue(file.exists())
        assertEquals(emptyList<StoredCookie>(), store.readAll())

        deleteFails = false
        assertTrue(awaitUntil { !file.exists() })

        assertEquals(emptyList<StoredCookie>(), store.readAll())
        assertEquals(emptyList<StoredCookie>(), EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    @Test
    fun failedScheduledWriteRetriesAutomaticallyWithLatestSnapshot() {
        val file = newFile()
        val cipher = FakeSecretCipher()
        val store = EncryptedCookieStore(file, cipher, writeDebounceMs = 40L)
        store.writeAll(sampleCookies)
        val updated = sampleCookies.take(1)

        cipher.failEncrypt = true
        store.writeAllDeferred(updated)
        Thread.sleep(80L)
        cipher.failEncrypt = false

        assertTrue(awaitUntil { EncryptedCookieStore(file, FakeSecretCipher()).readAll() == updated })
    }

    @Test
    fun failedSynchronousWriteRetriesAutomaticallyWithoutAnotherWrite() {
        val file = newFile()
        val cipher = FakeSecretCipher()
        val store = EncryptedCookieStore(file, cipher, writeDebounceMs = 40L)
        store.writeAll(sampleCookies)
        val updated = sampleCookies.take(1)

        cipher.failEncrypt = true
        store.writeAll(updated)
        assertEquals(sampleCookies, EncryptedCookieStore(file, FakeSecretCipher()).readAll())
        cipher.failEncrypt = false

        assertTrue(awaitUntil { EncryptedCookieStore(file, FakeSecretCipher()).readAll() == updated })
    }

    @Test
    fun clearWithPersistentDeleteFailureOverwritesCiphertextWithTombstoneForNewInstances() {
        val file = newFile()
        val store = EncryptedCookieStore(
            file = file,
            cipher = FakeSecretCipher(),
            writeDebounceMs = 60_000L,
            deleteFile = { false },
        )
        store.writeAll(sampleCookies)

        store.clear()

        assertTrue(file.exists())
        assertEquals(emptyList<StoredCookie>(), store.readAll())
        val restarted = EncryptedCookieStore(
            file = file,
            cipher = FakeSecretCipher(),
            writeDebounceMs = 60_000L,
            deleteFile = { false },
        )
        assertEquals(emptyList<StoredCookie>(), restarted.readAll())
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("SESSDATA"))
    }

    @Test
    fun decryptFailureWithDeleteFailureCannotResurrectAfterCipherRecovery() {
        val file = newFile()
        EncryptedCookieStore(file, FakeSecretCipher()).writeAll(sampleCookies)
        val broken = FakeSecretCipher().apply { failDecrypt = true }
        val store = EncryptedCookieStore(
            file = file,
            cipher = broken,
            writeDebounceMs = 60_000L,
            deleteFile = { false },
        )

        assertEquals(emptyList<StoredCookie>(), store.readAll())

        val recovered = EncryptedCookieStore(
            file = file,
            cipher = FakeSecretCipher(),
            writeDebounceMs = 60_000L,
            deleteFile = { false },
        )
        assertEquals(emptyList<StoredCookie>(), recovered.readAll())
    }

    @Test
    fun decryptFailureWithDeleteAndOverwriteFailureKeepsInvalidationMarkerAcrossRestart() {
        val file = newFile()
        EncryptedCookieStore(file, FakeSecretCipher()).writeAll(sampleCookies)
        val broken = FakeSecretCipher().apply {
            failDecrypt = true
            failEncrypt = true
        }
        val store = EncryptedCookieStore(
            file = file,
            cipher = broken,
            writeDebounceMs = 60_000L,
            deleteFile = { false },
        )

        assertEquals(emptyList<StoredCookie>(), store.readAll())

        val recovered = EncryptedCookieStore(
            file = file,
            cipher = FakeSecretCipher(),
            writeDebounceMs = 60_000L,
            deleteFile = { false },
        )
        assertEquals(emptyList<StoredCookie>(), recovered.readAll())
    }

    @Test
    fun failedDecryptDuringLoadSchedulesRetryUntilDeleteSucceeds() {
        val file = newFile()
        EncryptedCookieStore(file, FakeSecretCipher()).writeAll(sampleCookies)
        deleteFails = true
        val broken = FakeSecretCipher().apply { failDecrypt = true }
        val store = EncryptedCookieStore(
            file = file,
            cipher = broken,
            writeDebounceMs = 40L,
            deleteFile = { target -> !deleteFails && target.delete() },
        )

        assertEquals(emptyList<StoredCookie>(), store.readAll())
        assertTrue(file.exists())

        deleteFails = false
        assertTrue(awaitUntil { !file.exists() })
        assertEquals(emptyList<StoredCookie>(), EncryptedCookieStore(file, FakeSecretCipher()).readAll())
    }

    private var deleteFails: Boolean = false

    private fun awaitUntil(timeoutMs: Long = 3_000L, condition: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadline) {
            if (condition()) return true
            Thread.sleep(10L)
        }
        return condition()
    }
}
