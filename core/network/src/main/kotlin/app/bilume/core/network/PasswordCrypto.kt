package app.bilume.core.network

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

/**
 * 密码登录 RSA 加密（docs/research-2026-12-22/login-pgc.md §1）。
 *
 * `password = Base64(RSA/ECB/PKCS1Padding(hash + 明文密码))`，JVM 标准实现，不依赖 Android Base64。
 * 所有密码与加密中间值只在内存中处理，不写日志。
 */
object PasswordCrypto {
    private const val RSA_TRANSFORMATION = "RSA/ECB/PKCS1Padding"

    fun encryptPassword(password: String, hash: String, publicKeyPem: String): String {
        val publicKey = parsePublicKey(publicKeyPem)
        val cipher = Cipher.getInstance(RSA_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val encrypted = cipher.doFinal((hash + password).toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(encrypted)
    }

    /**
     * 解析 PEM 公钥，支持 X.509 SubjectPublicKeyInfo（`BEGIN PUBLIC KEY`）
     * 与 PKCS#1（`BEGIN RSA PUBLIC KEY`）。
     */
    fun parsePublicKey(pem: String): PublicKey {
        val normalized = pem.trim().replace("\r", "")
        val beginIndex = normalized.indexOf("-----BEGIN ")
        val endIndex = normalized.indexOf("-----END ")
        require(beginIndex >= 0 && endIndex > beginIndex) { "无效的 PEM 公钥" }
        val headerEnd = normalized.indexOf('\n', beginIndex)
        require(headerEnd in (beginIndex + 1) until endIndex) { "无效的 PEM 公钥" }
        val header = normalized.substring(beginIndex, headerEnd).trim('-').trim()
        val body = normalized.substring(headerEnd + 1, endIndex).filterNot { it.isWhitespace() }
        require(body.isNotEmpty()) { "PEM 公钥内容为空" }
        val der = try {
            Base64.getDecoder().decode(body)
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("PEM 公钥 Base64 无效", error)
        }
        val algorithm = when {
            header.contains("RSA PUBLIC KEY") -> "PKCS#1"
            else -> "X.509"
        }
        val x509 = if (algorithm == "PKCS#1") wrapPkcs1InSpki(der) else der
        return try {
            KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(x509))
        } catch (error: GeneralSecurityException) {
            throw IllegalArgumentException("PEM 公钥 DER 无效", error)
        }
    }

    private fun wrapPkcs1InSpki(pkcs1: ByteArray): ByteArray {
        // AlgorithmIdentifier: SEQUENCE { OID rsaEncryption, NULL }
        val algorithmIdentifier = byteArrayOf(
            0x30, 0x0D, 0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(),
            0xF7.toByte(), 0x0D, 0x01, 0x01, 0x01, 0x05, 0x00,
        )
        val bitStringContentLength = pkcs1.size + 1
        val bitString = byteArrayOf(0x03) + derLength(bitStringContentLength) +
            byteArrayOf(0x00) + pkcs1
        val content = algorithmIdentifier + bitString
        return byteArrayOf(0x30) + derLength(content.size) + content
    }

    private fun derLength(length: Int): ByteArray = when {
        length < 0x80 -> byteArrayOf(length.toByte())
        length < 0x100 -> byteArrayOf(0x81.toByte(), length.toByte())
        length < 0x10000 -> byteArrayOf(0x82.toByte(), (length shr 8).toByte(), length.toByte())
        else -> byteArrayOf(0x83.toByte(), (length shr 16).toByte(), (length shr 8).toByte(), length.toByte())
    }
}
