package app.bilume.core.data.search

import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.PageResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.data.support.currentOrDefault
import app.bilume.core.database.dao.SearchHistoryDao
import app.bilume.core.database.entity.SearchHistoryEntity
import app.bilume.core.datastore.SettingsRepository
import app.bilume.core.model.SearchItem
import app.bilume.core.model.SearchResult
import app.bilume.core.model.SearchType
import app.bilume.core.network.BiliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * 搜索仓库：视频/用户分页 + 搜索历史（Room，最多 [MAX_HISTORY] 条）。
 *
 * - 分页由调用方传入 `scope` 创建 [CursorPager]，按页号递增；`CursorPager` 负责按 [keyOf] 去重；
 * - 输入防抖与关键字状态由 ViewModel 负责；
 * - 仅在隐私设置允许时写入搜索历史；历史去重依赖主键 query，超限由 DAO 原子裁剪。
 */
class SearchRepository(
    private val api: BiliApi,
    private val searchHistoryDao: SearchHistoryDao? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    fun createPager(
        scope: CoroutineScope,
        keyword: String,
        type: SearchType = SearchType.Video,
    ): CursorPager<Int, SearchItem> {
        val normalizedKeyword = keyword.trim()
        return CursorPager(
            scope = scope,
            keyOf = ::itemKey,
            load = { page ->
                val pageNumber = page ?: 1
                val result = when (val fetched = fetchPage(normalizedKeyword, type, pageNumber)) {
                    is AppResult.Success -> fetched.value
                    is AppResult.Failure -> throw AppException(fetched.error)
                }
                if (pageNumber == 1 && normalizedKeyword.isNotEmpty()) {
                    recordHistoryBestEffort(normalizedKeyword)
                }
                val filtered = filterForType(result.items, type)
                val end = result.end ||
                    filtered.isEmpty() ||
                    (result.totalPages > 0 && pageNumber >= result.totalPages)
                PageResult(
                    items = filtered,
                    nextKey = if (end) null else pageNumber + 1,
                    end = end,
                )
            },
            dispatcher = dispatcherProvider.io,
        )
    }

    suspend fun search(
        keyword: String,
        type: SearchType = SearchType.Video,
        page: Int = 1,
        recordHistory: Boolean = true,
    ): AppResult<SearchResult> {
        val normalizedKeyword = keyword.trim()
        if (normalizedKeyword.isEmpty()) {
            return AppResult.Success(SearchResult(keyword = "", type = type, page = page, end = true))
        }
        return withContext(dispatcherProvider.io) {
            runCatchingApp {
                val result = when (val fetched = api.search(normalizedKeyword, type, page.coerceAtLeast(1))) {
                    is AppResult.Success -> fetched.value
                    is AppResult.Failure -> throw AppException(fetched.error)
                }
                if (page <= 1 && recordHistory) {
                    recordHistoryBestEffort(normalizedKeyword)
                }
                result
            }
        }
    }

    /**
     * 搜索联想：空白输入直接返回空列表；不写搜索历史，失败原样透传。
     */
    suspend fun suggestions(keyword: String): AppResult<List<String>> {
        val normalizedKeyword = keyword.trim()
        if (normalizedKeyword.isEmpty()) return AppResult.Success(emptyList())
        return withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val fetched = api.searchSuggest(normalizedKeyword)) {
                    is AppResult.Success -> fetched.value
                    is AppResult.Failure -> throw AppException(fetched.error)
                }
            }
        }
    }

    fun observeHistory(limit: Int = MAX_HISTORY): Flow<List<String>> {
        val dao = searchHistoryDao ?: return flowOf(emptyList())
        return dao.observeRecent(limit.coerceIn(1, MAX_HISTORY))
            .map { entries -> entries.map { it.query } }
    }

    suspend fun history(limit: Int = MAX_HISTORY): List<String> {
        val dao = searchHistoryDao ?: return emptyList()
        return try {
            dao.recent(limit.coerceIn(1, MAX_HISTORY)).map { it.query }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** 记录搜索历史；关键字为空或隐私设置关闭时返回 false。 */
    suspend fun addHistory(query: String): Boolean {
        val normalized = query.trim()
        if (normalized.isEmpty()) return false
        return recordHistoryBestEffort(normalized)
    }

    suspend fun deleteHistory(query: String) {
        val dao = searchHistoryDao ?: return
        try {
            dao.delete(query)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 清理失败不抛出。
        }
    }

    suspend fun clearHistory() {
        val dao = searchHistoryDao ?: return
        try {
            dao.clear()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 清理失败不抛出。
        }
    }

    private suspend fun fetchPage(keyword: String, type: SearchType, page: Int): AppResult<SearchResult> {
        if (keyword.isEmpty()) {
            return AppResult.Success(SearchResult(keyword = "", type = type, page = page, end = true))
        }
        return withContext(dispatcherProvider.io) { api.search(keyword, type, page) }
    }

    private suspend fun recordHistoryBestEffort(query: String): Boolean {
        val dao = searchHistoryDao ?: return false
        val prefs = settingsRepository.currentOrDefault()
        if (!prefs.privacy.searchHistoryEnabled) return false
        return try {
            dao.upsertAndTrim(
                SearchHistoryEntity(query = query, updatedAtSec = clockSec()),
                limit = MAX_HISTORY,
            )
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            false
        }
    }

    private fun filterForType(items: List<SearchItem>, type: SearchType): List<SearchItem> = when (type) {
        SearchType.All -> items
        SearchType.Video -> items.filterIsInstance<SearchItem.Video>()
        SearchType.User -> items.filterIsInstance<SearchItem.User>()
    }

    companion object {
        const val MAX_HISTORY: Int = 20

        /** 分页去重键：视频按 bvid，用户按 mid，未知项按类型与标题。 */
        fun itemKey(item: SearchItem): String = when (item) {
            is SearchItem.Video -> "video:${item.video.bvid}"
            is SearchItem.User -> "user:${item.user.mid}"
            is SearchItem.Unknown -> "unknown:${item.rawType}:${item.title}"
        }
    }
}
