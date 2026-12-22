package app.bilume.core.datastore

/**
 * 可切换故障的确定性替身：XOR 足以保证落盘字节不含明文，同时不依赖 Android Keystore。
 */
internal class FakeSecretCipher(
    private val mask: Int = 0x5A,
) : SecretCipher {
    var failEncrypt: Boolean = false
    var failDecrypt: Boolean = false
    var encryptCalls: Int = 0
        private set
    var decryptCalls: Int = 0
        private set

    override fun encrypt(plaintext: ByteArray): ByteArray {
        if (failEncrypt) throw IllegalStateException("encrypt failed")
        encryptCalls++
        return ByteArray(plaintext.size) { index -> (plaintext[index].toInt() xor mask).toByte() }
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        if (failDecrypt) throw IllegalStateException("decrypt failed")
        decryptCalls++
        return ByteArray(ciphertext.size) { index -> (ciphertext[index].toInt() xor mask).toByte() }
    }
}
