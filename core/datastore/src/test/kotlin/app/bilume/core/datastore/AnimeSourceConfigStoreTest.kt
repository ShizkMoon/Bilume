package app.bilume.core.datastore

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AnimeSourceConfigStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun emby() = EmbyConfig(
        baseUrl = "http://192.168.1.10:8096",
        apiKey = "emby-secret-key",
        userId = "user-1",
        userName = "客厅用户",
        serverName = "家庭影院",
    )

    private fun dandanplay() = DandanplayConfig(
        appId = "app-id-1",
        appSecret = "dandanplay-secret",
        enabled = false,
    )

    private fun store(file: File, cipher: SecretCipher = FakeSecretCipher()) =
        EncryptedAnimeSourceConfigStore(
            embyFile = File(file, EncryptedAnimeSourceConfigStore.FILE_EMBY),
            dandanplayFile = File(file, EncryptedAnimeSourceConfigStore.FILE_DANDANPLAY),
            cipher = cipher,
        )

    @Test
    fun normalizeBaseUrl_addsSchemeAndTrimsTrailingSlash() {
        assertEquals("https://emby.example.com", AnimeSourceConfigRules.normalizeBaseUrl("emby.example.com/"))
        assertEquals(
            "http://192.168.1.10:8096/prefix",
            AnimeSourceConfigRules.normalizeBaseUrl("  http://192.168.1.10:8096/prefix/?q=1#frag  "),
        )
        assertEquals(
            "https://emby.example.com/emby",
            AnimeSourceConfigRules.normalizeBaseUrl("HTTPS://emby.example.com/emby/"),
        )
    }

    @Test
    fun normalizeBaseUrl_rejectsNonHttpAndMalformedValues() {
        assertNull(AnimeSourceConfigRules.normalizeBaseUrl("   "))
        assertNull(AnimeSourceConfigRules.normalizeBaseUrl("ftp://emby.example.com"))
        assertNull(AnimeSourceConfigRules.normalizeBaseUrl("file:///tmp/emby"))
        assertNull(AnimeSourceConfigRules.normalizeBaseUrl("http://"))
        assertNull(AnimeSourceConfigRules.normalizeBaseUrl("http://user:pass@emby.example.com"))
        assertNull(AnimeSourceConfigRules.normalizeBaseUrl("emby example.com"))
    }

    @Test
    fun validateConfigs_returnsChineseMessagesForMissingFields() {
        assertEquals("Emby 服务器地址不能为空", AnimeSourceConfigRules.validateEmby(" ", "key"))
        assertEquals(
            "Emby 服务器地址无效，仅支持 http 或 https 地址",
            AnimeSourceConfigRules.validateEmby("ftp://host", "key"),
        )
        assertEquals("Emby API Key 不能为空", AnimeSourceConfigRules.validateEmby("https://host", " "))
        assertNull(AnimeSourceConfigRules.validateEmby("http://192.168.1.2:8096", "key"))

        assertEquals("弹弹play AppId 不能为空", AnimeSourceConfigRules.validateDandanplay("", "secret"))
        assertEquals("弹弹play AppSecret 不能为空", AnimeSourceConfigRules.validateDandanplay("app", " "))
        assertNull(AnimeSourceConfigRules.validateDandanplay("app", "secret"))
    }

    @Test
    fun encryptedStore_persistsBothConfigsWithoutPlaintextSecrets() {
        val dir = tempFolder.newFolder()
        val expectedEmby = emby()
        val expectedDandanplay = dandanplay()
        assertTrue(store(dir).writeEmby(expectedEmby))
        assertTrue(store(dir).writeDandanplay(expectedDandanplay))

        assertEquals(expectedEmby, store(dir).readEmby())
        assertEquals(expectedDandanplay, store(dir).readDandanplay())

        val embyRaw = String(
            File(dir, EncryptedAnimeSourceConfigStore.FILE_EMBY).readBytes(),
            Charsets.ISO_8859_1,
        )
        val dandanplayRaw = String(
            File(dir, EncryptedAnimeSourceConfigStore.FILE_DANDANPLAY).readBytes(),
            Charsets.ISO_8859_1,
        )
        assertFalse(embyRaw.contains("emby-secret-key"))
        assertFalse(embyRaw.contains("user-1"))
        assertFalse(dandanplayRaw.contains("dandanplay-secret"))
        assertFalse(dandanplayRaw.contains("app-id-1"))
    }

    @Test
    fun encryptedStore_failedWriteKeepsPreviousValue() {
        val dir = tempFolder.newFolder()
        val cipher = FakeSecretCipher()
        val store = store(dir, cipher)
        val original = emby()
        assertTrue(store.writeEmby(original))
        val dandanOriginal = dandanplay()
        assertTrue(store.writeDandanplay(dandanOriginal))

        cipher.failEncrypt = true

        assertFalse(store.writeEmby(original.copy(apiKey = "new-secret")))
        assertFalse(store.writeDandanplay(dandanOriginal.copy(appSecret = "new-secret")))
        assertEquals(original, store(dir).readEmby())
        assertEquals(dandanOriginal, store(dir).readDandanplay())
    }

    @Test
    fun encryptedStore_corruptOrUndecryptablePayloadReturnsNullAndRemovesFile() {
        val dir = tempFolder.newFolder()
        val store = store(dir)
        assertTrue(store.writeEmby(emby()))
        val embyFile = File(dir, EncryptedAnimeSourceConfigStore.FILE_EMBY)
        assertTrue(embyFile.exists())

        val broken = store(dir, FakeSecretCipher().apply { failDecrypt = true })

        assertNull(broken.readEmby())
        assertFalse(embyFile.exists())
    }

    @Test
    fun encryptedStore_clearRemovesOnlyTargetFile() {
        val dir = tempFolder.newFolder()
        val store = store(dir)
        assertTrue(store.writeEmby(emby()))
        assertTrue(store.writeDandanplay(dandanplay()))

        assertTrue(store.writeEmby(null))

        assertNull(store.readEmby())
        assertEquals(dandanplay(), store.readDandanplay())
        assertFalse(File(dir, EncryptedAnimeSourceConfigStore.FILE_EMBY).exists())
        assertTrue(store.writeDandanplay(null))
        assertNull(store.readDandanplay())
        assertFalse(File(dir, EncryptedAnimeSourceConfigStore.FILE_DANDANPLAY).exists())
    }

    @Test
    fun codec_invalidOrIncompletePayloadReturnsNull() {
        assertNull(EmbyConfigCodec.decode("not-json"))
        assertNull(EmbyConfigCodec.decode("""{"baseUrl":"https://host"}"""))
        assertNull(DandanplayConfigCodec.decode("[]"))
        assertNull(DandanplayConfigCodec.decode("""{"appId":"app","appSecret":" "}"""))
        assertEquals(
            DandanplayConfig(appId = "app", appSecret = "secret", enabled = true),
            DandanplayConfigCodec.decode("""{"appId":"app","appSecret":"secret"}"""),
        )
    }
}
