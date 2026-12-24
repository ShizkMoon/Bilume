package app.bilume.feature.bangumi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.AnimeRule
import app.bilume.core.data.anime.DandanplaySourceConfigSummary
import app.bilume.core.data.anime.EmbySourceConfigSummary
import app.bilume.core.datastore.AnimeSourceConfigRules
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 播放源与弹幕配置页状态。 */
data class AnimeRulesUiState(
    val rules: List<AnimeRule> = emptyList(),
    val importSheetOpen: Boolean = false,
    val input: String = "",
    val importing: Boolean = false,
    val inputError: String? = null,
    val message: String? = null,
    val embyConfig: EmbySourceConfigSummary? = null,
    val embyBaseUrl: String = "",
    val embyApiKey: String = "",
    val embyApiKeyVisible: Boolean = false,
    val embySaving: Boolean = false,
    val embyClearing: Boolean = false,
    val embyError: String? = null,
    val dandanplayConfig: DandanplaySourceConfigSummary? = null,
    val dandanplayAppId: String = "",
    val dandanplayAppSecret: String = "",
    val dandanplaySecretVisible: Boolean = false,
    val dandanplaySaving: Boolean = false,
    val dandanplayToggling: Boolean = false,
    val dandanplayClearing: Boolean = false,
    val dandanplayError: String? = null,
) {
    val embyConfigured: Boolean get() = embyConfig?.configured == true

    val dandanplayConfigured: Boolean get() = dandanplayConfig?.configured == true
}

/** 规则页一次性状态迁移，供 ViewModel 与单元测试共用。 */
internal fun AnimeRulesUiState.importSucceeded(rule: AnimeRule): AnimeRulesUiState = copy(
    importing = false,
    importSheetOpen = false,
    input = "",
    inputError = null,
    message = "已导入 ${rule.name}",
)

internal fun AnimeRulesUiState.importFailed(message: String): AnimeRulesUiState = copy(
    importing = false,
    inputError = message,
)

internal fun AnimeRulesUiState.deleteSucceeded(rule: AnimeRule): AnimeRulesUiState =
    copy(message = "已删除 ${rule.name}")

internal fun AnimeRulesUiState.actionFailed(message: String): AnimeRulesUiState =
    copy(message = message)

internal fun AnimeRulesUiState.embySaved(config: EmbySourceConfigSummary): AnimeRulesUiState = copy(
    embySaving = false,
    embyConfig = config,
    embyApiKey = "",
    embyError = null,
    message = "已保存 Emby 源",
)

internal fun AnimeRulesUiState.embySaveFailed(message: String): AnimeRulesUiState = copy(
    embySaving = false,
    embyError = message,
)

internal fun AnimeRulesUiState.embyCleared(): AnimeRulesUiState = copy(
    embyClearing = false,
    embyConfig = null,
    embyBaseUrl = "",
    embyApiKey = "",
    embyError = null,
    message = "已清除 Emby 配置",
)

internal fun AnimeRulesUiState.dandanplaySaved(
    config: DandanplaySourceConfigSummary,
): AnimeRulesUiState = copy(
    dandanplaySaving = false,
    dandanplayConfig = config,
    dandanplayAppSecret = "",
    dandanplayError = null,
    message = "已保存并启用弹弹play 弹幕",
)

internal fun AnimeRulesUiState.dandanplaySaveFailed(message: String): AnimeRulesUiState = copy(
    dandanplaySaving = false,
    dandanplayError = message,
)

internal fun AnimeRulesUiState.dandanplayToggled(
    config: DandanplaySourceConfigSummary,
): AnimeRulesUiState = copy(
    dandanplayToggling = false,
    dandanplayConfig = config,
    message = if (config.enabled) "已启用弹弹play 弹幕" else "已停用弹弹play 弹幕",
)

internal fun AnimeRulesUiState.dandanplayCleared(): AnimeRulesUiState = copy(
    dandanplayClearing = false,
    dandanplayConfig = null,
    dandanplayAppId = "",
    dandanplayAppSecret = "",
    dandanplayError = null,
    message = "已清除弹弹play 配置",
)

