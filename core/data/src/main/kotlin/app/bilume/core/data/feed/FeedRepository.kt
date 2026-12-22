package app.bilume.core.data.feed

import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.CursorPager
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.PageResult
import app.bilume.core.common.onFailure
import app.bilume.core.common.runCatchingApp
import app.bilume.core.database.DatabaseCacheTtl
import app.bilume.core.database.dao.FeedSnapshotDao
import app.bilume.core.database.entity.FeedSnapshotEntity
import app.bilume.core.model.FeedItem
import app.bilume.core.model.FeedPage
import app.bilume.core.model.VideoCard
import app.bilume.core.network.BiliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicReference

/** 首页两个数据源；[key] 同时用作 Room 快照主键。 */
enum class FeedTab(val key: String) {
    Recommend("recommend"),
    Popular("popular"),
}

data class FeedSnapshot(
    val cards: List<VideoCard>,
    val nextKey: String?,
    val end: Boolean,
    val savedAtSec: Long,
)

/**
 * 首页推荐 / 热门仓库。
 *
 * - 分页使用 [CursorPager]，按 bvid 去重并过滤非视频卡片；
 * - 首屏快照写入 Room `feed_snapshots`，payload 为独立 DTO，默认 24h 过期，损坏整行丢弃；
 * - stale-while-revalidate：UI 先用 [getSnapshot] 渲染，再调用 [createPager] 并 `refresh()`，
 *   首屏刷新成功时自动原子覆盖快照；刷新失败时 pager 保留旧条目。
 */
