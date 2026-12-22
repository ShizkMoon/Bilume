package app.bilume.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 一页加载结果。[nextKey] 为空或 [end] 为 true 表示没有下一页。
 */
data class PageResult<Key, Item>(
    val items: List<Item> = emptyList(),
    val nextKey: Key? = null,
    val end: Boolean = false,
)

/**
 * 分页展示状态。
 *
 * [refreshError] 对应设计文档 §5.2 中的 `error` 字段（T02 任务命名为 `refreshError`），
 * 表示刷新失败；[loadMoreError] 表示加载更多失败。两种失败都保留已有 [items]。
 */
data class PagingState<Item>(
    val items: List<Item> = emptyList(),
    val nextKey: Any? = null,
    val end: Boolean = false,
    val initialized: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val refreshError: AppError? = null,
    val loadMoreError: AppError? = null,
)

/**
 * 游标分页状态机，供 core:data 的各仓库复用。
 *
 * 约定：
 * - [load] 在刷新时以 `null` 调用，加载更多时以当前游标调用；
 * - 同一时刻只运行一个请求；刷新会取消进行中的刷新或加载更多，并以最新请求为准；
 * - 刷新失败与加载更多失败都保留已有数据和游标；
 * - 加载更多按 [keyOf] 去重，保持服务端返回顺序（已存在的条目优先）；
 * - `end` 为 true、`nextKey` 为空或已到达末尾时不再加载更多；
 * - 协程取消不写入错误状态；非协作取消的过期结果按代次丢弃；
 * - 所有公开方法线程安全，IO 请求在 [dispatcher] 执行，状态更新在锁内完成。
 */
