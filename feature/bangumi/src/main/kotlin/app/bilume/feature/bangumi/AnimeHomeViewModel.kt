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
import app.bilume.core.model.AnimeSubject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

/** 番剧首页的三个分区。 */
enum class AnimeHomeTab {
    DISCOVER,
    FOLLOW,
    SCHEDULE,
}

/** 发现页的数据来源。 */
enum class AnimeHomeSource(val label: String) {
    BANGUMI("Bangumi"),
    BILIBILI("B站"),
    EMBY("Emby"),
}

/** B 站来源下的二级内容。 */
enum class BiliAnimeSection(val label: String) {
    POPULAR("热门番剧"),
    TIMELINE("时间表"),
}

/** 搜索结果区域状态。 */
sealed interface AnimeSearchPhase {
    data object Idle : AnimeSearchPhase

    data object Loading : AnimeSearchPhase

    data class Results(
        val subjects: List<AnimeSubject>,
        val page: Int = 1,
        val hasMore: Boolean = false,
        val loadingMore: Boolean = false,
        val loadMoreError: String? = null,
    ) : AnimeSearchPhase

    data object Empty : AnimeSearchPhase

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

/** B 站热门番剧分页列表状态。 */
sealed interface BiliPopularPhase {
    data object Idle : BiliPopularPhase

    data object Loading : BiliPopularPhase

    data class Success(
        val items: List<AnimeSubject>,
        val page: Int,
        val hasNext: Boolean,
        val loadingMore: Boolean = false,
        val loadMoreError: String? = null,
    ) : BiliPopularPhase

    data class Error(val message: String) : BiliPopularPhase
}


/** B 站放送时间表状态。 */
sealed interface BiliTimelinePhase {
    data object Idle : BiliTimelinePhase

    data object Loading : BiliTimelinePhase

    data class Success(
        val days: List<AnimeCalendarDay>,
        val selectedDayIndex: Int,
    ) : BiliTimelinePhase

