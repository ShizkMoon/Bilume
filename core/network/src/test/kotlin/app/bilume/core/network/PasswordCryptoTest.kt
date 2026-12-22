package app.bilume.core.network

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import javax.crypto.Cipher
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PasswordCryptoTest {
    private val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val publicKey = keyPair.public as RSAPublicKey
    private val hash = "0123456789abcdef0123456789abcdef"

    private fun pem(type: String, der: ByteArray): String {
        val body = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der)
        return "-----BEGIN $type-----\n$body\n-----END $type-----\n"
    }

    private fun decrypt(cipherText: String): String {
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.DECRYPT_MODE, keyPair.private)
        return String(cipher.doFinal(Base64.getDecoder().decode(cipherText)), Charsets.UTF_8)
    }

    @Test
    fun `encrypts hash plus password with PKCS1 padding and X509 pem`() {
        val password = "p@ss 中文 !#"
        val encrypted = PasswordCrypto.encryptPassword(password, hash, pem("PUBLIC KEY", publicKey.encoded))
        assertTrue(encrypted.isNotEmpty())
        assertTrue(encrypted.none { it.isWhitespace() })
        assertEquals(hash + password, decrypt(encrypted))

        val again = PasswordCrypto.encryptPassword(password, hash, pem("PUBLIC KEY", publicKey.encoded))
        assertTrue(again != encrypted, "PKCS#1 v1.5 加密每次填充随机")
        assertEquals(hash + password, decrypt(again))
    }

    @Test
    fun `supports PKCS1 RSA PUBLIC KEY pem`() {
        val pkcs1 = derSequence(
            positiveInteger(publicKey.modulus),
            positiveInteger(publicKey.publicExponent),
        )
        val encrypted = PasswordCrypto.encryptPassword("secret", hash, pem("RSA PUBLIC KEY", pkcs1))
        assertEquals(hash + "secret", decrypt(encrypted))
    }

    @Test
    fun `supports CRLF pem and leading whitespace`() {
        val pemText = "  \r\n" + pem("PUBLIC KEY", publicKey.encoded).replace("\n", "\r\n") + "\r\n"
        val encrypted = PasswordCrypto.encryptPassword("secret2", hash, pemText)
        assertEquals(hash + "secret2", decrypt(encrypted))
    }

    @Test
    fun `rejects invalid pem input`() {
        assertFailsWith<IllegalArgumentException> { PasswordCrypto.parsePublicKey("not a pem") }
        assertFailsWith<IllegalArgumentException> {
            PasswordCrypto.parsePublicKey("-----BEGIN PUBLIC KEY-----\n-----END PUBLIC KEY-----")
        }
        assertFailsWith<IllegalArgumentException> {
            PasswordCrypto.parsePublicKey("-----BEGIN PUBLIC KEY-----\nAAAA\n-----END PUBLIC KEY-----")
        }
        assertFailsWith<IllegalArgumentException> {
            PasswordCrypto.parsePublicKey("-----BEGIN PUBLIC KEY-----\r\nAAAA\r\n-----END PUBLIC KEY-----".replace("\r\n", "\r"))
        }
    }

    @Test
    fun `encrypted output is standard base64`() {
        val encrypted = PasswordCrypto.encryptPassword("x", hash, pem("PUBLIC KEY", publicKey.encoded))
        assertContentEquals(
            Base64.getDecoder().decode(encrypted),
            Base64.getDecoder().decode(encrypted),
        )
        assertEquals(256, Base64.getDecoder().decode(encrypted).size)
    }

    private fun positiveInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

    private fun derSequence(vararg parts: ByteArray): ByteArray =
        derTag(0x30, parts.fold(ByteArray(0)) { acc, part -> acc + part })

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val length = when {
            content.size < 0x80 -> byteArrayOf(content.size.toByte())
            content.size < 0x100 -> byteArrayOf(0x81.toByte(), content.size.toByte())
            content.size < 0x10000 -> byteArrayOf(
                0x82.toByte(),
                (content.size shr 8).toByte(),
                content.size.toByte(),
            )
            else -> byteArrayOf(
                0x83.toByte(),
                (content.size shr 16).toByte(),
                (content.size shr 8).toByte(),
                content.size.toByte(),
            )
        }
        return byteArrayOf(tag.toByte()) + length + content
    }
}
