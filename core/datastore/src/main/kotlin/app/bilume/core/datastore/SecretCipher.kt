package app.bilume.core.datastore

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 对称加解密契约。生产环境使用 [KeystoreAesGcmCipher]；测试或其他平台可注入替身。
 */
interface SecretCipher {
    fun encrypt(plaintext: ByteArray): ByteArray

    fun decrypt(ciphertext: ByteArray): ByteArray
}

/**
 * Android Keystore 不可导出 AES-256-GCM 密钥（docs/technical-design.md §8）。
 *
 * 输出格式为 `[version:1][ivLength:1][iv][ciphertext+tag]`；每次加密由 Cipher 生成新的随机 IV。
 * 密钥被系统失效（例如设备恢复）时，解密会失败，由上层清空密文并要求重新登录。
 */
class KeystoreAesGcmCipher internal constructor(
    private val keyAlias: String,
    private val keyProvider: SecretKeyProvider,
) : SecretCipher {
    constructor(keyAlias: String = DEFAULT_KEY_ALIAS) : this(keyAlias, AndroidSecretKeyProvider)

    override fun encrypt(plaintext: ByteArray): ByteArray = synchronized(aliasLock()) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, obtainKeyLocked())
        cipher.updateAAD(ASSOCIATED_DATA)
        val iv = cipher.iv ?: throw IllegalStateException("AES-GCM cipher did not provide an IV")
        require(iv.isNotEmpty() && iv.size <= MAX_IV_LENGTH) { "Invalid GCM IV length: ${iv.size}" }
        val ciphertext = cipher.doFinal(plaintext)
        val output = ByteArray(HEADER_SIZE + iv.size + ciphertext.size)
        output[0] = FORMAT_VERSION
        output[1] = iv.size.toByte()
        iv.copyInto(output, destinationOffset = HEADER_SIZE)
        ciphertext.copyInto(output, destinationOffset = HEADER_SIZE + iv.size)
        output
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray = synchronized(aliasLock()) {
        require(ciphertext.size >= HEADER_SIZE + 2) { "Ciphertext too short" }
        require(ciphertext[0] == FORMAT_VERSION) { "Unsupported ciphertext version: ${ciphertext[0]}" }
        val ivLength = ciphertext[1].toInt() and 0xFF
        require(ivLength in 1..(ciphertext.size - HEADER_SIZE - 1)) { "Invalid IV length: $ivLength" }
        val iv = ciphertext.copyOfRange(HEADER_SIZE, HEADER_SIZE + ivLength)
        val payload = ciphertext.copyOfRange(HEADER_SIZE + ivLength, ciphertext.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, obtainKeyLocked(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(ASSOCIATED_DATA)
        cipher.doFinal(payload)
    }

    private fun aliasLock(): Any = aliasLocks.computeIfAbsent(keyAlias) { Any() }

    private fun obtainKeyLocked(): SecretKey {
        val existing = try {
            keyProvider.get(keyAlias)
        } catch (_: Exception) {
            null
        }
        if (existing != null) return existing
        if (keyProvider.contains(keyAlias)) {
            // 持有 alias 进程级锁，删除与重建在并发首启下串行执行。
            keyProvider.delete(keyAlias)
        }
        return keyProvider.generate(keyAlias)
    }

    companion object {
        const val DEFAULT_KEY_ALIAS = "bilume.secret.v1"
        const val FILE_COOKIES = "bilume_cookies.enc"
        const val FILE_SESSION = "bilume_session.enc"
        const val FILE_WBI = "bilume_wbi_keys.enc"

        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_SIZE_BITS = 256
        private const val TAG_BITS = 128
        private const val FORMAT_VERSION: Byte = 1
        private const val HEADER_SIZE = 2
        private const val MAX_IV_LENGTH = 255
        private val ASSOCIATED_DATA = "bilume.datastore.v1".toByteArray(Charsets.UTF_8)
        private val aliasLocks = ConcurrentHashMap<String, Any>()
    }
}

internal interface SecretKeyProvider {
    fun get(alias: String): SecretKey?

    fun contains(alias: String): Boolean

    fun delete(alias: String)

    fun generate(alias: String): SecretKey
}

private object AndroidSecretKeyProvider : SecretKeyProvider {
    override fun get(alias: String): SecretKey? {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keyStore.getKey(alias, null) as? SecretKey
    }

    override fun contains(alias: String): Boolean {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keyStore.containsAlias(alias)
    }

    override fun delete(alias: String) {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        keyStore.deleteEntry(alias)
    }

    override fun generate(alias: String): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}

/**
 * 单文件加密存储：同步、线程安全、原子替换写入。
 *
 * 读取时解密失败视为数据损坏，立即用加密 tombstone 覆盖（删除失败时仍覆盖旧密文），
 * 并返回 null（调用方降级为空）；写入失败返回 false，由调用方保留内存状态，不抛出异常。
 */
internal class EncryptedBlobStore(
    private val file: File,
    private val cipher: SecretCipher,
    private val deleteFile: (File) -> Boolean = { it.delete() },
    private val invalidateOnWriteFailure: Boolean = false,
) {
    private val lock = Any()
    private val invalidMarker = File(file.parentFile, "${file.name}.invalid")

    fun read(): ByteArray? = synchronized(lock) {
        if (isInvalidatedLocked()) {
            clearLocked()
            return null
        }
        if (!file.exists()) return null
        val plaintext = try {
            cipher.decrypt(file.readBytes())
        } catch (_: Exception) {
            // 删除可能失败，必须立即用加密 tombstone 覆盖旧密文，避免密钥恢复后跨进程复活。
            clearLocked()
            return null
        }
        if (plaintext.contentEquals(TOMBSTONE)) return null
        return plaintext
    }

    fun write(plaintext: ByteArray): Boolean = synchronized(lock) {
        val written = writeBlobLocked(plaintext)
        if (!written) {
            if (invalidateOnWriteFailure) {
                // 写入失败时旧密文仍可能被新实例读出，立即作废旧内容。
                clearLocked()
            }
            return false
        }
        if (!deactivateMarkerLocked()) return false
        return true
    }

    /**
     * 清理持久化内容。返回 false 表示旧文件未被真正删除，调用方需要保留 dirty 并稍后重试；
     * 即使删除失败，也会尽力写入加密 tombstone 或持久失效标记，保证新实例读不到旧密文。
     */
    fun clear(): Boolean = synchronized(lock) {
        clearLocked()
    }

    /** 文件或失效标记仍未清理，调用方可据此保留 dirty 并重试。 */
    fun hasResidue(): Boolean = synchronized(lock) {
        file.exists() || invalidMarker.exists()
    }

    private fun clearLocked(): Boolean {
        deleteQuietly(File(file.parentFile, "${file.name}.tmp"))
        if (deleteQuietly(file)) {
            return deactivateMarkerLocked()
        }
        if (writeBlobLocked(TOMBSTONE)) {
            deactivateMarkerLocked()
            return false
        }
        if (!writeInvalidMarkerLocked()) {
            // 删除、tombstone 与标记均失败时，尽量用无效密文覆盖旧文件，避免新实例复活旧内容。
            overwriteInvalidCiphertextLocked()
        }
        return false
    }

    private fun overwriteInvalidCiphertextLocked(): Boolean {
        val temp = File(file.parentFile, "${file.name}.tmp")
        return try {
            val parent = file.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            FileOutputStream(temp).use { output ->
                output.write(RAW_TOMBSTONE)
                output.flush()
                output.fd.sync()
            }
            try {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (_: Exception) {
            deleteQuietly(temp)
            false
        }
    }

    private fun writeBlobLocked(plaintext: ByteArray): Boolean {
        val temp = File(file.parentFile, "${file.name}.tmp")
        return try {
            val encrypted = cipher.encrypt(plaintext)
            val parent = file.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            FileOutputStream(temp).use { output ->
                output.write(encrypted)
                output.flush()
                output.fd.sync()
            }
            try {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (_: Exception) {
            deleteQuietly(temp)
            false
        }
    }

    private fun isInvalidatedLocked(): Boolean = try {
        if (!invalidMarker.exists()) return false
        val marker = invalidMarker.readText(Charsets.UTF_8)
        marker == INVALID_MARKER
    } catch (_: Exception) {
        false
    }

    private fun writeInvalidMarkerLocked(): Boolean = writeMarkerLocked(INVALID_MARKER)

    private fun writeMarkerLocked(content: String): Boolean {
        val temp = File(invalidMarker.parentFile, "${invalidMarker.name}.tmp")
        return try {
            val parent = invalidMarker.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            FileOutputStream(temp).use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
                output.flush()
                output.fd.sync()
            }
            try {
                Files.move(
                    temp.toPath(),
                    invalidMarker.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                Files.move(temp.toPath(), invalidMarker.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (_: Exception) {
            deleteQuietly(temp)
            false
        }
    }

    private fun deactivateMarkerLocked(): Boolean {
        if (!invalidMarker.exists()) return true
        if (deleteQuietly(invalidMarker)) return true
        return writeMarkerLocked(LIVE_MARKER)
    }

    private fun deleteQuietly(target: File): Boolean = try {
        if (target.exists()) deleteFile(target) else true
    } catch (_: Exception) {
        false
    }

    private companion object {
        val TOMBSTONE = byteArrayOf(0)
        val RAW_TOMBSTONE = byteArrayOf(0, 0)
        const val INVALID_MARKER = "invalid"
        const val LIVE_MARKER = "live"
    }
}
