package app.bilume.core.datastore

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Test
import kotlin.test.assertEquals

class KeystoreAesGcmCipherTest {
    private class FakeProvider(
        staleEntry: Boolean = false,
    ) : SecretKeyProvider {
        val keys = ConcurrentHashMap<String, SecretKey>()
        val generateCount = AtomicInteger()
        val deleteCount = AtomicInteger()
        private var stale = staleEntry

        init {
            if (staleEntry) {
                keys["alias"] = SecretKeySpec(ByteArray(32) { 1 }, "AES")
            }
        }

        override fun get(alias: String): SecretKey? = if (stale) null else keys[alias]

        override fun contains(alias: String): Boolean = keys.containsKey(alias)

        override fun delete(alias: String) {
            deleteCount.incrementAndGet()
            keys.remove(alias)
        }

        override fun generate(alias: String): SecretKey {
            Thread.sleep(25)
            val generation = generateCount.incrementAndGet()
            val key = SecretKeySpec(ByteArray(32) { index -> ((generation * 31 + index) and 0xFF).toByte() }, "AES")
            keys[alias] = key
            stale = false
            return key
        }
    }

    @Test
    fun `concurrent first use across cipher instances creates one key and never deletes it`() {
        val provider = FakeProvider()
        val ciphers = List(12) { KeystoreAesGcmCipher("alias", provider) }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(ciphers.size)
        try {
            val futures = ciphers.map { cipher ->
                pool.submit<ByteArray> {
                    start.await()
                    cipher.encrypt("hello".toByteArray())
                }
            }
            start.countDown()
            val ciphertexts = futures.map { it.get(5, TimeUnit.SECONDS) }

            assertEquals(1, provider.generateCount.get())
            assertEquals(0, provider.deleteCount.get())
            val verifier = KeystoreAesGcmCipher("alias", provider)
            ciphertexts.forEach { ciphertext ->
                assertEquals("hello", String(verifier.decrypt(ciphertext)))
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `stale alias replacement happens once before any concurrent request uses the new key`() {
        val provider = FakeProvider(staleEntry = true)
        val ciphers = List(8) { KeystoreAesGcmCipher("alias", provider) }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(ciphers.size)
        try {
            val futures = ciphers.map { cipher ->
                pool.submit<ByteArray> {
                    start.await()
                    cipher.encrypt("payload".toByteArray())
                }
            }
            start.countDown()
            val ciphertexts = futures.map { it.get(5, TimeUnit.SECONDS) }

            assertEquals(1, provider.generateCount.get())
            assertEquals(1, provider.deleteCount.get())
            val verifier = KeystoreAesGcmCipher("alias", provider)
            ciphertexts.forEach { ciphertext ->
                assertEquals("payload", String(verifier.decrypt(ciphertext)))
            }
        } finally {
            pool.shutdownNow()
        }
    }
}
