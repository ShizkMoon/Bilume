package app.bilume.feature.search

import app.bilume.core.common.AppResult
import app.bilume.core.common.PagingState
import app.bilume.core.model.SearchItem
import app.bilume.core.model.SearchType
import app.bilume.core.model.UserSummary
import app.bilume.core.model.VideoSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal class FakeSearchPager : SearchPager {
    private val mutableState = MutableStateFlow(PagingState<SearchItem>())
    override val state: StateFlow<PagingState<SearchItem>> = mutableState

    var refreshCalls: Int = 0
        private set
    var loadMoreCalls: Int = 0
        private set
    var retryCalls: Int = 0
        private set
    var retryLoadMoreCalls: Int = 0
        private set
    var lastVisibleIndex: Int? = null
        private set

    override fun refresh() {
        refreshCalls += 1
    }

    override fun loadMore() {
        loadMoreCalls += 1
    }

    override fun retry() {
        retryCalls += 1
    }

    override fun retryLoadMore() {
        retryLoadMoreCalls += 1
    }

    override fun onVisibleIndexChanged(lastVisibleIndex: Int) {
        this.lastVisibleIndex = lastVisibleIndex
    }

    fun emit(state: PagingState<SearchItem>) {
        mutableState.value = state
    }
}

internal data class CreatedPager(
    val scope: CoroutineScope,
    val keyword: String,
    val type: SearchType,
    val pager: FakeSearchPager,
)

internal class FakeSearchDataSource : SearchDataSource {
    val historyFlow = MutableStateFlow<List<String>>(emptyList())
    val created = mutableListOf<CreatedPager>()
    val addHistoryCalls = mutableListOf<String>()
    val deleteHistoryCalls = mutableListOf<String>()
    var clearHistoryCalls: Int = 0
        private set
    val suggestionCalls = mutableListOf<String>()
    var suggestionsHandler: suspend (String) -> AppResult<List<String>> = { AppResult.Success(emptyList()) }

    override fun observeHistory(): Flow<List<String>> = historyFlow

    override fun createPager(
        scope: CoroutineScope,
        keyword: String,
        type: SearchType,
    ): SearchPager = FakeSearchPager().also { pager ->
        created += CreatedPager(scope = scope, keyword = keyword, type = type, pager = pager)
    }

    override suspend fun addHistory(query: String) {
        addHistoryCalls += query
        val next = listOf(query) + historyFlow.value.filterNot { it == query }
        historyFlow.value = next.take(SearchViewModel.MAX_HISTORY)
    }

    override suspend fun suggestions(query: String): AppResult<List<String>> {
        suggestionCalls += query
        return suggestionsHandler(query)
    }

    override suspend fun deleteHistory(query: String) {
        deleteHistoryCalls += query
        historyFlow.value = historyFlow.value.filterNot { it == query }
    }

    override suspend fun clearHistory() {
        clearHistoryCalls += 1
        historyFlow.value = emptyList()
    }
}

internal fun sampleVideoItem(bvid: String, title: String = "视频 $bvid"): SearchItem.Video =
    SearchItem.Video(
        video = VideoSummary(
            bvid = bvid,
            aid = bvid.hashCode().toLong(),
            title = title,
            coverUrl = "",
            up = UserSummary(name = "UP 主"),
            durationSec = 120L,
            stat = app.bilume.core.model.VideoStat(viewCount = 100L),
        ),
    )

internal fun sampleUserItem(mid: Long, name: String = "用户 $mid"): SearchItem.User =
    SearchItem.User(
        user = UserSummary(
            mid = mid,
            name = name,
            avatarUrl = "",
            level = 4,
            sign = "简介 $mid",
        ),
        fanCount = 1200,
        videoCount = 8,
    )
