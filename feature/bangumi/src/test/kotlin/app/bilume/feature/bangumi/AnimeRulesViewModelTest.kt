package app.bilume.feature.bangumi

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class AnimeRulesViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var endpoint: FakeBangumiEndpoint
    private lateinit var ruleEngine: FakeAnimeRuleEngine
    private lateinit var ruleFetcher: FakeAnimeRuleFetcher
    private lateinit var repository: AnimeRepository

    private val validRuleJson = """
        {
          "name": "测试规则",
          "version": "1.0",
          "author": "tester",
          "baseURL": "https://example.com/",
          "searchURL": "https://example.com/search?q={keyword}",
          "searchList": "div.item",
          "searchName": "div.title",
          "searchResult": "a",
          "chapterResult": "a.chapter"
        }
    """.trimIndent()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        endpoint = FakeBangumiEndpoint()
        ruleEngine = FakeAnimeRuleEngine()
        ruleFetcher = FakeAnimeRuleFetcher()
        repository = testAnimeRepository(
            dispatcher = dispatcher,
            endpoint = endpoint,
            ruleEngine = ruleEngine,
            ruleFetcher = ruleFetcher,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): AnimeRulesViewModel = AnimeRulesViewModel(repository)

    @Test
    fun `starts idle with empty rules and closed sheet`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.rules.isEmpty())
        assertFalse(state.importSheetOpen)
        assertEquals("", state.input)
        assertFalse(state.importing)
        assertNull(state.inputError)
        assertNull(state.message)
    }

    @Test
    fun `open import resets input and closing clears transient state`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.openImport()
        assertTrue(viewModel.uiState.value.importSheetOpen)

        viewModel.onInputChange("https://example.com/rule.json")
        assertEquals("https://example.com/rule.json", viewModel.uiState.value.input)

        viewModel.closeImport()
        val closed = viewModel.uiState.value
        assertFalse(closed.importSheetOpen)
        assertEquals("", closed.input)
        assertNull(closed.inputError)
        assertFalse(closed.importing)
    }

    @Test
    fun `blank input shows error and keeps sheet open without fetching`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.openImport()
        viewModel.onInputChange("   ")

        viewModel.confirmImport()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.importSheetOpen)
        assertFalse(state.importing)
        assertEquals("请粘贴规则链接或 JSON", state.inputError)
        assertTrue(ruleFetcher.fetchCalls.isEmpty())
    }

    @Test
    fun `confirm import shows progress while fetching then keeps sheet open on failure`() = runTest(dispatcher) {
        val gate = CompletableDeferred<AppResult<String>>()
        ruleFetcher.fetchHandler = { gate.await() }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.openImport()
        viewModel.onInputChange("https://example.com/rule.json")

        viewModel.confirmImport()
        runCurrent()

        val importing = viewModel.uiState.value
        assertTrue(importing.importing)
        assertTrue(importing.importSheetOpen)
        assertNull(importing.inputError)
        assertEquals(listOf("https://example.com/rule.json"), ruleFetcher.fetchCalls)

        viewModel.confirmImport()
        runCurrent()
        assertEquals(1, ruleFetcher.fetchCalls.size)

        gate.complete(AppResult.Failure(AppError.Timeout))
        advanceUntilIdle()

        val failed = viewModel.uiState.value
        assertFalse(failed.importing)
        assertTrue(failed.importSheetOpen)
        assertEquals("请求超时，检查网络后重试", failed.inputError)
        assertEquals("https://example.com/rule.json", failed.input)
        assertNull(failed.message)
    }

    @Test
    fun `fetched rule without database reports friendly error and keeps sheet open`() = runTest(dispatcher) {
        ruleFetcher.fetchHandler = { AppResult.Success(validRuleJson) }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.openImport()
        viewModel.onInputChange("https://example.com/rule.json")

        viewModel.confirmImport()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.importing)
        assertTrue(state.importSheetOpen)
        val error = assertNotNull(state.inputError)
        assertEquals("请求失败，请稍后重试", error)
        assertFalse(error.contains("Exception"))
        assertFalse(error.contains("数据库"))
        assertNull(state.message)
    }

    @Test
    fun `invalid rule json reports parsing error`() = runTest(dispatcher) {
        ruleFetcher.fetchHandler = { AppResult.Success("not a rule") }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.openImport()
        viewModel.onInputChange("https://example.com/rule.json")

        viewModel.confirmImport()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.importing)
        assertTrue(state.importSheetOpen)
        val error = assertNotNull(state.inputError)
        assertTrue(error.isNotBlank())
        assertFalse(error.contains("Exception"))
        assertNull(state.message)
    }

    @Test
    fun `toggle failure sets message and clearMessage resets it`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.toggleRule(testAnimeRule(), false)
        advanceUntilIdle()

        val message = assertNotNull(viewModel.uiState.value.message)
        assertEquals("请求失败，请稍后重试", message)

        viewModel.clearMessage()
        assertNull(viewModel.uiState.value.message)
    }

    @Test
    fun `delete failure sets message`() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.deleteRule(testAnimeRule(name = "待删除规则"))
        advanceUntilIdle()

        val message = assertNotNull(viewModel.uiState.value.message)
        assertEquals("请求失败，请稍后重试", message)
        assertTrue(viewModel.uiState.value.rules.isEmpty())
    }

    @Test
    fun `import success transition closes sheet clears input and reports rule name`() {
        val rule = testAnimeRule(name = "新规则")
        val before = AnimeRulesUiState(
            importSheetOpen = true,
            input = validRuleJson,
            importing = true,
            inputError = "旧错误",
        )

        val after = before.importSucceeded(rule)

        assertFalse(after.importSheetOpen)
        assertFalse(after.importing)
        assertEquals("", after.input)
        assertNull(after.inputError)
        assertEquals("已导入 新规则", after.message)
    }

    @Test
    fun `import failure transition keeps input for correction`() {
        val before = AnimeRulesUiState(
            importSheetOpen = true,
            input = "https://example.com/rule.json",
            importing = true,
        )

        val after = before.importFailed("请求超时，检查网络后重试")

        assertTrue(after.importSheetOpen)
        assertFalse(after.importing)
        assertEquals("https://example.com/rule.json", after.input)
        assertEquals("请求超时，检查网络后重试", after.inputError)
        assertNull(after.message)
    }

    @Test
    fun `delete success transition reports removed rule`() {
        val rule = testAnimeRule(name = "旧规则")

        val after = AnimeRulesUiState().deleteSucceeded(rule)

        assertEquals("已删除 旧规则", after.message)
    }

    @Test
    fun `action failure transition sets message only`() {
        val after = AnimeRulesUiState(inputError = "保留").actionFailed("请求失败，请稍后重试")

        assertEquals("请求失败，请稍后重试", after.message)
        assertEquals("保留", after.inputError)
    }
}
