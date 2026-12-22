package app.bilume.core.data.dynamic

import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.PageResult
import app.bilume.core.common.runCatchingApp
import app.bilume.core.model.DynamicItem
import app.bilume.core.network.BiliApi
import app.bilume.core.network.DynamicPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext

/**
 * 关注动态流仓库：基于 `offset` 的游标分页，按 [DynamicItem.id] 去重。
 *
 * 动态条目类型映射由网络层完成，未知类型保留为 [DynamicItem.Unknown]。
 */
class DynamicRepository(
    private val api: BiliApi,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
) {
    fun createPager(scope: CoroutineScope): CursorPager<String, DynamicItem> = CursorPager(
        scope = scope,
        keyOf = { it.id },
        load = { offset ->
            val page = when (val fetched = feed(offset)) {
                is AppResult.Success -> fetched.value
                is AppResult.Failure -> throw AppException(fetched.error)
            }
            val next = page.offset?.takeIf { it.isNotBlank() }
            val end = !page.hasMore || next == null || page.items.isEmpty()
            PageResult(
                items = page.items,
                nextKey = if (end) null else next,
                end = end,
            )
        },
        dispatcher = dispatcherProvider.io,
    )

    suspend fun feed(offset: String? = null): AppResult<DynamicPage> =
        withContext(dispatcherProvider.io) {
            runCatchingApp {
                when (val result = api.dynamicFeed(offset)) {
                    is AppResult.Success -> result.value
                    is AppResult.Failure -> throw AppException(result.error)
                }
            }
        }
}
