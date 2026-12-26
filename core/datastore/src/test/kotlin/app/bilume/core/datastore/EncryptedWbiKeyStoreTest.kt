package app.bilume.core.datastore

import app.bilume.core.network.ProtocolConfig
import app.bilume.core.network.WbiKeys
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EncryptedWbiKeyStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newFile(): File = File(tempFolder.newFolder(), "wbi.enc")

    private val keys = WbiKeys(
        imgKey = "7cd084941338484aae1ad9425b84077c",
        subKey = "4932caff0ff746eab6f01bf08b70ac45",
        fetchedAtEpochMs = 1_000_000L,
    )

    @Test
    fun missingFileReturnsNull() {
        val store = EncryptedWbiKeyStore(newFile(), FakeSecretCipher(), nowMs = { 1_000_000L })

        assertNull(store.get())
    }

    @Test
    fun persistsKeysWithinTtl() {
        val file = newFile()
        val first = EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { 1_000_000L })
        first.save(keys)

        val now = 1_000_000L + ProtocolConfig.WBI_KEY_TTL_MS
        val second = EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { now })

        assertEquals(keys, second.get())
    }

    @Test
    fun persistedFileDoesNotContainKeys() {
        val file = newFile()
        EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { 1_000_000L }).save(keys)

        val raw = String(file.readBytes(), Charsets.ISO_8859_1)

        assertFalse(raw.contains(keys.imgKey))
        assertFalse(raw.contains(keys.subKey))
    }

    @Test
    fun expiredKeysReturnNullAndClearPersistedFile() {
        val file = newFile()
        EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { 1_000_000L }).save(keys)
        val expiredNow = 1_000_000L + ProtocolConfig.WBI_KEY_TTL_MS + 1L
        val store = EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { expiredNow })

        assertNull(store.get())
        assertFalse(file.exists())
        assertNull(EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { expiredNow }).get())
    }

    @Test
    fun keysWithoutFetchTimestampAreTreatedAsExpired() {
        val store = EncryptedWbiKeyStore(newFile(), FakeSecretCipher(), nowMs = { 1_000_000L })
        store.save(WbiKeys(imgKey = "a", subKey = "b"))

        assertNull(store.get())
    }

    @Test
    fun customMaxAgeControlsExpiry() {
        val file = newFile()
        val shortLived = EncryptedWbiKeyStore(
            file = file,
            cipher = FakeSecretCipher(),
            nowMs = { 1_000_000L },
            maxAgeMs = 1_000L,
        )
        shortLived.save(keys)
        val later = EncryptedWbiKeyStore(
            file = file,
            cipher = FakeSecretCipher(),
            nowMs = { 1_001_001L },
            maxAgeMs = 1_000L,
        )

        assertNull(later.get())
    }

    @Test
    fun clearRemovesKeys() {
        val file = newFile()
        val store = EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { 1_000_000L })
        store.save(keys)

        store.clear()

        assertNull(store.get())
        assertNull(EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { 1_000_000L }).get())
        assertFalse(file.exists())
    }

    @Test
    fun decryptFailureFallsBackToNullAndDeletesFile() {
        val file = newFile()
        EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { 1_000_000L }).save(keys)
        val broken = EncryptedWbiKeyStore(
            file = file,
            cipher = FakeSecretCipher().apply { failDecrypt = true },
            nowMs = { 1_000_000L },
        )

        assertNull(broken.get())
        assertFalse(file.exists())
    }

    @Test
    fun writeFailureKeepsInMemoryKey() {
        val file = newFile()
        val cipher = FakeSecretCipher().apply { failEncrypt = true }
        val store = EncryptedWbiKeyStore(file, cipher, nowMs = { 1_000_000L })

        store.save(keys)

        assertEquals(keys, store.get())
        assertNull(EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { 1_000_000L }).get())
    }

    @Test
    fun `save failure after persisted keys invalidates old keys for new instances`() {
        val file = newFile()
        EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { 1_000_000L }).save(keys)
        val updated = keys.copy(imgKey = "new-img", subKey = "new-sub")
        val store = EncryptedWbiKeyStore(
            file = file,
            cipher = FakeSecretCipher().apply { failEncrypt = true },
            nowMs = { 1_000_000L },
            writeRetryMs = 60_000L,
        )

        store.save(updated)

        assertEquals(updated, store.get())
        assertNull(
            EncryptedWbiKeyStore(file, FakeSecretCipher(), nowMs = { 1_000_000L }, writeRetryMs = 60_000L).get(),
        )
    }
}
