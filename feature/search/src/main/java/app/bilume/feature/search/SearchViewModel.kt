package app.bilume.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppResult
import app.bilume.core.common.PagingState
import app.bilume.core.data.search.SearchRepository
import app.bilume.core.model.SearchItem
import app.bilume.core.ui.toVideoCardData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 搜索页状态机。
 *
 * - 输入变化后 300ms 去抖，先展示本地历史建议，再请求远程联想并合并，失败或空结果静默保留本地；
 * - 提交后按 Tab（综合/视频/用户）懒创建分页器，切换 Tab 复用已创建分页器；
 * - 新关键词取消旧关键词作用域与分页收集，丢弃过期结果；
 * - 历史只订阅数据源的 Flow，不在 composition 读取。
 */
class SearchViewModel internal constructor(
    private val dataSource: SearchDataSource,
    initialQuery: String = "",
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var debounceJob: Job? = null
    private var suggestionActive: Boolean = false
    private var remoteSuggestions: List<String> = emptyList()
    private var keywordScope: CoroutineScope? = null
    private var keywordJob: Job? = null
    private var keyword: String = ""
    private var currentPager: SearchPager? = null
    private var pagerCollectorJob: Job? = null
    private val pagers = mutableMapOf<SearchTab, SearchPager>()

    init {
        viewModelScope.launch {
            dataSource.observeHistory().collect { history ->
                val trimmed = history.take(MAX_HISTORY)
                _uiState.update { state ->
                    state.copy(
                        history = trimmed,
                        suggestions = if (suggestionActive) {
                            mergeSuggestions(remoteSuggestions, trimmed, state.query)
                        } else {
                            state.suggestions
                        },
                    )
                }
            }
        }
        val initial = initialQuery.trim()
        if (initial.isNotEmpty()) {
            submit(initial)
        }
    }

    fun onQueryChange(value: String) {
        debounceJob?.cancel()
        debounceJob = null
        suggestionActive = false
        remoteSuggestions = emptyList()
        val previous = _uiState.value
        _uiState.update { it.copy(query = value, suggestions = emptyList()) }
        if (value.isBlank()) {
            if (previous.submittedQuery.isNotEmpty() || previous.results.isNotEmpty()) {
                clearResults()
            }
            return
        }
        debounceJob = viewModelScope.launch {
            delay(DEBOUNCE_MS)
            if (_uiState.value.query != value) return@launch
            suggestionActive = true
            publishSuggestions()
            when (val result = dataSource.suggestions(value.trim())) {
                is AppResult.Success -> {
                    if (!suggestionActive || _uiState.value.query != value) return@launch
                    remoteSuggestions = result.value
                    publishSuggestions()
                }
                is AppResult.Failure -> {
                    if (!suggestionActive || _uiState.value.query != value) return@launch
                    publishSuggestions()
                }
            }
        }
    }

    /** 提交输入框当前关键词。空查询不发请求。 */
    fun onSearch() {
        submit(_uiState.value.query)
    }

    fun onClearQuery() {
        debounceJob?.cancel()
        debounceJob = null
        suggestionActive = false
        remoteSuggestions = emptyList()
        clearResults()
        _uiState.update {
            it.copy(query = "", suggestions = emptyList())
        }
    }

    fun onHistoryClick(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        _uiState.update { it.copy(query = trimmed) }
        submit(trimmed)
    }

    fun onSuggestionClick(query: String) = onHistoryClick(query)

    fun onDeleteHistory(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch { dataSource.deleteHistory(query) }
    }

    fun onRequestClearHistory() {
        if (_uiState.value.history.isEmpty()) return
        _uiState.update { it.copy(showClearHistoryDialog = true) }
    }

    fun onDismissClearHistory() {
        _uiState.update { it.copy(showClearHistoryDialog = false) }
    }

    fun onConfirmClearHistory() {
        _uiState.update { it.copy(showClearHistoryDialog = false) }
        viewModelScope.launch { dataSource.clearHistory() }
    }

    fun onTabSelected(tab: SearchTab) {
        if (_uiState.value.selectedTab == tab) return
        _uiState.update {
            it.copy(
                selectedTab = tab,
                results = emptyList(),
                isLoadingMore = false,
                end = false,
                initialized = false,
                isRefreshing = true,
                refreshError = null,
                loadMoreError = null,
            )
        }
        if (keyword.isNotEmpty()) {
            bindPager(tab, keyword, startRefresh = true)
        }
    }

    /** 列表接近末尾时触发预取；由分页器按预取距离判断。 */
    fun onListScrolled(lastVisibleIndex: Int) {
        if (lastVisibleIndex < 0) return
        currentPager?.onVisibleIndexChanged(lastVisibleIndex)
    }

    /** 首屏/刷新失败重试。 */
    fun onRetry() {
        currentPager?.retry()
    }

    /** 加载更多失败重试。 */
    fun onRetryLoadMore() {
        currentPager?.retryLoadMore()
    }

    private fun submit(raw: String) {
        val normalized = raw.trim()
        if (normalized.isEmpty()) return
        debounceJob?.cancel()
        debounceJob = null
        suggestionActive = false
        remoteSuggestions = emptyList()

        cancelPagerBinding()
        keywordJob?.cancel()
        pagers.clear()
        keyword = normalized
        val job = Job(viewModelScope.coroutineContext[Job])
        keywordJob = job
        keywordScope = CoroutineScope(viewModelScope.coroutineContext + job)

        _uiState.update {
            it.copy(
                query = normalized,
                submittedQuery = normalized,
                suggestions = emptyList(),
                selectedTab = SearchTab.All,
                results = emptyList(),
                isRefreshing = true,
                isLoadingMore = false,
                end = false,
                initialized = false,
                refreshError = null,
                loadMoreError = null,
                showClearHistoryDialog = false,
            )
        }
        viewModelScope.launch { dataSource.addHistory(normalized) }
        bindPager(SearchTab.All, normalized, startRefresh = true)
    }

    private fun clearResults() {
        cancelPagerBinding()
        keywordJob?.cancel()
        keywordJob = null
        keywordScope = null
        pagers.clear()
        keyword = ""
        _uiState.update {
            it.copy(
                submittedQuery = "",
                results = emptyList(),
                isRefreshing = false,
                isLoadingMore = false,
                end = false,
                initialized = false,
                refreshError = null,
                loadMoreError = null,
            )
        }
    }

    private fun bindPager(tab: SearchTab, activeKeyword: String, startRefresh: Boolean) {
        cancelPagerBinding()
        val scope = keywordScope ?: CoroutineScope(
            viewModelScope.coroutineContext + Job(viewModelScope.coroutineContext[Job]),
        ).also { createdScope ->
            keywordJob = createdScope.coroutineContext[Job]
            keywordScope = createdScope
        }
        val pager = pagers.getOrPut(tab) {
            dataSource.createPager(scope, activeKeyword, tab.type).also { created ->
                if (startRefresh) created.refresh()
            }
        }
        currentPager = pager
        applyPagerState(activeKeyword, pager.state.value)
        pagerCollectorJob = viewModelScope.launch {
            pager.state.collect { paging ->
                if (keyword == activeKeyword && _uiState.value.selectedTab == tab) {
                    applyPagerState(activeKeyword, paging)
                }
            }
        }
    }

    private fun applyPagerState(activeKeyword: String, paging: PagingState<SearchItem>) {
        _uiState.update { state ->
            state.copy(
                results = mapResults(paging.items, activeKeyword),
                isRefreshing = paging.refreshing,
                isLoadingMore = paging.loadingMore,
                end = paging.end,
                initialized = paging.initialized,
                refreshError = paging.refreshError,
                loadMoreError = paging.loadMoreError,
            )
        }
    }

    private fun cancelPagerBinding() {
        pagerCollectorJob?.cancel()
        pagerCollectorJob = null
        currentPager = null
    }

    private fun mapResults(items: List<SearchItem>, activeKeyword: String): List<SearchResultItem> {
        val seen = HashSet<String>(items.size)
        val mapped = ArrayList<SearchResultItem>(items.size)
        for (item in items) {
            val result = when (item) {
                is SearchItem.Video -> {
                    val video = item.video
                    val cleanTitle = sanitizeSearchText(video.title)
                    SearchResultItem.Video(
                        card = video.toVideoCardData().copy(title = cleanTitle),
                        keyword = activeKeyword,
                    )
                }

                is SearchItem.User -> {
                    val user = item.user
                    SearchResultItem.User(
                        mid = user.mid,
                        name = sanitizeSearchText(user.name),
                        avatarUrl = user.avatarUrl,
                        sign = sanitizeSearchText(user.sign),
                        fanCount = item.fanCount,
                        videoCount = item.videoCount,
                        level = user.level,
                        keyword = activeKeyword,
                    )
                }

                is SearchItem.Unknown -> null
            } ?: continue
            if (seen.add(result.key)) {
                mapped += result
            }
        }
        return mapped
    }

    private fun publishSuggestions() {
        _uiState.update { state ->
            if (!suggestionActive) {
                state
            } else {
                state.copy(suggestions = mergeSuggestions(remoteSuggestions, state.history, state.query))
            }
        }
    }

    private fun mergeSuggestions(
        remote: List<String>,
        history: List<String>,
        rawQuery: String,
    ): List<String> {
        val query = rawQuery.trim()
        if (query.isEmpty()) return emptyList()
        val local = filterSuggestions(history, query)
        val seen = HashSet<String>()
        val merged = ArrayList<String>(MAX_SUGGESTIONS)
        for (candidate in remote.asSequence() + local.asSequence()) {
            val value = candidate.trim()
            if (value.isEmpty()) continue
            if (seen.add(value.lowercase())) {
                merged += value
                if (merged.size >= MAX_SUGGESTIONS) break
            }
        }
        return merged
    }

    private fun filterSuggestions(history: List<String>, rawQuery: String): List<String> {
        val query = rawQuery.trim()
        if (query.isEmpty()) return emptyList()
        return history
            .asSequence()
            .filter { it.contains(query, ignoreCase = true) && !it.equals(query, ignoreCase = true) }
            .distinct()
            .take(MAX_SUGGESTIONS)
            .toList()
    }

    companion object {
        /** 输入去抖时长，SRCH-03 要求不超过 300ms。 */
        const val DEBOUNCE_MS: Long = 300L

        /** 历史最多保留条数，与 SearchRepository.MAX_HISTORY 一致。 */
        const val MAX_HISTORY: Int = SearchRepository.MAX_HISTORY

        /** 建议最多展示条数。 */
        const val MAX_SUGGESTIONS: Int = 8

        /** 生产入口：把 [SearchRepository] 适配为搜索页数据源。[initialQuery] 非空时自动搜索。 */
        fun factory(
            repository: SearchRepository,
            initialQuery: String = "",
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SearchViewModel(RepositorySearchDataSource(repository), initialQuery)
            }
        }
    }
}