    data class Error(val message: String) : BiliTimelinePhase
}

/** 番剧首页完整状态。 */
data class AnimeHomeUiState(
    val selectedTab: AnimeHomeTab = AnimeHomeTab.DISCOVER,
    val query: String = "",
    val searchPhase: AnimeSearchPhase = AnimeSearchPhase.Idle,
    val calendarPhase: AnimeCalendarPhase = AnimeCalendarPhase.Loading,
    val followed: List<FollowedAnime> = emptyList(),
    val rulesCount: Int = 0,
    val source: AnimeHomeSource = AnimeHomeSource.BANGUMI,
    val biliSection: BiliAnimeSection = BiliAnimeSection.POPULAR,
    val biliSearchPhase: AnimeSearchPhase = AnimeSearchPhase.Idle,
    val biliPopularPhase: BiliPopularPhase = BiliPopularPhase.Idle,
    val biliTimelinePhase: BiliTimelinePhase = BiliTimelinePhase.Idle,
    val embyConfigured: Boolean = false,
    val embySearchPhase: AnimeSearchPhase = AnimeSearchPhase.Idle,
    val embyPopularPhase: BiliPopularPhase = BiliPopularPhase.Idle,
)

/**
 * 番剧首页状态持有者。
 *
 * 日历加载、追番与规则观察互相独立：某一区域失败只影响该区域，并提供单独重试。
 * 搜索带 350ms 防抖，旧请求在输入变化、清空或再次提交时取消。
 */
class AnimeHomeViewModel(
    private val repository: AnimeRepository,
    private val todayProvider: () -> Int = { LocalDate.now().dayOfWeek.value },
) : ViewModel() {

    private val _uiState = MutableStateFlow(AnimeHomeUiState())
    val uiState: StateFlow<AnimeHomeUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var calendarJob: Job? = null
    private var biliSearchJob: Job? = null
    private var biliPopularJob: Job? = null
    private var biliTimelineJob: Job? = null
    private var embySearchJob: Job? = null
    private var embyPopularJob: Job? = null
    private var embyConfigKey: String? = null

    init {
        loadCalendar(preserveSelection = false)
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

    /** 切换发现页来源；切换时清空搜索词并保留各来源已加载内容。 */
    fun selectSource(source: AnimeHomeSource) {
        if (_uiState.value.source == source) return
        searchJob?.cancel()
        biliSearchJob?.cancel()
        embySearchJob?.cancel()
        _uiState.update {
            it.copy(
                source = source,
                query = "",
                searchPhase = AnimeSearchPhase.Idle,
                biliSearchPhase = AnimeSearchPhase.Idle,
                embySearchPhase = AnimeSearchPhase.Idle,
            )
        }
        when (source) {
            AnimeHomeSource.BANGUMI -> Unit
            AnimeHomeSource.BILIBILI -> if (_uiState.value.biliPopularPhase is BiliPopularPhase.Idle &&
                _uiState.value.biliSection == BiliAnimeSection.POPULAR
            ) {
                loadBiliPopular()
            }

            AnimeHomeSource.EMBY -> if (_uiState.value.embyConfigured &&
                _uiState.value.embyPopularPhase is BiliPopularPhase.Idle
            ) {
                loadEmbyPopular()
            }
        }
    }

    /** 切换 B 站二级内容；首次进入时加载对应数据。 */
    fun selectBiliSection(section: BiliAnimeSection) {
        if (_uiState.value.biliSection == section) return
        _uiState.update { it.copy(biliSection = section) }
        when (section) {
            BiliAnimeSection.POPULAR -> if (_uiState.value.biliPopularPhase is BiliPopularPhase.Idle) {
                loadBiliPopular()
            }

            BiliAnimeSection.TIMELINE -> if (_uiState.value.biliTimelinePhase is BiliTimelinePhase.Idle) {
                loadBiliTimeline()
            }
        }
    }

    fun onQueryChange(query: String) {
        when (_uiState.value.source) {
            AnimeHomeSource.BILIBILI -> onBiliQueryChange(query)
            AnimeHomeSource.EMBY -> onEmbyQueryChange(query)
            AnimeHomeSource.BANGUMI -> onBangumiQueryChange(query)
        }
    }

    private fun onBangumiQueryChange(query: String) {
        searchJob?.cancel()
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
        when (_uiState.value.source) {
            AnimeHomeSource.BILIBILI -> startImmediateBiliSearch()
            AnimeHomeSource.EMBY -> startImmediateEmbySearch()
            AnimeHomeSource.BANGUMI -> startImmediateSearch()
        }
    }

    /** 搜索失败重试：立即重新请求当前输入。 */
    fun retrySearch() {
        when (_uiState.value.source) {
            AnimeHomeSource.BILIBILI -> startImmediateBiliSearch()
            AnimeHomeSource.EMBY -> startImmediateEmbySearch()
            AnimeHomeSource.BANGUMI -> startImmediateSearch()
        }
    }

    /** 清空按钮：取消请求并立即回到 Idle。 */
    fun clearQuery() {
        searchJob?.cancel()
        searchJob = null
        biliSearchJob?.cancel()
        biliSearchJob = null
        embySearchJob?.cancel()
        embySearchJob = null
        _uiState.update {
            it.copy(
                query = "",
                searchPhase = AnimeSearchPhase.Idle,
                biliSearchPhase = AnimeSearchPhase.Idle,
                embySearchPhase = AnimeSearchPhase.Idle,
            )
        }
    }

    fun retryBiliPopular() {
        loadBiliPopular()
    }

    /** 加载 B 站热门下一页面；失败保留已加载内容并可重试本页。 */
    fun loadMoreBiliPopular() {
        val state = _uiState.value
        val phase = state.biliPopularPhase as? BiliPopularPhase.Success ?: return
        if (phase.loadingMore || !phase.hasNext) return
        val nextPage = phase.page + 1
        _uiState.update {
            val current = it.biliPopularPhase as? BiliPopularPhase.Success ?: return@update it
            it.copy(biliPopularPhase = current.copy(loadingMore = true, loadMoreError = null))
        }
        biliPopularJob?.cancel()
        biliPopularJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.biliPopular(nextPage) }) {
                is AppResult.Success -> {
                    val page = result.value
                    _uiState.update { currentState ->
                        val current = currentState.biliPopularPhase as? BiliPopularPhase.Success ?: return@update currentState
                        val merged = (current.items + page.items).distinctBy { it.id }
                        currentState.copy(
                            biliPopularPhase = current.copy(
                                items = merged,
                                page = page.page.coerceAtLeast(nextPage),
                                hasNext = page.hasNext && page.items.isNotEmpty(),
                                loadingMore = false,
                                loadMoreError = null,
                            ),
                        )
                    }
                }

                is AppResult.Failure -> {
                    _uiState.update { currentState ->
                        val current = currentState.biliPopularPhase as? BiliPopularPhase.Success ?: return@update currentState
                        currentState.copy(
                            biliPopularPhase = current.copy(
                                loadingMore = false,
                                loadMoreError = result.error.toAnimeMessage(),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun retryEmbyPopular() {
        loadEmbyPopular()
    }

    /** 加载 Emby 热门下一页面；失败保留已加载内容并可重试本页。 */
    fun loadMoreEmbyPopular() {
        val state = _uiState.value
        val phase = state.embyPopularPhase as? BiliPopularPhase.Success ?: return
        if (phase.loadingMore || !phase.hasNext) return
        val nextPage = phase.page + 1
        _uiState.update {
            val current = it.embyPopularPhase as? BiliPopularPhase.Success ?: return@update it
            it.copy(embyPopularPhase = current.copy(loadingMore = true, loadMoreError = null))
        }
        embyPopularJob?.cancel()
        embyPopularJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.embyPopular(page = nextPage) }) {
                is AppResult.Success -> {
                    val page = result.value
                    _uiState.update { currentState ->
                        val current = currentState.embyPopularPhase as? BiliPopularPhase.Success
                            ?: return@update currentState
                        val merged = (current.items + page.items).distinctBy { it.id }
                        currentState.copy(
                            embyPopularPhase = current.copy(
                                items = merged,
                                page = page.page.coerceAtLeast(nextPage),
                                hasNext = page.hasNext && page.items.isNotEmpty(),
                                loadingMore = false,
                                loadMoreError = null,
                            ),
                        )
                    }
                }

                is AppResult.Failure -> {
                    _uiState.update { currentState ->
                        val current = currentState.embyPopularPhase as? BiliPopularPhase.Success
                            ?: return@update currentState
                        currentState.copy(
                            embyPopularPhase = current.copy(
                                loadingMore = false,
                                loadMoreError = result.error.toAnimeMessage(),
                            ),
                        )
                    }
                }
            }
        }
    }

    /** Emby 搜索结果分页加载；按每页返回数量推断是否还有下一页。 */
    fun loadMoreEmbySearch() {
        val state = _uiState.value
        if (state.source != AnimeHomeSource.EMBY) return
        val phase = state.embySearchPhase as? AnimeSearchPhase.Results ?: return
        if (phase.loadingMore || !phase.hasMore) return
        val keyword = state.query.trim()
        if (keyword.isEmpty()) return
        val nextPage = phase.page + 1
        _uiState.update { currentState ->
            val current = currentState.embySearchPhase as? AnimeSearchPhase.Results
                ?: return@update currentState
            currentState.copy(embySearchPhase = current.copy(loadingMore = true, loadMoreError = null))
        }
        embySearchJob?.cancel()
        embySearchJob = launchEmbySearch(
            query = state.query,
            keyword = keyword,
            page = nextPage,
            debounceMillis = 0L,
        )
    }

    fun selectBiliDay(index: Int) {
        _uiState.update { state ->
            val phase = state.biliTimelinePhase as? BiliTimelinePhase.Success ?: return@update state
            if (phase.days.isEmpty()) return@update state
            state.copy(
                biliTimelinePhase = phase.copy(
                    selectedDayIndex = index.coerceIn(0, phase.days.lastIndex),
                ),
            )
        }
    }

    fun retryBiliTimeline() {
        loadBiliTimeline()
    }

    private fun onBiliQueryChange(query: String) {
        biliSearchJob?.cancel()
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(query = query, biliSearchPhase = AnimeSearchPhase.Idle) }
            return
        }
        _uiState.update { it.copy(query = query, biliSearchPhase = AnimeSearchPhase.Loading) }
        biliSearchJob = launchBiliSearch(query = query, keyword = keyword, debounceMillis = SEARCH_DEBOUNCE_MILLIS)
    }

    private fun startImmediateBiliSearch() {
        biliSearchJob?.cancel()
        val query = _uiState.value.query
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(biliSearchPhase = AnimeSearchPhase.Idle) }
            return
        }
        _uiState.update { it.copy(biliSearchPhase = AnimeSearchPhase.Loading) }
        biliSearchJob = launchBiliSearch(query = query, keyword = keyword, debounceMillis = 0L)
    }

    private fun launchBiliSearch(query: String, keyword: String, debounceMillis: Long): Job =
        viewModelScope.launch {
            if (debounceMillis > 0L) delay(debounceMillis)
            when (val result = safeAnimeCall { repository.biliSearch(keyword) }) {
                is AppResult.Success -> {
                    if (_uiState.value.source != AnimeHomeSource.BILIBILI || _uiState.value.query != query) return@launch
                    val subjects = result.value
                    _uiState.update {
                        it.copy(
                            biliSearchPhase = if (subjects.isEmpty()) {
                                AnimeSearchPhase.Empty
                            } else {
                                AnimeSearchPhase.Results(subjects)
                            },
                        )
                    }
                }

                is AppResult.Failure -> {
                    if (_uiState.value.source != AnimeHomeSource.BILIBILI || _uiState.value.query != query) return@launch
                    _uiState.update {
                        it.copy(biliSearchPhase = AnimeSearchPhase.Error(result.error.toAnimeMessage()))
                    }
                }
            }
        }

    private fun loadBiliPopular() {
        biliPopularJob?.cancel()
        _uiState.update { it.copy(biliPopularPhase = BiliPopularPhase.Loading) }
        biliPopularJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.biliPopular() }) {
                is AppResult.Success -> {
                    val page = result.value
                    _uiState.update {
                        it.copy(
                            biliPopularPhase = BiliPopularPhase.Success(
                                items = page.items.distinctBy { subject -> subject.id },
                                page = page.page.coerceAtLeast(1),
                                hasNext = page.hasNext && page.items.isNotEmpty(),
                            ),
                        )
                    }
                }

                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(biliPopularPhase = BiliPopularPhase.Error(result.error.toAnimeMessage()))
                    }
                }
            }
        }
    }

    private fun applyEmbyConfig(config: EmbySourceConfigSummary?) {
        val configured = config?.configured == true
        val key = if (configured) "${config!!.baseUrl}|${config.userId}" else null
        val previousKey = embyConfigKey
        embyConfigKey = key
        val changed = key != previousKey
        if (!configured) {
            embyPopularJob?.cancel()
            embySearchJob?.cancel()
            _uiState.update {
                it.copy(
                    embyConfigured = false,
                    embySearchPhase = AnimeSearchPhase.Idle,
                    embyPopularPhase = BiliPopularPhase.Idle,
                )
            }
            return
        }
        if (changed) {
            embyPopularJob?.cancel()
            embySearchJob?.cancel()
            _uiState.update {
                it.copy(
                    embyConfigured = true,
                    embySearchPhase = AnimeSearchPhase.Idle,
                    embyPopularPhase = BiliPopularPhase.Idle,
                )
            }
        } else {
            _uiState.update { it.copy(embyConfigured = true) }
        }
        val state = _uiState.value
        if (changed && state.source == AnimeHomeSource.EMBY && state.query.isBlank() &&
            state.embyPopularPhase is BiliPopularPhase.Idle
        ) {
            loadEmbyPopular()
        }
    }

    private fun loadEmbyPopular() {
        embyPopularJob?.cancel()
        if (!_uiState.value.embyConfigured) {
            _uiState.update { it.copy(embyPopularPhase = BiliPopularPhase.Idle) }
            return
        }
        _uiState.update { it.copy(embyPopularPhase = BiliPopularPhase.Loading) }
        embyPopularJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.embyPopular() }) {
                is AppResult.Success -> {
                    val page = result.value
                    _uiState.update {
                        it.copy(
                            embyPopularPhase = BiliPopularPhase.Success(
                                items = page.items.distinctBy { subject -> subject.id },
                                page = page.page.coerceAtLeast(1),
                                hasNext = page.hasNext && page.items.isNotEmpty(),
                            ),
                        )
                    }
                }

                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(embyPopularPhase = BiliPopularPhase.Error(result.error.toAnimeMessage()))
                    }
                }
            }
        }
    }

    private fun onEmbyQueryChange(query: String) {
        embySearchJob?.cancel()
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(query = query, embySearchPhase = AnimeSearchPhase.Idle) }
            return
        }
        _uiState.update { it.copy(query = query, embySearchPhase = AnimeSearchPhase.Loading) }
        embySearchJob = launchEmbySearch(query = query, keyword = keyword, page = 1, debounceMillis = SEARCH_DEBOUNCE_MILLIS)
    }

    private fun startImmediateEmbySearch() {
        embySearchJob?.cancel()
        val query = _uiState.value.query
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            _uiState.update { it.copy(embySearchPhase = AnimeSearchPhase.Idle) }
            return
        }
        _uiState.update { it.copy(embySearchPhase = AnimeSearchPhase.Loading) }
        embySearchJob = launchEmbySearch(query = query, keyword = keyword, page = 1, debounceMillis = 0L)
    }

    private fun launchEmbySearch(
        query: String,
        keyword: String,
        page: Int,
        debounceMillis: Long,
    ): Job = viewModelScope.launch {
        if (debounceMillis > 0L) delay(debounceMillis)
        when (val result = safeAnimeCall { repository.embySearch(query = keyword, page = page) }) {
            is AppResult.Success -> {
                if (_uiState.value.source != AnimeHomeSource.EMBY || _uiState.value.query != query) return@launch
                val raw = result.value
                val subjects = raw.distinctBy { it.id }
                _uiState.update { state ->
                    if (page == 1) {
                        state.copy(
                            embySearchPhase = if (subjects.isEmpty()) {
                                AnimeSearchPhase.Empty
                            } else {
                                AnimeSearchPhase.Results(
                                    subjects = subjects,
                                    page = 1,
                                    hasMore = raw.size >= EMBY_SEARCH_PAGE_SIZE,
                                )
                            },
                        )
                    } else {
                        val current = state.embySearchPhase as? AnimeSearchPhase.Results
                            ?: return@update state
                        state.copy(
                            embySearchPhase = current.copy(
                                subjects = (current.subjects + subjects).distinctBy { it.id },
                                page = page,
                                hasMore = raw.size >= EMBY_SEARCH_PAGE_SIZE,
                                loadingMore = false,
                                loadMoreError = null,
                            ),
                        )
                    }
                }
            }

            is AppResult.Failure -> {
                if (_uiState.value.source != AnimeHomeSource.EMBY || _uiState.value.query != query) return@launch
                val message = result.error.toAnimeMessage()
                _uiState.update { state ->
                    if (page == 1) {
                        state.copy(embySearchPhase = AnimeSearchPhase.Error(message))
                    } else {
                        val current = state.embySearchPhase as? AnimeSearchPhase.Results
                            ?: return@update state
                        state.copy(
                            embySearchPhase = current.copy(
                                loadingMore = false,
                                loadMoreError = message,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun loadBiliTimeline() {
        biliTimelineJob?.cancel()
        _uiState.update { it.copy(biliTimelinePhase = BiliTimelinePhase.Loading) }
        biliTimelineJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.biliTimeline() }) {
                is AppResult.Success -> {
                    val days = result.value
                    val todayIndex = days.indexOfFirst { it.label.startsWith("今天") }
                    val firstContentIndex = days.indexOfFirst { it.subjects.isNotEmpty() }
                    val selected = todayIndex.takeIf { it >= 0 }
                        ?: firstContentIndex.takeIf { it >= 0 }
                        ?: 0
                    _uiState.update {
                        it.copy(
                            biliTimelinePhase = BiliTimelinePhase.Success(
                                days = days,
                                selectedDayIndex = if (days.isEmpty()) 0 else selected.coerceIn(0, days.lastIndex),
                            ),
                        )
                    }
                }

                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(biliTimelinePhase = BiliTimelinePhase.Error(result.error.toAnimeMessage()))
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

    fun retryCalendar() {
        loadCalendar(preserveSelection = true)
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
            when (val result = safeAnimeCall { repository.searchSubjects(keyword) }) {
                is AppResult.Success -> {
                    if (_uiState.value.query != query) return@launch
                    val subjects = result.value
                    _uiState.update {
                        it.copy(
                            searchPhase = if (subjects.isEmpty()) {
                                AnimeSearchPhase.Empty
                            } else {
                                AnimeSearchPhase.Results(subjects)
                            },
                        )
                    }
                }

                is AppResult.Failure -> {
                    if (_uiState.value.query != query) return@launch
                    _uiState.update {
                        it.copy(searchPhase = AnimeSearchPhase.Error(result.error.toAnimeMessage()))
                    }
                }
            }
        }

    private fun loadCalendar(preserveSelection: Boolean) {
        calendarJob?.cancel()
        val previousSelected = (_uiState.value.calendarPhase as? AnimeCalendarPhase.Success)?.selectedWeekday
        _uiState.update { it.copy(calendarPhase = AnimeCalendarPhase.Loading) }
        calendarJob = viewModelScope.launch {
            when (val result = safeAnimeCall { repository.calendar() }) {
                is AppResult.Success -> {
                    val today = todayProvider().coerceIn(1, 7)
                    val selected = if (preserveSelection) previousSelected ?: today else today
                    _uiState.update {
                        it.copy(
                            calendarPhase = AnimeCalendarPhase.Success(
                                days = result.value,
                                todayWeekday = today,
                                selectedWeekday = selected,
                            ),
                        )
                    }
                }

                is AppResult.Failure -> {
                    _uiState.update {
                        it.copy(calendarPhase = AnimeCalendarPhase.Error(result.error.toAnimeMessage()))
                    }
                }
            }
        }
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MILLIS = 350L
        private const val EMBY_SEARCH_PAGE_SIZE = AnimeRepository.DEFAULT_EMBY_PAGE_SIZE

        fun factory(
            repository: AnimeRepository,
            todayProvider: () -> Int = { LocalDate.now().dayOfWeek.value },
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { AnimeHomeViewModel(repository, todayProvider) }
        }
    }
}
