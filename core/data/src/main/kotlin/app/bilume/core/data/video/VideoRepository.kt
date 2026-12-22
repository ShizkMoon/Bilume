package app.bilume.core.data.video

import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.runCatchingApp
import app.bilume.core.data.support.VideoJsonCodec
import app.bilume.core.database.dao.VideoDetailDao
import app.bilume.core.database.entity.VideoDetailEntity
import app.bilume.core.model.VideoDetail
import app.bilume.core.model.VideoSummary
import app.bilume.core.network.BiliApi
import app.bilume.core.player.PlaybackQueueItem
import app.bilume.core.player.PlaybackQueueSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * 视频详情与连播队列仓库。
 *
 * - 详情内存 LRU 保存最近 [DETAIL_LRU_CAPACITY] 个 bvid；
 * - 注入 [VideoDetailDao] 时把详情 JSON 写入 Room（失败不阻断主流程）；
 * - 实现 [PlaybackQueueSource]：分P 依次成队列，随后追加相关推荐中带 cid 的条目。
 *
 * 说明：`BiliApi.videoView` 当前不返回相关推荐，`VideoDetail.related` 为空时队列只含分P。
 */
class VideoRepository(
    private val api: BiliApi,
    private val videoDetailDao: VideoDetailDao? = null,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
) : PlaybackQueueSource {

    private val detailCache = object : LinkedHashMap<String, VideoDetail>(
        DETAIL_LRU_CAPACITY,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VideoDetail>?): Boolean =
            size > DETAIL_LRU_CAPACITY
    }

    fun cachedDetail(bvid: String): VideoDetail? = synchronized(detailCache) { detailCache[bvid] }

    fun cachedAid(bvid: String): Long? = cachedDetail(bvid)?.aid?.takeIf { it > 0L }

    suspend fun detail(bvid: String, forceRefresh: Boolean = false): AppResult<VideoDetail> {
        if (bvid.isBlank()) {
            return AppResult.Failure(app.bilume.core.data.support.unsupportedEndpoint("bvid 不能为空"))
        }
        if (!forceRefresh) {
            synchronized(detailCache) { detailCache[bvid] }?.let { return AppResult.Success(it) }
        }
        return withContext(dispatcherProvider.io) {
            runCatchingApp {
                val result = api.videoView(bvid)
                val detail = when (result) {
                    is AppResult.Success -> result.value
                    is AppResult.Failure -> throw app.bilume.core.common.AppException(result.error)
                }
                putMemory(detail)
                persistBestEffort(detail)
                detail
            }
        }
    }

    suspend fun related(bvid: String, forceRefresh: Boolean = false): AppResult<List<VideoSummary>> =
        when (val result = detail(bvid, forceRefresh)) {
            is AppResult.Success -> AppResult.Success(result.value.related)
            is AppResult.Failure -> AppResult.Failure(result.error)
        }

    /** 从 Room 读取详情缓存（用于首屏占位或离线回退）；损坏 payload 返回 null。 */
    suspend fun cachedDetailFromRoom(bvid: String): VideoDetail? {
        val dao = videoDetailDao ?: return null
        return try {
            val entity = dao.get(bvid) ?: return null
            val root = app.bilume.core.data.support.parseJsonObject(entity.payload) ?: return null
            VideoJsonCodec.decodeDetail(root)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun loadQueue(bvid: String, cid: Long): List<PlaybackQueueItem> {
        val detail = when (val result = detail(bvid)) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> cachedDetailFromRoom(bvid) ?: return emptyList()
        }
        return buildQueue(detail, currentCid = cid)
    }

    override suspend fun nextAfter(item: PlaybackQueueItem): PlaybackQueueItem? {
        val queue = loadQueue(item.bvid, item.cid)
        if (queue.isEmpty()) return null
        val index = queue.indexOfFirst { it.bvid == item.bvid && it.cid == item.cid }
        if (index >= 0) return queue.getOrNull(index + 1)
        val fallback = queue.indexOfFirst { it.bvid == item.bvid }
        if (fallback >= 0) return queue.getOrNull(fallback + 1)
        return null
    }

    fun clearMemory() {
        synchronized(detailCache) { detailCache.clear() }
    }

    suspend fun clearRoomCache() {
        try {
            videoDetailDao?.clear()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // 清理失败不抛出。
        }
    }

    private fun buildQueue(detail: VideoDetail, currentCid: Long): List<PlaybackQueueItem> {
        val items = ArrayList<PlaybackQueueItem>()
        val seen = HashSet<Pair<String, Long>>()
        if (detail.pages.isNotEmpty()) {
            for (page in detail.pages) {
                if (page.cid <= 0L) continue
                val key = detail.bvid to page.cid
                if (!seen.add(key)) continue
                items.add(
                    PlaybackQueueItem(
                        bvid = detail.bvid,
                        cid = page.cid,
                        qn = 0,
                        title = page.title.ifBlank { detail.title },
                    ),
                )
            }
        }
        if (items.isEmpty() && detail.bvid.isNotBlank() && (detail.cid > 0L || currentCid > 0L)) {
            val cid = if (detail.cid > 0L) detail.cid else currentCid
            items.add(PlaybackQueueItem(bvid = detail.bvid, cid = cid, qn = 0, title = detail.title))
        }
        for (related in detail.related) {
            if (related.bvid.isBlank() || related.bvid == detail.bvid) continue
            if (related.cid <= 0L) continue
            val key = related.bvid to related.cid
            if (!seen.add(key)) continue
            items.add(
                PlaybackQueueItem(
                    bvid = related.bvid,
                    cid = related.cid,
                    qn = 0,
                    title = related.title,
                ),
            )
        }
        return items
    }

    private fun putMemory(detail: VideoDetail) {
        if (detail.bvid.isBlank()) return
        synchronized(detailCache) { detailCache[detail.bvid] = detail }
    }

    private suspend fun persistBestEffort(detail: VideoDetail) {
        val dao = videoDetailDao ?: return
        try {
            val payload = VideoJsonCodec.encodeDetail(detail).toString()
            dao.upsert(
                VideoDetailEntity(
                    bvid = detail.bvid,
                    payload = payload,
                    updatedAtSec = clockSec(),
                ),
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Room 缓存是可选加速层，写失败不影响详情返回。
        }
    }

    companion object {
        const val DETAIL_LRU_CAPACITY: Int = 8
    }
}