class CursorPager<Key, Item>(
    private val scope: CoroutineScope,
    private val keyOf: (Item) -> Any,
    private val load: suspend (Key?) -> PageResult<Key, Item>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val prefetchDistance: Int = DEFAULT_PREFETCH_DISTANCE,
) {
    private val lock = Any()
    private val mutableState = MutableStateFlow(PagingState<Item>())

    val state: StateFlow<PagingState<Item>> = mutableState.asStateFlow()

    private var generation = 0L
    private var activeJob: Job? = null
    private var currentNextKey: Key? = null

    /**
     * 刷新第一页。会取消进行中的请求；失败时保留旧数据并写入 [PagingState.refreshError]。
     */
    fun refresh() {
        synchronized(lock) {
            generation += 1
            val token = generation
            activeJob?.cancel()
            mutableState.update {
                it.copy(
                    refreshing = true,
                    loadingMore = false,
                    refreshError = null,
                    loadMoreError = null,
                )
            }
            activeJob = launchRequest(token, wasRefresh = true) { runRefresh(token) }
        }
    }

    /**
     * 使用当前游标加载下一页。已初始化、进行中、已结束或没有游标时忽略调用。
     */
    fun loadMore() {
        synchronized(lock) {
            val snapshot = mutableState.value
            if (!snapshot.initialized || snapshot.refreshing || snapshot.loadingMore || snapshot.end) {
                return
            }
            val key = currentNextKey ?: return
            generation += 1
            val token = generation
            mutableState.update { it.copy(loadingMore = true, loadMoreError = null) }
            activeJob = launchRequest(token, wasRefresh = false) { runLoadMore(token, key) }
        }
    }

    /**
     * 重试刷新（等价于 [refresh]）。
     */
    fun retry() = refresh()

    /**
     * 重试加载更多（等价于 [loadMore]）；失败后游标保持不变，因此可重试。
     */
    fun retryLoadMore() = loadMore()

    /**
     * 列表可见位置变化时调用；距末尾不超过 [prefetchDistance] 项时触发预取。
     *
     * 任一错误未清除时不自动预取，避免滚动过程中反复失败重试；由 UI 显式调用重试。
     */
    fun onVisibleIndexChanged(lastVisibleIndex: Int) {
        if (lastVisibleIndex < 0) return
        val snapshot = mutableState.value
        if (!snapshot.initialized || snapshot.items.isEmpty()) return
        if (snapshot.refreshing || snapshot.loadingMore || snapshot.end) return
        if (snapshot.refreshError != null || snapshot.loadMoreError != null) return
        val distance = prefetchDistance.coerceAtLeast(0)
        if (lastVisibleIndex >= snapshot.items.lastIndex - distance) {
            loadMore()
        }
    }

    private fun launchRequest(
        token: Long,
        wasRefresh: Boolean,
        block: suspend () -> Unit,
    ): Job {
        val job = scope.launch(dispatcher) { block() }
        job.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                onRequestCancelled(token, wasRefresh)
            }
        }
        return job
    }

    private suspend fun runRefresh(token: Long) {
        val page = try {
            load(null)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            applyRefreshFailure(token, throwable.toAppError())
            return
        }
        applyRefreshSuccess(token, page)
    }

    private suspend fun runLoadMore(token: Long, key: Key) {
        val page = try {
            load(key)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            applyLoadMoreFailure(token, throwable.toAppError())
            return
        }
        applyLoadMoreSuccess(token, page)
    }

    private fun applyRefreshSuccess(token: Long, page: PageResult<Key, Item>) {
        synchronized(lock) {
            if (token != generation) return
            val pageEnd = page.end || page.nextKey == null
            currentNextKey = page.nextKey
            mutableState.value = PagingState(
                items = distinct(page.items),
                nextKey = page.nextKey,
                end = pageEnd,
                initialized = true,
                refreshing = false,
                loadingMore = false,
                refreshError = null,
                loadMoreError = null,
            )
        }
    }

    private fun applyRefreshFailure(token: Long, error: AppError) {
        synchronized(lock) {
            if (token != generation) return
            mutableState.update {
                it.copy(
                    refreshing = false,
                    loadingMore = false,
                    initialized = true,
                    refreshError = error,
                )
            }
        }
    }

    private fun applyLoadMoreSuccess(token: Long, page: PageResult<Key, Item>) {
        synchronized(lock) {
            if (token != generation) return
            val pageEnd = page.end || page.nextKey == null
            currentNextKey = page.nextKey
            val merged = mergeDistinct(mutableState.value.items, page.items)
            mutableState.update {
                it.copy(
                    items = merged,
                    nextKey = page.nextKey,
                    end = pageEnd,
                    initialized = true,
                    loadingMore = false,
                    loadMoreError = null,
                )
            }
        }
    }

    private fun applyLoadMoreFailure(token: Long, error: AppError) {
        synchronized(lock) {
            if (token != generation) return
            mutableState.update {
                it.copy(
                    loadingMore = false,
                    loadMoreError = error,
                )
            }
        }
    }

    private fun onRequestCancelled(token: Long, wasRefresh: Boolean) {
        synchronized(lock) {
            if (token != generation) return
            mutableState.update { state ->
                if (wasRefresh) {
                    state.copy(refreshing = false, loadingMore = false, initialized = true)
                } else {
                    state.copy(loadingMore = false)
                }
            }
        }
    }

    private fun distinct(items: List<Item>): List<Item> {
        if (items.size < 2) return items.toList()
        val seen = HashSet<Any>(items.size)
        val result = ArrayList<Item>(items.size)
        for (item in items) {
            if (seen.add(keyOf(item))) result.add(item)
        }
        return result
    }

    private fun mergeDistinct(existing: List<Item>, incoming: List<Item>): List<Item> {
        if (incoming.isEmpty()) return existing
        val seen = HashSet<Any>(existing.size + incoming.size)
        existing.forEach { seen.add(keyOf(it)) }
        val result = ArrayList<Item>(existing.size + incoming.size)
        result.addAll(existing)
        for (item in incoming) {
            if (seen.add(keyOf(item))) result.add(item)
        }
        return result
    }

    companion object {
        const val DEFAULT_PREFETCH_DISTANCE: Int = 8
    }
}
