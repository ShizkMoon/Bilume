package app.bilume.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.bilume.core.common.AppError
import app.bilume.core.common.CursorPager
import app.bilume.core.common.PagingState
import app.bilume.core.data.feed.FeedRepository
import app.bilume.core.data.feed.FeedSnapshot
import app.bilume.core.data.feed.FeedTab
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.datastore.HomeTab
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.VideoCard
import app.bilume.core.ui.VideoCardData
import app.bilume.core.ui.toVideoCardData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 首页状态机：推荐 / 热门两个 Feed Tab，各自持有独立分页器。
 *
 * - 每个 Tab 首次选中时先读 Room 快照并立即展示，再调用分页器刷新（stale-while-revalidate）；
 * - 刷新失败保留旧数据，以 snackbar 通知一次；同一错误未清除前不重复通知；
 * - 分页、预取距离、bvid 去重与到达末尾由 core:common 的 [CursorPager] 完成，本类只转发
 *   可见位置与重试动作；
 * - Tab 顺序来自 [SettingsRepository] 的首页设置；观看历史只用于“继续观看”区块。
 */
class HomeViewModel internal constructor(
    private val feedSource: HomeFeedSource,
    private val settingsRepository: SettingsRepository? = null,
    private val historySource: HomeHistorySource? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeUiState(selectedTab = DEFAULT_TABS.first(), tabs = DEFAULT_TABS),
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _messages = Channel<HomeMessage>(Channel.BUFFERED)
    val messages: Flow<HomeMessage> = _messages.receiveAsFlow()

    private val runtimes: Map<FeedTab, TabRuntime> = FeedTab.entries.associateWith { tab ->
        TabRuntime(tab = tab, pager = feedSource.createPager(viewModelScope, tab))
    }

    /** 用户是否手动选过 Tab；未选过时跟随设置里的首个 Tab。 */
    private var userSelectedTab: Boolean = false

    init {
        runtimes.values.forEach { runtime ->
            viewModelScope.launch {
                runtime.pager.state.collect { paging -> onPagerState(runtime, paging) }
            }
        }
        observeContinueWatching()
        if (settingsRepository == null) {
            startTab(_uiState.value.selectedTab)
        } else {
            observeTabOrder()
        }
    }

    /** 切换 Tab；首次进入的 Tab 开始加载，已加载的 Tab 保留原列表状态。 */
    fun onTabSelected(tab: FeedTab) {
        if (_uiState.value.selectedTab == tab) return
        userSelectedTab = true
        _uiState.update { it.copy(selectedTab = tab) }
        startTab(tab)
    }

    /** 下拉刷新：回到第一页；失败时保留旧数据。 */
    fun onRefresh(tab: FeedTab) {
        val runtime = runtimes[tab] ?: return
        runtime.started = true
        runtime.pager.refresh()
    }

    /** 整页错误、行内错误条与 snackbar 的重试入口。 */
    fun onRetryRefresh(tab: FeedTab) {
        val runtime = runtimes[tab] ?: return
        runtime.started = true
        runtime.pager.retry()
    }

    /** 加载更多失败后的重试入口；游标保持不变。 */
    fun onRetryLoadMore(tab: FeedTab) {
        runtimes[tab]?.pager?.retryLoadMore()
    }

    /** 列表最后可见项变化；由分页器按预取距离决定是否加载下一页。 */
    fun onVisibleItemChanged(tab: FeedTab, lastVisibleIndex: Int) {
        if (lastVisibleIndex < 0) return
        runtimes[tab]?.pager?.onVisibleIndexChanged(lastVisibleIndex)
    }

    private fun startTab(tab: FeedTab) {
        val runtime = runtimes[tab] ?: return
        if (runtime.started) return
        runtime.started = true
        viewModelScope.launch {
            val snapshot = loadSnapshot(tab)
            if (snapshot != null && snapshot.cards.isNotEmpty()) {
                runtime.snapshotItems = snapshot.cards.map { it.toVideoCardData() }
                publish(runtime)
            }
            val paging = runtime.pager.state.value
            if (!paging.refreshing && !paging.initialized) {
                runtime.pager.refresh()
            }
        }
    }

    private suspend fun loadSnapshot(tab: FeedTab): FeedSnapshot? = try {
        withContext(ioDispatcher) { feedSource.getSnapshot(tab) }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }

    private fun onPagerState(runtime: TabRuntime, paging: PagingState<VideoCard>) {
        runtime.paging = paging
        publish(runtime)
        val error = paging.refreshError
        if (error == null) {
            runtime.lastNotifiedRefreshError = null
        } else if (error != runtime.lastNotifiedRefreshError) {
            runtime.lastNotifiedRefreshError = error
            _messages.trySend(HomeMessage(error = error, retryTab = runtime.tab))
        }
    }

    private fun publish(runtime: TabRuntime) {
        val feed = runtime.toFeedState()
        _uiState.update { state -> state.copy(feeds = state.feeds + (runtime.tab to feed)) }
    }

    private fun TabRuntime.toFeedState(): HomeFeedState {
        val paging = paging
        val pagerItems = mapPagerItems(paging.items)
        // 分页器刷新成功（即使为空）后由分页器接管列表；刷新进行中或失败时继续展示快照。
        val pagerOwnsList = paging.items.isNotEmpty() ||
            (paging.initialized && !paging.refreshing && paging.refreshError == null)
        val items = if (pagerOwnsList) pagerItems else snapshotItems
        val hasItems = items.isNotEmpty()
        val refreshError = paging.refreshError
        val loading = !hasItems && refreshError == null && (paging.refreshing || !paging.initialized)
        return HomeFeedState(
            tab = tab,
            items = items,
            loading = loading,
            refreshing = paging.refreshing && hasItems,
            loadingMore = paging.loadingMore,
            end = paging.end,
            initialized = paging.initialized || hasItems,
            refreshError = refreshError,
            loadMoreError = paging.loadMoreError,
        )
    }

    private fun observeTabOrder() {
        val repository = settingsRepository ?: return
        viewModelScope.launch {
            repository.preferences
                .map { preferences ->
                    preferences.home.sanitized().tabOrder.map { tab -> tab.toFeedTab() }
                }
                .distinctUntilChanged()
                .catch { emit(DEFAULT_TABS) }
                .collect { tabs -> applyTabOrder(tabs) }
            startTab(_uiState.value.selectedTab)
        }
    }

    private fun applyTabOrder(tabs: List<FeedTab>) {
        val normalized = tabs.ifEmpty { DEFAULT_TABS }
        val current = _uiState.value
        val selected = if (userSelectedTab && current.selectedTab in normalized) {
            current.selectedTab
        } else {
            normalized.first()
        }
        if (current.tabs == normalized && current.selectedTab == selected) {
            startTab(selected)
            return
        }
        _uiState.update { it.copy(tabs = normalized, selectedTab = selected) }
        startTab(selected)
    }

    private fun observeContinueWatching() {
        val source = historySource ?: return
        viewModelScope.launch {
            source.observeHistory(CONTINUE_WATCHING_LIMIT)
                .catch { emit(emptyList()) }
                .collect { history ->
                    val items = history
                        .asSequence()
                        .filter { item -> item.bvid.isNotBlank() && item.isResumable() }
                        .take(CONTINUE_WATCHING_LIMIT)
                        .map { it.toContinueWatchingItem() }
                        .toList()
                    _uiState.update { it.copy(continueWatching = items) }
                }
        }
    }

    private fun HistoryItem.isResumable(): Boolean =
        durationMs > 0L &&
            progressMs > CONTINUE_WATCHING_MIN_PROGRESS_MS &&
            progressFraction < CONTINUE_WATCHING_MAX_PROGRESS_FRACTION

    private fun HistoryItem.toContinueWatchingItem(): ContinueWatchingItem = ContinueWatchingItem(
        bvid = bvid,
        title = title,
        upName = upName,
        progressFraction = progressFraction,
        coverUrl = coverUrl,
        durationMs = durationMs,
        progressMs = progressMs,
    )

    private fun HomeTab.toFeedTab(): FeedTab = when (this) {
        HomeTab.Recommend -> FeedTab.Recommend
        HomeTab.Popular -> FeedTab.Popular
    }

    /** 单个 Tab 的分页器与展示缓存，只在主线程读写。 */
    private class TabRuntime(
        val tab: FeedTab,
        val pager: CursorPager<String, VideoCard>,
    ) {
        var started: Boolean = false
        var paging: PagingState<VideoCard> = pager.state.value
        var snapshotItems: List<VideoCardData> = emptyList()
        var lastNotifiedRefreshError: AppError? = null

        private var mappedSource: List<VideoCard>? = null
        private var mappedItems: List<VideoCardData> = emptyList()

        fun mapPagerItems(items: List<VideoCard>): List<VideoCardData> {
            if (items !== mappedSource) {
                mappedSource = items
                mappedItems = items.map { it.toVideoCardData() }
            }
            return mappedItems
        }
    }

    companion object {
        /** “继续观看”最多展示条数，对应 PRD HOME-05 的 3–10 条上限。 */
        const val CONTINUE_WATCHING_LIMIT: Int = 10

        /** 观看进度超过 5 秒才视为可续播。 */
        private const val CONTINUE_WATCHING_MIN_PROGRESS_MS: Long = 5_000L

        /** 观看进度达到 95% 视为已看完，不再进入“继续观看”。 */
        private const val CONTINUE_WATCHING_MAX_PROGRESS_FRACTION: Float = 0.95f

        private val DEFAULT_TABS: List<FeedTab> = listOf(FeedTab.Recommend, FeedTab.Popular)

        /** 生产入口：把 [FeedRepository] 等仓库适配为首页数据源。 */
        fun factory(
            feedRepository: FeedRepository,
            settingsRepository: SettingsRepository? = null,
            libraryRepository: LibraryRepository? = null,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    feedSource = RepositoryHomeFeedSource(feedRepository),
                    settingsRepository = settingsRepository,
                    historySource = libraryRepository?.let(::LibraryHomeHistorySource),
                )
            }
        }

        /** 测试入口：注入可 fake 的数据源与 IO 调度器。 */
        internal fun factory(
            feedSource: HomeFeedSource,
            settingsRepository: SettingsRepository? = null,
            historySource: HomeHistorySource? = null,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    feedSource = feedSource,
                    settingsRepository = settingsRepository,
                    historySource = historySource,
                    ioDispatcher = ioDispatcher,
                )
            }
        }
    }
}
