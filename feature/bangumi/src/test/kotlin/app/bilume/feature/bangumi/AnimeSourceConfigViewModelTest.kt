package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.datastore.DandanplayConfig
import app.bilume.core.datastore.EmbyConfig
import app.bilume.core.data.anime.AnimeRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AnimeSourceConfigViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var settings: FakeAnimeSourceSettingsRepository
    private lateinit var emby: FakeEmbyEndpoint
    private lateinit var repository: AnimeRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        settings = FakeAnimeSourceSettingsRepository()
        emby = FakeEmbyEndpoint()
        repository = testAnimeRepository(
            dispatcher = dispatcher,
            settingsRepository = settings,
            embyEndpoint = emby.asEndpoint(),
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): AnimeRulesViewModel = AnimeRulesViewModel(repository)

    @Test
    fun `observed source configs prefill non-secret fields only`() = runTest(dispatcher) {
        settings.setEmbyConfig(
            EmbyConfig(
                baseUrl = "https://emby.example.com",
                apiKey = "stored-key",
                userId = "user-1",
                userName = "客厅",
                serverName = "家庭影院",
            ),
        )
        settings.setDandanplayConfig(DandanplayConfig(appId = "app-1", appSecret = "stored-secret"))
        val viewModel = createViewModel()

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.embyConfigured)
        assertEquals("https://emby.example.com", state.embyBaseUrl)
        assertEquals("", state.embyApiKey)
        assertFalse(state.embyApiKeyVisible)
        assertTrue(state.dandanplayConfigured)
        assertEquals("app-1", state.dandanplayAppId)
        assertEquals("", state.dandanplayAppSecret)
        assertFalse(state.dandanplaySecretVisible)
        assertNull(state.embyError)
        assertNull(state.dandanplayError)
    }

    @Test
    fun `emby save tests connection shows progress then clears api key`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        settings.saveEmbyGate = gate
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onEmbyBaseUrlChange("  emby.example.com  ")
        viewModel.onEmbyApiKeyChange("  secret-key  ")
        assertNull(viewModel.uiState.value.embyError)

        viewModel.saveEmby()
        runCurrent()

        val saving = viewModel.uiState.value
        assertTrue(saving.embySaving)
        assertNull(saving.embyError)
        assertEquals(listOf("https://emby.example.com" to "secret-key"), emby.connectionCalls)

        viewModel.saveEmby()
        runCurrent()
        assertEquals(1, emby.connectionCalls.size)

        gate.complete(Unit)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.embySaving)
        assertTrue(state.embyConfigured)
        assertEquals("https://emby.example.com", state.embyConfig?.baseUrl)
        assertEquals("客厅", state.embyConfig?.userName)
        assertEquals("家庭影院", state.embyConfig?.serverName)
        assertEquals("", state.embyApiKey)
        assertNull(state.embyError)
        assertEquals("已保存 Emby 源", state.message)
        val stored = assertNotNull(settings.embyConfig.first())
        assertEquals("secret-key", stored.apiKey)
        assertEquals("user-1", stored.userId)
    }

    @Test
    fun `emby save validates fields without touching endpoint`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.saveEmby()
        assertEquals("Emby 服务器地址不能为空", viewModel.uiState.value.embyError)
        assertFalse(viewModel.uiState.value.embySaving)

        viewModel.onEmbyBaseUrlChange("ftp://emby.local")
        viewModel.saveEmby()
        assertEquals("Emby 服务器地址无效，仅支持 http 或 https 地址", viewModel.uiState.value.embyError)

        viewModel.onEmbyBaseUrlChange("emby.local")
        viewModel.saveEmby()
        assertEquals("Emby API Key 不能为空", viewModel.uiState.value.embyError)
        assertTrue(emby.connectionCalls.isEmpty())
        assertNull(settings.embyConfig.first())
    }

    @Test
    fun `emby connection failure keeps old config and entered key with AppError copy`() = runTest(dispatcher) {
        settings.setEmbyConfig(
            EmbyConfig(
                baseUrl = "https://old.example.com",
                apiKey = "old-key",
                userId = "user-old",
                userName = "旧用户",
                serverName = "旧服务器",
            ),
        )
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals("旧服务器", viewModel.uiState.value.embyConfig?.serverName)

        viewModel.onEmbyBaseUrlChange("new.example.com")
        viewModel.onEmbyApiKeyChange("new-key")
        emby.connectionHandler = { _, _ -> AppResult.Failure(AppError.Timeout) }

        viewModel.saveEmby()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.embySaving)
        assertEquals("请求超时，检查网络后重试", state.embyError)
        assertEquals("new-key", state.embyApiKey)
        assertEquals("new.example.com", state.embyBaseUrl)
        assertEquals("旧服务器", state.embyConfig?.serverName)
        assertNull(state.message)
        assertEquals("old-key", settings.embyConfig.first()?.apiKey)
    }

    @Test
    fun `emby save reports generic repository failure without leaking exception text`() = runTest(dispatcher) {
        settings.failSourceConfigSave = true
        emby.connectionHandler = { _, _ ->
            AppResult.Failure(AppError.Unknown(IllegalStateException("socket exploded for secret-key")))
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onEmbyBaseUrlChange("emby.example.com")
        viewModel.onEmbyApiKeyChange("secret-key")

        viewModel.saveEmby()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("请求失败，请稍后重试", state.embyError)
        assertFalse(state.embyError.orEmpty().contains("secret-key"))
        assertEquals("secret-key", state.embyApiKey)
        assertFalse(state.embyConfigured)
    }

    @Test
    fun `emby clear removes persisted config and resets form`() = runTest(dispatcher) {
        settings.setEmbyConfig(
            EmbyConfig(baseUrl = "https://emby.example.com", apiKey = "key", userId = "user-1"),
        )
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.clearEmby()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.embyClearing)
        assertFalse(state.embyConfigured)
        assertNull(state.embyConfig)
        assertEquals("", state.embyBaseUrl)
        assertEquals("", state.embyApiKey)
        assertEquals("已清除 Emby 配置", state.message)
        assertNull(settings.embyConfig.first())
    }

    @Test
    fun `emby clear failure keeps config and reports message`() = runTest(dispatcher) {
        settings.setEmbyConfig(
            EmbyConfig(baseUrl = "https://emby.example.com", apiKey = "key", userId = "user-1"),
        )
        settings.failSourceConfigSave = true
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.clearEmby()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.embyConfigured)
        assertEquals("请求失败，请稍后重试", state.message)
        assertNotNull(settings.embyConfig.first())
    }

    @Test
    fun `dandanplay save trims credentials enables source and never echoes secret`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onDandanplayAppIdChange("  app-1  ")
        viewModel.onDandanplayAppSecretChange("  top-secret  ")

        viewModel.saveDandanplay()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.dandanplaySaving)
        assertTrue(state.dandanplayConfigured)
        assertEquals("app-1", state.dandanplayConfig?.appId)
        assertEquals(true, state.dandanplayConfig?.enabled)
        assertEquals("", state.dandanplayAppSecret)
        assertEquals("已保存并启用弹弹play 弹幕", state.message)
        assertNull(state.dandanplayError)
        assertFalse(state.message.orEmpty().contains("top-secret"))
        val stored = assertNotNull(settings.dandanplayConfig.first())
        assertEquals("app-1", stored.appId)
        assertEquals("top-secret", stored.appSecret)
        assertTrue(stored.enabled)
    }

    @Test
    fun `dandanplay save validates fields and keeps secret on failure`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.saveDandanplay()
        assertEquals("弹弹play AppId 不能为空", viewModel.uiState.value.dandanplayError)

        viewModel.onDandanplayAppIdChange("app-1")
        viewModel.saveDandanplay()
        assertEquals("弹弹play AppSecret 不能为空", viewModel.uiState.value.dandanplayError)
        assertEquals("", viewModel.uiState.value.dandanplayAppSecret)

        viewModel.onDandanplayAppSecretChange("top-secret")
        settings.failSourceConfigSave = true
        viewModel.saveDandanplay()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.dandanplaySaving)
        assertEquals("请求失败，请稍后重试", state.dandanplayError)
        assertEquals("top-secret", state.dandanplayAppSecret)
        assertNull(state.message)
        assertFalse(state.dandanplayConfigured)
        assertNull(settings.dandanplayConfig.first())
    }

    @Test
    fun `dandanplay toggle persists enabled state and clear removes credentials`() = runTest(dispatcher) {
        settings.setDandanplayConfig(DandanplayConfig(appId = "app-1", appSecret = "secret", enabled = true))
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setDandanplayEnabled(false)
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.value.dandanplayConfig?.enabled)
        assertEquals("已停用弹弹play 弹幕", viewModel.uiState.value.message)
        assertEquals(false, settings.dandanplayConfig.first()?.enabled)

        viewModel.setDandanplayEnabled(true)
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.value.dandanplayConfig?.enabled)
        assertEquals("已启用弹弹play 弹幕", viewModel.uiState.value.message)
        assertEquals(true, settings.dandanplayConfig.first()?.enabled)

        viewModel.clearDandanplay()
        advanceUntilIdle()
        val state = viewModel.uiState.value
        assertFalse(state.dandanplayConfigured)
        assertNull(state.dandanplayConfig)
        assertEquals("", state.dandanplayAppId)
        assertEquals("", state.dandanplayAppSecret)
        assertEquals("已清除弹弹play 配置", state.message)
        assertNull(settings.dandanplayConfig.first())
    }

    @Test
    fun `dandanplay toggle without config reports generic failure`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setDandanplayEnabled(true)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.dandanplayConfig)
        assertEquals("请求失败，请稍后重试", viewModel.uiState.value.message)
        assertFalse(viewModel.uiState.value.dandanplayToggling)
    }

    @Test
    fun `secret visibility toggles do not alter stored values`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onEmbyApiKeyChange("key-1")
        viewModel.onDandanplayAppSecretChange("secret-1")
        viewModel.toggleEmbyApiKeyVisible()
        viewModel.toggleDandanplaySecretVisible()

        val shown = viewModel.uiState.value
        assertTrue(shown.embyApiKeyVisible)
        assertTrue(shown.dandanplaySecretVisible)
        assertEquals("key-1", shown.embyApiKey)
        assertEquals("secret-1", shown.dandanplayAppSecret)

        viewModel.toggleEmbyApiKeyVisible()
        viewModel.toggleDandanplaySecretVisible()
        assertFalse(viewModel.uiState.value.embyApiKeyVisible)
        assertFalse(viewModel.uiState.value.dandanplaySecretVisible)
    }
}
