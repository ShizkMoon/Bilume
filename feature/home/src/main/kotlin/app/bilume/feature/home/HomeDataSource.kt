package app.bilume.feature.home

import app.bilume.core.common.CursorPager
import app.bilume.core.data.feed.FeedRepository
import app.bilume.core.data.feed.FeedSnapshot
import app.bilume.core.data.feed.FeedTab
import app.bilume.core.data.library.LibraryRepository
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.VideoCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

/**
 * 首页数据源适配接口：分页器与首屏快照。
 *
 * 生产实现 [RepositoryHomeFeedSource] 转调 core:data 的 [FeedRepository]；测试用 fake 提供
 * 可控的分页与快照，不伪造仓库不存在的接口。
 */
internal interface HomeFeedSource {
    fun createPager(scope: CoroutineScope, tab: FeedTab): CursorPager<String, VideoCard>

    suspend fun getSnapshot(tab: FeedTab): FeedSnapshot?
}

internal class RepositoryHomeFeedSource(
    private val repository: FeedRepository,
) : HomeFeedSource {
    override fun createPager(scope: CoroutineScope, tab: FeedTab): CursorPager<String, VideoCard> =
        repository.createPager(scope, tab)

    override suspend fun getSnapshot(tab: FeedTab): FeedSnapshot? = repository.getSnapshot(tab)
}

/** 观看历史来源，用于首页“继续观看”区块；测试可替换为内存实现。 */
internal fun interface HomeHistorySource {
    fun observeHistory(limit: Int): Flow<List<HistoryItem>>
}

internal class LibraryHomeHistorySource(
    private val repository: LibraryRepository,
) : HomeHistorySource {
    override fun observeHistory(limit: Int): Flow<List<HistoryItem>> =
        repository.observeHistory(limit)
}
