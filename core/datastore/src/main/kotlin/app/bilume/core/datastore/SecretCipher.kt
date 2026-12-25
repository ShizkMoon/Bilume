package app.bilume.core.datastore

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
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
class KeystoreAesGcmCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretCipher {
    @Synchronized
    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, obtainKey())
        cipher.updateAAD(ASSOCIATED_DATA)
        val iv = cipher.iv ?: throw IllegalStateException("AES-GCM cipher did not provide an IV")
        require(iv.isNotEmpty() && iv.size <= MAX_IV_LENGTH) { "Invalid GCM IV length: ${iv.size}" }
        val ciphertext = cipher.doFinal(plaintext)
        val output = ByteArray(HEADER_SIZE + iv.size + ciphertext.size)
        output[0] = FORMAT_VERSION
        output[1] = iv.size.toByte()
        iv.copyInto(output, destinationOffset = HEADER_SIZE)
        ciphertext.copyInto(output, destinationOffset = HEADER_SIZE + iv.size)
        return output
    }

    @Synchronized
    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size >= HEADER_SIZE + 2) { "Ciphertext too short" }
        require(ciphertext[0] == FORMAT_VERSION) { "Unsupported ciphertext version: ${ciphertext[0]}" }
        val ivLength = ciphertext[1].toInt() and 0xFF
        require(ivLength in 1..(ciphertext.size - HEADER_SIZE - 1)) { "Invalid IV length: $ivLength" }
        val iv = ciphertext.copyOfRange(HEADER_SIZE, HEADER_SIZE + ivLength)
        val payload = ciphertext.copyOfRange(HEADER_SIZE + ivLength, ciphertext.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, obtainKey(), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(ASSOCIATED_DATA)
        return cipher.doFinal(payload)
    }

    private fun obtainKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        val existing = try {
            keyStore.getKey(keyAlias, null) as? SecretKey
        } catch (_: Exception) {
            null
        }
        if (existing != null) return existing
        if (keyStore.containsAlias(keyAlias)) {
            keyStore.deleteEntry(keyAlias)
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .build(),
        )
        return generator.generateKey()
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
    }
}

/**
 * 单文件加密存储：同步、线程安全、原子替换写入。
 *
 * 读取时解密失败视为数据损坏，删除文件并返回 null（调用方降级为空）；写入失败返回 false，
 * 由调用方保留内存状态，不抛出异常。
 */
internal class EncryptedBlobStore(
    private val file: File,
    private val cipher: SecretCipher,
    private val deleteFile: (File) -> Boolean = { it.delete() },
) {
    private val lock = Any()

    fun read(): ByteArray? = synchronized(lock) {
        if (!file.exists()) return null
        try {
            cipher.decrypt(file.readBytes())
        } catch (_: Exception) {
            deleteQuietly(file)
            null
        }
    }

    fun write(plaintext: ByteArray): Boolean = synchronized(lock) {
        val temp = File(file.parentFile, "${file.name}.tmp")
        try {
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

    fun clear(): Boolean = synchronized(lock) {
        deleteQuietly(File(file.parentFile, "${file.name}.tmp"))
        deleteQuietly(file)
        !file.exists()
    }

    private fun deleteQuietly(target: File): Boolean = try {
        if (target.exists()) deleteFile(target) else true
    } catch (_: Exception) {
        // 清理失败不覆盖主流程；调用方保留 dirty 并在稍后重试。
        false
    }
}