class FeedRepository(
    private val api: BiliApi,
    private val snapshotDao: FeedSnapshotDao? = null,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
    private val snapshotTtlSec: Long = DatabaseCacheTtl.FEED_SNAPSHOT_SEC,
) {
    fun createPager(
        scope: CoroutineScope,
        tab: FeedTab = FeedTab.Recommend,
    ): CursorPager<String, VideoCard> = CursorPager(
        scope = scope,
        keyOf = { it.bvid },
        dispatcher = dispatcherProvider.io,
        load = { key -> loadPage(tab, key) },
    )

    /** 读取首屏快照；过期、损坏或读取失败时丢弃并返回 null。 */
    suspend fun getSnapshot(tab: FeedTab = FeedTab.Recommend): FeedSnapshot? {
        val dao = snapshotDao ?: return null
        return try {
            val entity = dao.get(tab.key) ?: return null
            val now = clockSec()
            if (now - entity.savedAtSec >= snapshotTtlSec || entity.savedAtSec > now) {
                runCatchingDao { dao.delete(tab.key) }
                return null
            }
            val payload = FeedSnapshotCodec.decode(entity.payload)
            if (payload == null) {
                runCatchingDao { dao.delete(tab.key) }
                return null
            }
            val cards = dedupeCards(payload.cards)
            if (cards.isEmpty() && payload.cards.isNotEmpty()) {
                runCatchingDao { dao.delete(tab.key) }
                return null
            }
            FeedSnapshot(
                cards = cards,
                nextKey = payload.nextKey,
                end = payload.end,
                savedAtSec = entity.savedAtSec,
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
    }

    suspend fun saveSnapshot(
        tab: FeedTab,
        cards: List<VideoCard>,
        nextKey: String?,
        end: Boolean,
    ): AppResult<Unit> = runCatchingApp {
        val dao = snapshotDao ?: return@runCatchingApp
        val filtered = dedupeCards(cards)
        val payload = FeedSnapshotCodec.encode(filtered, nextKey, end)
        dao.upsert(
            FeedSnapshotEntity(
                tab = tab.key,
                payload = payload,
                nextKey = nextKey,
                end = end,
                savedAtSec = clockSec(),
            ),
        )
    }

    /** 直接刷新第一页并写入快照（供不创建 pager 的调用方使用）。 */
    suspend fun refresh(tab: FeedTab = FeedTab.Recommend): AppResult<FeedSnapshot> = runCatchingApp {
        val page = fetchPage(tab, null)
        val cards = filterAndDedupe(page.items)
        val nextKey = nextKeyFor(tab, null, page, cards)
        val end = page.end || nextKey == null
        val savedAtSec = clockSec()
        saveSnapshot(tab, cards, nextKey, end).onFailure { error ->
            throw AppException(error)
        }
        FeedSnapshot(cards = cards, nextKey = nextKey, end = end, savedAtSec = savedAtSec)
    }

    suspend fun clearSnapshots(): AppResult<Unit> = runCatchingApp {
        snapshotDao?.clear()
    }

    private suspend fun loadPage(tab: FeedTab, key: String?): PageResult<String, VideoCard> {
        val page = fetchPage(tab, key)
        val cards = filterAndDedupe(page.items)
        val nextKey = nextKeyFor(tab, key, page, cards)
        val end = page.end || nextKey == null
        if (key == null) {
            persistSnapshotBestEffort(tab, cards, nextKey, end)
        }
        return PageResult(items = cards, nextKey = if (end) null else nextKey, end = end)
    }

    private suspend fun fetchPage(tab: FeedTab, key: String?): FeedPage {
        val result = when (tab) {
            FeedTab.Recommend -> api.feedRecommend(key = key, refresh = key == null)
            FeedTab.Popular -> {
                val pageNumber = key?.toIntOrNull() ?: 1
                api.popular(page = pageNumber.coerceAtLeast(1))
            }
        }
        return when (result) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> throw AppException(result.error)
        }
    }

    private fun nextKeyFor(
        tab: FeedTab,
        requestedKey: String?,
        page: FeedPage,
        cards: List<VideoCard>,
    ): String? = when (tab) {
        FeedTab.Recommend -> page.nextKey?.takeIf { it.isNotBlank() }
        FeedTab.Popular -> {
            if (page.end || cards.isEmpty()) {
                null
            } else {
                val current = requestedKey?.toIntOrNull() ?: 1
                (current + 1).toString()
            }
        }
    }

    private suspend fun persistSnapshotBestEffort(
        tab: FeedTab,
        cards: List<VideoCard>,
        nextKey: String?,
        end: Boolean,
    ) {
        if (snapshotDao == null) return
        try {
            saveSnapshot(tab, cards, nextKey, end)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 快照是首屏加速缓存，写入失败不影响网络分页结果。
        }
    }

    private suspend fun runCatchingDao(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 损坏快照的清理失败无需中断读取。
        }
    }

    /** 可观察的快照流（原始 payload 解码后过滤去重；损坏/过期视为空）。 */
    fun observeSnapshot(tab: FeedTab = FeedTab.Recommend): Flow<List<VideoCard>>? {
        val dao = snapshotDao ?: return null
        return dao.observe(tab.key).map { entity ->
            if (entity == null) return@map emptyList()
            val now = clockSec()
            if (now - entity.savedAtSec >= snapshotTtlSec || entity.savedAtSec > now) return@map emptyList()
            FeedSnapshotCodec.decode(entity.payload)?.let { dedupeCards(it.cards) }.orEmpty()
        }
    }

    companion object {
        /** 仅保留视频卡片，按 bvid 去重（保留首次出现顺序）。 */
        fun filterAndDedupe(items: List<FeedItem>): List<VideoCard> {
            val seen = HashSet<String>()
            val result = ArrayList<VideoCard>(items.size)
            for (item in items) {
                val video = (item as? FeedItem.Video)?.video ?: continue
                if (video.bvid.isBlank()) continue
                if (!seen.add(video.bvid)) continue
                result.add(video)
            }
            return result
        }

        fun dedupeCards(cards: List<VideoCard>): List<VideoCard> {
            val seen = HashSet<String>()
            val result = ArrayList<VideoCard>(cards.size)
            for (card in cards) {
                if (card.bvid.isBlank()) continue
                if (!seen.add(card.bvid)) continue
                result.add(card)
            }
            return result
        }
    }
}
