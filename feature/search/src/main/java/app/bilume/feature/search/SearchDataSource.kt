package app.bilume.feature.search

import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.PagingState
import app.bilume.core.data.search.SearchRepository
import app.bilume.core.model.SearchItem
import app.bilume.core.model.SearchType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * 搜索页依赖的数据源适配接口。
 *
 * 生产实现 [RepositorySearchDataSource] 转调 core:data 的 [SearchRepository]；测试用 fake 替换
 * 分页与历史，不伪造仓库不存在的接口。
 */
internal interface SearchDataSource {
    fun observeHistory(): Flow<List<String>>

    fun createPager(
        scope: CoroutineScope,
        keyword: String,
        type: SearchType,
    ): SearchPager

    suspend fun addHistory(query: String)

    suspend fun suggestions(query: String): AppResult<List<String>>

    suspend fun deleteHistory(query: String)

    suspend fun clearHistory()
}

/** 分页状态机的最小接口，对应 core:common 的 CursorPager 公开方法。 */
internal interface SearchPager {
    val state: StateFlow<PagingState<SearchItem>>
    fun refresh()
    fun loadMore()
    fun retry()
    fun retryLoadMore()
    fun onVisibleIndexChanged(lastVisibleIndex: Int)
}

internal class RepositorySearchPager(
    private val pager: CursorPager<Int, SearchItem>,
) : SearchPager {
    override val state: StateFlow<PagingState<SearchItem>> = pager.state
    override fun refresh() = pager.refresh()
    override fun loadMore() = pager.loadMore()
    override fun retry() = pager.retry()
    override fun retryLoadMore() = pager.retryLoadMore()
    override fun onVisibleIndexChanged(lastVisibleIndex: Int) = pager.onVisibleIndexChanged(lastVisibleIndex)
}

internal class RepositorySearchDataSource(
    private val repository: SearchRepository,
) : SearchDataSource {
    override fun observeHistory(): Flow<List<String>> =
        repository.observeHistory(SearchViewModel.MAX_HISTORY)

    override fun createPager(
        scope: CoroutineScope,
        keyword: String,
        type: SearchType,
    ): SearchPager = RepositorySearchPager(repository.createPager(scope, keyword, type))

    override suspend fun addHistory(query: String) {
        repository.addHistory(query)
    }

    override suspend fun suggestions(query: String): AppResult<List<String>> = repository.suggestions(query)

    override suspend fun deleteHistory(query: String) {
        repository.deleteHistory(query)
    }

    override suspend fun clearHistory() {
        repository.clearHistory()
    }
}
