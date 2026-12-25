package app.bilume.feature.bangumi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppResult
import app.bilume.core.data.anime.AnimeRepository
import app.bilume.core.data.anime.EmbySourceConfigSummary
import app.bilume.core.data.anime.FollowedAnime
import app.bilume.core.model.AnimeCalendarDay
import app.bilume.core.model.AnimeSubjectPage
import app.bilume.core.model.UnifiedAnimeCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** 番剧首页的三个分区。 */
enum class AnimeHomeTab {
    DISCOVER,
    FOLLOW,
    SCHEDULE,
}

/** 统一目录状态；各来源独立失败时保留成功项并给出 [Success.partialError]。 */
sealed interface AnimeCatalogPhase {
    data object Loading : AnimeCatalogPhase

    data class Success(
        val items: List<UnifiedAnimeCard>,
        val page: Int = 1,
        val hasMore: Boolean = false,
        val loadingMore: Boolean = false,
        val loadMoreError: String? = null,
        val partialError: String? = null,
    ) : AnimeCatalogPhase

    data class Empty(
        val partialError: String? = null,
    ) : AnimeCatalogPhase

    data class Error(val message: String) : AnimeCatalogPhase
}

/** 统一搜索结果状态。 */
sealed interface AnimeSearchPhase {
    data object Idle : AnimeSearchPhase

    data object Loading : AnimeSearchPhase

    data class Results(
        val items: List<UnifiedAnimeCard>,
        val partialError: String? = null,
    ) : AnimeSearchPhase

    data class Empty(
        val partialError: String? = null,
    ) : AnimeSearchPhase

    data class Error(val message: String) : AnimeSearchPhase
}

/** 放送日历区域状态。 */
sealed interface AnimeCalendarPhase {
    data object Loading : AnimeCalendarPhase

    data class Success(
        val days: List<AnimeCalendarDay>,
        val todayWeekday: Int,
        val selectedWeekday: Int,
    ) : AnimeCalendarPhase

    data class Error(val message: String) : AnimeCalendarPhase
}

/** 番剧首页完整状态。 */
data class AnimeHomeUiState(
    val selectedTab: AnimeHomeTab = AnimeHomeTab.DISCOVER,
    val query: String = "",
    val catalogPhase: AnimeCatalogPhase = AnimeCatalogPhase.Loading,
    val searchPhase: AnimeSearchPhase = AnimeSearchPhase.Idle,
    val calendarPhase: AnimeCalendarPhase = AnimeCalendarPhase.Loading,
    val followed: List<FollowedAnime> = emptyList(),
    val rulesCount: Int = 0,
    val embyConfigured: Boolean = false,
)

/**
 * 番剧首页状态持有者。
 *
 * 发现页并行加载 Bangumi 日历、B 站热门与已配置的 Emby；任一来源失败只降级该来源。
 * 搜索统一并行三个来源，带 350ms 防抖；加载更多并行请求 B 站与 Emby 的下一页。
 */