/**
 * 播放源与弹幕配置页状态持有者。
 *
 * - Kazumi 规则来自 [AnimeRepository.observeRules]；导入在弹层内完成，失败留在弹层显示错误，
 *   成功关闭弹层并通过一次性消息提示；
 * - Emby 与弹弹play 配置来自各自的观察流，凭证只存在于输入态，保存成功后立即清空输入；
 *   保存失败时保留输入以便重试，错误文案来自 [app.bilume.core.common.AppError]。
 */
class AnimeRulesViewModel(
    private val repository: AnimeRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AnimeRulesUiState())
    val uiState: StateFlow<AnimeRulesUiState> = _uiState.asStateFlow()

    private var importJob: Job? = null
    private var embySaveJob: Job? = null
    private var embyClearJob: Job? = null
    private var dandanplaySaveJob: Job? = null
    private var dandanplayToggleJob: Job? = null
    private var dandanplayClearJob: Job? = null
    private val toggleJobs = mutableMapOf<String, Job>()
    private val deleteJobs = mutableMapOf<String, Job>()

    init {
        viewModelScope.launch {
            repository.observeRules()
                .catch { }
                .collect { rules ->
                    _uiState.update { it.copy(rules = rules) }
                }
        }
        viewModelScope.launch {
            repository.observeEmbyConfig()
                .catch { }
                .collect { config ->
                    _uiState.update { state ->
                        state.copy(
                            embyConfig = config,
                            embyBaseUrl = state.embyBaseUrl.ifBlank { config?.baseUrl.orEmpty() },
                        )
                    }
                }
        }
        viewModelScope.launch {
            repository.observeDandanplayConfig()
                .catch { }
                .collect { config ->
                    _uiState.update { state ->
                        state.copy(
                            dandanplayConfig = config,
                            dandanplayAppId = state.dandanplayAppId.ifBlank { config?.appId.orEmpty() },
                        )
                    }
                }
        }
    }

    fun openImport() {
        _uiState.update {
            it.copy(
                importSheetOpen = true,
                input = "",
                inputError = null,
            )
        }
    }

    fun closeImport() {
        importJob?.cancel()
        importJob = null
        _uiState.update {
            it.copy(
                importSheetOpen = false,
                input = "",
                importing = false,
                inputError = null,
            )
        }
    }

    fun onInputChange(input: String) {
        _uiState.update { it.copy(input = input, inputError = null) }
    }

    fun confirmImport() {
        if (_uiState.value.importing) return
        val input = _uiState.value.input.trim()
        if (input.isEmpty()) {
            _uiState.update { it.copy(inputError = "请粘贴规则链接或 JSON") }
            return
        }
        importJob?.cancel()
        _uiState.update { it.copy(importing = true, inputError = null) }
        importJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.importRule(input) }) {
                is AppResult.Success -> {
                    _uiState.update { it.importSucceeded(result.value) }
                }

                is AppResult.Failure -> {
                    val message = result.error.toAnimeMessage()
                    _uiState.update { it.importFailed(message) }
                }
            }
        }
    }

    fun toggleRule(rule: AnimeRule, enabled: Boolean) {
        toggleJobs[rule.id]?.cancel()
        toggleJobs[rule.id] = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.setRuleEnabled(rule.id, enabled) }) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> {
                    val message = result.error.toAnimeMessage()
                    _uiState.update { it.actionFailed(message) }
                }
            }
        }
    }

    fun deleteRule(rule: AnimeRule) {
        deleteJobs[rule.id]?.cancel()
        deleteJobs[rule.id] = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.deleteRule(rule.id) }) {
                is AppResult.Success -> {
                    _uiState.update { it.deleteSucceeded(rule) }
                }

                is AppResult.Failure -> {
                    val message = result.error.toAnimeMessage()
                    _uiState.update { it.actionFailed(message) }
                }
            }
        }
    }

    fun onEmbyBaseUrlChange(value: String) {
        _uiState.update { it.copy(embyBaseUrl = value, embyError = null) }
    }

    fun onEmbyApiKeyChange(value: String) {
        _uiState.update { it.copy(embyApiKey = value, embyError = null) }
    }

    fun toggleEmbyApiKeyVisible() {
        _uiState.update { it.copy(embyApiKeyVisible = !it.embyApiKeyVisible) }
    }

    /** 保存前由仓库测试连接；成功后清空 API Key 输入，失败保留输入并显示仓库错误文案。 */
    fun saveEmby() {
        if (_uiState.value.embySaving) return
        val baseUrl = _uiState.value.embyBaseUrl.trim()
        val apiKey = _uiState.value.embyApiKey.trim()
        val validation = AnimeSourceConfigRules.validateEmby(baseUrl, apiKey)
        if (validation != null) {
            _uiState.update { it.copy(embyError = validation) }
            return
        }
        embySaveJob?.cancel()
        _uiState.update { it.copy(embySaving = true, embyError = null) }
        embySaveJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.saveEmbyConfig(baseUrl, apiKey) }) {
                is AppResult.Success -> {
                    _uiState.update { it.embySaved(result.value) }
                }

                is AppResult.Failure -> {
                    val message = result.error.toAnimeMessage()
                    _uiState.update { it.embySaveFailed(message) }
                }
            }
        }
    }

    fun clearEmby() {
        if (_uiState.value.embyClearing) return
        embyClearJob?.cancel()
        _uiState.update { it.copy(embyClearing = true, embyError = null) }
        embyClearJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.clearEmbyConfig() }) {
                is AppResult.Success -> {
                    _uiState.update { it.embyCleared() }
                }

                is AppResult.Failure -> {
                    val message = result.error.toAnimeMessage()
                    _uiState.update {
                        it.copy(
                            embyClearing = false,
                            embyError = message,
                            message = message,
                        )
                    }
                }
            }
        }
    }

    fun onDandanplayAppIdChange(value: String) {
        _uiState.update { it.copy(dandanplayAppId = value, dandanplayError = null) }
    }

    fun onDandanplayAppSecretChange(value: String) {
        _uiState.update { it.copy(dandanplayAppSecret = value, dandanplayError = null) }
    }

    fun toggleDandanplaySecretVisible() {
        _uiState.update { it.copy(dandanplaySecretVisible = !it.dandanplaySecretVisible) }
    }

    /** 保存并启用弹弹play 弹幕；成功后清空 AppSecret 输入，不在界面回显。 */
    fun saveDandanplay() {
        if (_uiState.value.dandanplaySaving) return
        val appId = _uiState.value.dandanplayAppId.trim()
        val appSecret = _uiState.value.dandanplayAppSecret.trim()
        val validation = AnimeSourceConfigRules.validateDandanplay(appId, appSecret)
        if (validation != null) {
            _uiState.update { it.copy(dandanplayError = validation) }
            return
        }
        dandanplaySaveJob?.cancel()
        _uiState.update { it.copy(dandanplaySaving = true, dandanplayError = null) }
        dandanplaySaveJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.saveDandanplayConfig(appId, appSecret) }) {
                is AppResult.Success -> {
                    _uiState.update { it.dandanplaySaved(result.value) }
                }

                is AppResult.Failure -> {
                    val message = result.error.toAnimeMessage()
                    _uiState.update { it.dandanplaySaveFailed(message) }
                }
            }
        }
    }

    fun setDandanplayEnabled(enabled: Boolean) {
        if (_uiState.value.dandanplayToggling) return
        dandanplayToggleJob?.cancel()
        _uiState.update { it.copy(dandanplayToggling = true, dandanplayError = null) }
        dandanplayToggleJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.setDandanplayEnabled(enabled) }) {
                is AppResult.Success -> {
                    _uiState.update { it.dandanplayToggled(result.value) }
                }

                is AppResult.Failure -> {
                    val message = result.error.toAnimeMessage()
                    _uiState.update {
                        it.copy(
                            dandanplayToggling = false,
                            message = message,
                        )
                    }
                }
            }
        }
    }

    fun clearDandanplay() {
        if (_uiState.value.dandanplayClearing) return
        dandanplayClearJob?.cancel()
        _uiState.update { it.copy(dandanplayClearing = true, dandanplayError = null) }
        dandanplayClearJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.clearDandanplayConfig() }) {
                is AppResult.Success -> {
                    _uiState.update { it.dandanplayCleared() }
                }

                is AppResult.Failure -> {
                    val message = result.error.toAnimeMessage()
                    _uiState.update {
                        it.copy(
                            dandanplayClearing = false,
                            message = message,
                        )
                    }
                }
            }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    companion object {
        fun factory(repository: AnimeRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { AnimeRulesViewModel(repository) }
        }
    }
}
