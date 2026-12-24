package app.bilume.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DataStoreSettingsRepositorySourceConfigTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var cipher: FakeSecretCipher
    private lateinit var configDir: File
    private lateinit var repository: DataStoreSettingsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { File(tempFolder.newFolder(), "settings.preferences_pb") },
        )
        cipher = FakeSecretCipher()
        configDir = tempFolder.newFolder()
        repository = newRepository()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun newRepository(): DataStoreSettingsRepository =
        DataStoreSettingsRepository.create(
            dataStore = dataStore,
            animeSourceConfigStore = EncryptedAnimeSourceConfigStore(
                embyFile = File(configDir, EncryptedAnimeSourceConfigStore.FILE_EMBY),
                dandanplayFile = File(configDir, EncryptedAnimeSourceConfigStore.FILE_DANDANPLAY),
                cipher = cipher,
            ),
        )

    private val emby = EmbyConfig(
        baseUrl = "http://192.168.1.10:8096",
        apiKey = "emby-key",
        userId = "u-1",
        userName = "用户",
        serverName = "家里",
    )
    private val dandanplay = DandanplayConfig(
        appId = "app-1",
        appSecret = "secret-1",
        enabled = true,
    )

    @Test
    fun configFlows_defaultToNullAndEmitSavedValues() = runBlocking {
        assertNull(repository.embyConfig.first())
        assertNull(repository.dandanplayConfig.first())

        assertTrue(repository.saveEmbyConfig(emby))
        assertTrue(repository.saveDandanplayConfig(dandanplay))

        assertEquals(emby, repository.embyConfig.first())
        assertEquals(dandanplay, repository.dandanplayConfig.first())

        assertTrue(repository.saveEmbyConfig(null))
        assertTrue(repository.saveDandanplayConfig(null))
        assertNull(repository.embyConfig.first())
        assertNull(repository.dandanplayConfig.first())
    }

    @Test
    fun savedConfigsSurviveRepositoryRecreation() = runBlocking {
        assertTrue(repository.saveEmbyConfig(emby))
        assertTrue(repository.saveDandanplayConfig(dandanplay))

        val recreated = newRepository()

        assertEquals(emby, recreated.embyConfig.first())
        assertEquals(dandanplay, recreated.dandanplayConfig.first())
    }

    @Test
    fun saveEmbyConfig_normalizesUrlAndRejectsInvalidValues() = runBlocking {
        assertTrue(repository.saveEmbyConfig(emby.copy(baseUrl = "http://192.168.1.10:8096/")))

        val stored = repository.embyConfig.first()
        assertEquals("http://192.168.1.10:8096", stored?.baseUrl)

        assertFalse(repository.saveEmbyConfig(emby.copy(baseUrl = "ftp://host")))
        assertFalse(repository.saveEmbyConfig(emby.copy(apiKey = " ")))
        // 校验失败不覆盖既有配置。
        assertEquals("http://192.168.1.10:8096", repository.embyConfig.first()?.baseUrl)
        assertEquals("emby-key", repository.embyConfig.first()?.apiKey)
    }

    @Test
    fun saveDandanplayConfig_rejectsBlankFieldsWithoutOverwriting() = runBlocking {
        assertTrue(repository.saveDandanplayConfig(dandanplay))

        assertFalse(repository.saveDandanplayConfig(dandanplay.copy(appId = " ")))
        assertFalse(repository.saveDandanplayConfig(dandanplay.copy(appSecret = "")))

        assertEquals(dandanplay, repository.dandanplayConfig.first())
    }

    @Test
    fun writeFailureLeavesFlowAndDiskOnPreviousConfig() = runBlocking {
        assertTrue(repository.saveEmbyConfig(emby))
        assertTrue(repository.saveDandanplayConfig(dandanplay))
        cipher.failEncrypt = true

        assertFalse(repository.saveEmbyConfig(emby.copy(apiKey = "new-key")))
        assertFalse(repository.saveDandanplayConfig(dandanplay.copy(appSecret = "new-secret")))

        assertEquals(emby, repository.embyConfig.first())
        assertEquals(dandanplay, repository.dandanplayConfig.first())
        assertEquals(emby, newRepository().embyConfig.first())
        assertEquals(dandanplay, newRepository().dandanplayConfig.first())
    }

    @Test
    fun repositoryWithoutConfigStore_reportsSaveFailureAndNullFlow() = runBlocking {
        val plain = DataStoreSettingsRepository.create(dataStore)

        assertNull(plain.embyConfig.first())
        assertNull(plain.dandanplayConfig.first())
        assertFalse(plain.saveEmbyConfig(emby))
        assertFalse(plain.saveDandanplayConfig(dandanplay))
    }
}