class AnimeHomeViewModel(
    private val repository: AnimeRepository,
    private val todayProvider: () -> Int = { LocalDate.now().dayOfWeek.value },
) : ViewModel() {

    private val _uiState = MutableStateFlow(AnimeHomeUiState())
    val uiState: StateFlow<AnimeHomeUiState> = _uiState.asStateFlow()

    private var catalogJob: Job? = null
    private var catalogLoadMoreJob: Job? = null
    private var searchJob: Job? = null
    private var embyConfigInitialized = false
    private var embyConfigKey: String? = null

    init {
        loadCatalog()
        viewModelScope.launch {
            repository.observeFollowed()
                .catch { }
                .collect { followed ->
                    _uiState.update { it.copy(followed = followed) }
                }
        }
        viewModelScope.launch {
            repository.observeRules()
                .catch { }
                .collect { rules ->
                    _uiState.update { it.copy(rulesCount = rules.size) }
                }
        }
        viewModelScope.launch {
            repository.observeEmbyConfig()
                .catch { }
                .collect { config -> applyEmbyConfig(config) }
        }
    }

    fun selectTab(tab: AnimeHomeTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun onQueryChange(query: String) {
        searchJob?.cancel()
        searchJob = null
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(query = query, searchPhase = AnimeSearchPhase.Idle) }
            return
        }
        _uiState.update { it.copy(query = query, searchPhase = AnimeSearchPhase.Loading) }
        searchJob = launchSearch(query = query, keyword = keyword, debounceMillis = SEARCH_DEBOUNCE_MILLIS)
    }

    /** 键盘搜索键：取消防抖并立即搜索当前输入。 */
    fun submitSearch() {
        startImmediateSearch()
    }

    /** 搜索失败重试：立即重新请求当前输入。 */
    fun retrySearch() {
        startImmediateSearch()
    }

    /** 清空按钮：取消请求并立即回到 Idle。 */
    fun clearQuery() {
        searchJob?.cancel()
        searchJob = null
        _uiState.update { it.copy(query = "", searchPhase = AnimeSearchPhase.Idle) }
    }

    /** 重新并行加载统一目录；部分来源成功时保留其条目。 */
    fun retryCatalog() {
        loadCatalog()
    }

    /** 加载统一目录的下一页（并行 B 站与已配置 Emby）；新页没有新增条目时停止。 */
    fun loadMoreCatalog() {
        val state = _uiState.value
        val phase = state.catalogPhase as? AnimeCatalogPhase.Success ?: return
        if (phase.loadingMore || !phase.hasMore) return
        val nextPage = phase.page + 1
        val embyEnabled = state.embyConfigured
        _uiState.update { current ->
            val active = current.catalogPhase as? AnimeCatalogPhase.Success ?: return@update current
            current.copy(catalogPhase = active.copy(loadingMore = true, loadMoreError = null))
        }
        catalogLoadMoreJob?.cancel()
        catalogLoadMoreJob = viewModelScope.launch {
            val (biliResult, embyResult) = coroutineScope {
                val bili = async { safeAnimeCall { repository.biliPopular(nextPage) } }
                val emby = if (embyEnabled) {
                    async { safeAnimeCall { repository.embyPopular(page = nextPage) } }
                } else {
                    null
                }
                bili.await() to emby?.await()
            }
            val failures = ArrayList<String>()
            val pages = ArrayList<AnimeSubjectPage>()
            when (biliResult) {
                is AppResult.Success -> pages += biliResult.value
                is AppResult.Failure -> failures += "B站：${biliResult.error.toAnimeMessage()}"
            }
            if (embyResult != null) {
                when (embyResult) {
                    is AppResult.Success -> pages += embyResult.value
                    is AppResult.Failure -> failures += "Emby：${embyResult.error.toAnimeMessage()}"
                }
            }
            _uiState.update { current ->
                val active = current.catalogPhase as? AnimeCatalogPhase.Success ?: return@update current
                val incoming = AnimeCatalogAggregator.cardsFromSubjects(pages.flatMap { it.items })
                when {
                    pages.isEmpty() || (incoming.isEmpty() && failures.isNotEmpty()) -> {
                        val reasons = failures.joinToString("；")
                        val message = if (reasons.isEmpty()) {
                            "加载更多失败"
                        } else {
                            "加载更多失败：$reasons"
                        }
                        current.copy(catalogPhase = active.copy(loadingMore = false, loadMoreError = message))
                    }

                    incoming.isEmpty() -> current.copy(
                        catalogPhase = active.copy(
                            page = nextPage,
                            hasMore = false,
                            loadingMore = false,
                            loadMoreError = null,
                        ),
                    )

                    else -> {
                        val merge = AnimeCatalogAggregator.mergeCatalog(active.items, incoming)
                        val hasNext = pages.any { it.hasNext && it.items.isNotEmpty() }
                        val partial = failures.takeIf { it.isNotEmpty() }
                            ?.joinToString("；", prefix = "部分来源加载失败：")
                        current.copy(
                            catalogPhase = active.copy(
                                items = merge.items,
                                page = nextPage,
                                hasMore = merge.addedCount > 0 && hasNext,
                                loadingMore = false,
                                loadMoreError = partial,
                                partialError = active.partialError,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun selectWeekday(weekday: Int) {
        val day = weekday.coerceIn(1, 7)
        _uiState.update { state ->
            val phase = state.calendarPhase
            if (phase is AnimeCalendarPhase.Success) {
                state.copy(calendarPhase = phase.copy(selectedWeekday = day))
            } else {
                state
            }
        }
    }

    /** 重试日历（同时刷新统一目录中的 Bangumi 条目）。 */
    fun retryCalendar() {
        loadCatalog()
    }

    private fun startImmediateSearch() {
        searchJob?.cancel()
        val query = _uiState.value.query
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(searchPhase = AnimeSearchPhase.Idle) }
            return
        }
        _uiState.update { it.copy(searchPhase = AnimeSearchPhase.Loading) }
        searchJob = launchSearch(query = query, keyword = keyword, debounceMillis = 0L)
    }

    private fun launchSearch(query: String, keyword: String, debounceMillis: Long): Job =
        viewModelScope.launch {
            if (debounceMillis > 0L) delay(debounceMillis)
            val (bangumiResult, biliResult, embyOutcome) = coroutineScope {
                val bangumi = async { safeAnimeCall { repository.searchSubjects(keyword, limit = 20) } }
                val bili = async { safeAnimeCall { repository.biliSearch(keyword, page = 1) } }
                val emby = async { loadEmbySearchIfConfigured(keyword) }
                Triple(bangumi.await(), bili.await(), emby.await())
            }
            if (_uiState.value.query != query) return@launch
            val failures = ArrayList<String>()
            val cards = ArrayList<UnifiedAnimeCard>()
            when (bangumiResult) {
                is AppResult.Success -> cards += AnimeCatalogAggregator.cardsFromSubjects(bangumiResult.value)
                is AppResult.Failure -> failures += "Bangumi：${bangumiResult.error.toAnimeMessage()}"
            }
            when (biliResult) {
                is AppResult.Success -> cards += AnimeCatalogAggregator.cardsFromSubjects(biliResult.value)
                is AppResult.Failure -> failures += "B站：${biliResult.error.toAnimeMessage()}"
            }
            embyOutcome.result?.let { result ->
                when (result) {
                    is AppResult.Success -> cards += AnimeCatalogAggregator.cardsFromSubjects(result.value)
                    is AppResult.Failure -> failures += "Emby：${result.error.toAnimeMessage()}"
                }
            }
            val merged = AnimeCatalogAggregator.mergeCards(cards)
            val attempted = 2 + if (embyOutcome.configured) 1 else 0
            val failureCount = failures.size
            _uiState.update { state ->
                val phase = when {
                    failureCount >= attempted -> {
                        AnimeSearchPhase.Error("番剧搜索失败：${failures.joinToString("；")}")
                    }

                    merged.isNotEmpty() -> {
                        AnimeSearchPhase.Results(
                            items = merged,
                            partialError = failures.takeIf { it.isNotEmpty() }
                                ?.joinToString("；", prefix = "部分来源加载失败："),
                        )
                    }

                    else -> {
                        AnimeSearchPhase.Empty(
                            partialError = failures.takeIf { it.isNotEmpty() }
                                ?.joinToString("；", prefix = "部分来源加载失败："),
                        )
                    }
                }
                state.copy(searchPhase = phase)
            }
        }

    private fun loadCatalog() {
        catalogJob?.cancel()
        catalogJob = null
        catalogLoadMoreJob?.cancel()
        catalogLoadMoreJob = null
        val previousCalendar = _uiState.value.calendarPhase as? AnimeCalendarPhase.Success
        _uiState.update {
            it.copy(
                catalogPhase = AnimeCatalogPhase.Loading,
                calendarPhase = AnimeCalendarPhase.Loading,
            )
        }
        catalogJob = viewModelScope.launch {
            val today = todayProvider().coerceIn(1, 7)
            val (calendarResult, biliResult, embyOutcome) = coroutineScope {
                val calendar = async { safeAnimeCall { repository.calendar() } }
                val bili = async { safeAnimeCall { repository.biliPopular(page = 1) } }
                val emby = async { loadEmbyPopularIfConfigured(page = 1) }
                Triple(calendar.await(), bili.await(), emby.await())
            }
            val failures = ArrayList<String>()
            val calendarDays = when (calendarResult) {
                is AppResult.Success -> calendarResult.value
                is AppResult.Failure -> {
                    failures += "Bangumi：${calendarResult.error.toAnimeMessage()}"
                    emptyList()
                }
            }
            val pages = ArrayList<AnimeSubjectPage>()
            when (biliResult) {
                is AppResult.Success -> pages += biliResult.value
                is AppResult.Failure -> failures += "B站：${biliResult.error.toAnimeMessage()}"
            }
            embyOutcome.result?.let { result ->
                when (result) {
                    is AppResult.Success -> pages += result.value
                    is AppResult.Failure -> failures += "Emby：${result.error.toAnimeMessage()}"
                }
            }
            val attempted = 2 + if (embyOutcome.configured) 1 else 0
            val calendarPhase = when (calendarResult) {
                is AppResult.Success -> AnimeCalendarPhase.Success(
                    days = calendarResult.value,
                    todayWeekday = today,
                    selectedWeekday = previousCalendar?.selectedWeekday ?: today,
                )

                is AppResult.Failure -> AnimeCalendarPhase.Error(calendarResult.error.toAnimeMessage())
            }
            if (failures.size >= attempted) {
                _uiState.update {
                    it.copy(
                        calendarPhase = calendarPhase,
                        catalogPhase = AnimeCatalogPhase.Error("番剧目录加载失败：${failures.joinToString("；")}"),
                    )
                }
                return@launch
            }
            val cards = ArrayList<UnifiedAnimeCard>()
            if (calendarDays.isNotEmpty()) {
                cards += AnimeCatalogAggregator.cardsFromCalendar(calendarDays, today)
            }
            cards += AnimeCatalogAggregator.cardsFromSubjects(pages.flatMap { it.items })
            val merged = AnimeCatalogAggregator.mergeCards(cards)
            val hasMore = pages.any { it.hasNext && it.items.isNotEmpty() }
            val partial = failures.takeIf { it.isNotEmpty() }
                ?.joinToString("；", prefix = "部分来源加载失败：")
            _uiState.update { state ->
                state.copy(
                    calendarPhase = calendarPhase,
                    catalogPhase = if (merged.isEmpty()) {
                        AnimeCatalogPhase.Empty(partialError = partial)
                    } else {
                        AnimeCatalogPhase.Success(
                            items = merged,
                            page = 1,
                            hasMore = hasMore,
                            partialError = partial,
                        )
                    },
                )
            }
        }
    }

    private suspend fun loadEmbyPopularIfConfigured(page: Int): EmbyPopularLoad {
        val configured = readEmbyConfig()?.configured == true
        val result = if (configured) safeAnimeCall { repository.embyPopular(page = page) } else null
        return EmbyPopularLoad(configured = configured, result = result)
    }

    private suspend fun loadEmbySearchIfConfigured(keyword: String): EmbySearchLoad {
        val configured = readEmbyConfig()?.configured == true
        val result = if (configured) {
            safeAnimeCall { repository.embySearch(query = keyword, page = 1) }
        } else {
            null
        }
        return EmbySearchLoad(configured = configured, result = result)
    }

    private suspend fun readEmbyConfig(): EmbySourceConfigSummary? {
        return try {
            repository.observeEmbyConfig().first()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    private fun applyEmbyConfig(config: EmbySourceConfigSummary?) {
        val configured = config?.configured == true
        val key = if (configured) "${config?.baseUrl}|${config?.userId}" else null
        val changed = embyConfigInitialized && embyConfigKey != key
        embyConfigInitialized = true
        embyConfigKey = key
        _uiState.update { it.copy(embyConfigured = configured) }
        if (changed) loadCatalog()
    }

    private data class EmbyPopularLoad(
        val configured: Boolean,
        val result: AppResult<AnimeSubjectPage>?,
    )

    private data class EmbySearchLoad(
        val configured: Boolean,
        val result: AppResult<List<app.bilume.core.model.AnimeSubject>>?,
    )

    companion object {
        private const val SEARCH_DEBOUNCE_MILLIS = 350L

        fun factory(
            repository: AnimeRepository,
            todayProvider: () -> Int = { LocalDate.now().dayOfWeek.value },
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { AnimeHomeViewModel(repository, todayProvider) }
        }
    }
}
