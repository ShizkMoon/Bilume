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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 视频详情与连播队列仓库。
 *
 * - 详情与相关推荐分别使用独立的内存 LRU 缓存，成功结果在 [DETAIL_CACHE_TTL_SEC] 内有效；
 * - 详情与相关推荐各自用 SingleFlight 合并同一 bvid 的并发请求，失败不写缓存；
 * - 相关推荐成功时同步更新已缓存详情的内存与 Room 数据，供连播队列使用；
 * - 注入 [VideoDetailDao] 时把详情 JSON 写入 Room（失败不阻断主流程）；
 * - 实现 [PlaybackQueueSource]：分P 依次成队列，随后追加相关推荐中带 cid 的条目。
 */
class VideoRepository(
    private val api: BiliApi,
    private val videoDetailDao: VideoDetailDao? = null,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockSec: () -> Long = { System.currentTimeMillis() / 1000L },
) : PlaybackQueueSource {

    private data class DetailCacheEntry(
        val detail: VideoDetail,
        val fetchedAtSec: Long,
    )

    private data class RelatedCacheEntry(
        val related: List<VideoSummary>,
        val fetchedAtSec: Long,
    )

    private val detailCache = object : LinkedHashMap<String, DetailCacheEntry>(
        DETAIL_LRU_CAPACITY,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, DetailCacheEntry>?): Boolean =
            size > DETAIL_LRU_CAPACITY
    }

    private val relatedCache = object : LinkedHashMap<String, RelatedCacheEntry>(
        DETAIL_LRU_CAPACITY,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RelatedCacheEntry>?): Boolean =
            size > DETAIL_LRU_CAPACITY
    }

    /** 由 [detailCache] 的锁保护；[clearMemory] 递增，阻止旧请求回来后再写入已清空的缓存。 */
    private var memoryGeneration: Long = 0L
    private val detailFlight = SingleFlight<String, VideoDetail>()
    private val relatedFlight = SingleFlight<String, List<VideoSummary>>()

    fun cachedDetail(bvid: String): VideoDetail? = synchronized(detailCache) {
        val entry = detailCache[bvid]
        when {
            entry == null -> null
            clockSec() - entry.fetchedAtSec < DETAIL_CACHE_TTL_SEC -> entry.detail
            else -> {
                detailCache.remove(bvid)
                null
            }
        }
    }

    fun cachedAid(bvid: String): Long? = cachedDetail(bvid)?.aid?.takeIf { it > 0L }

    private fun cachedRelated(bvid: String): List<VideoSummary>? = synchronized(detailCache) {
        val entry = relatedCache[bvid]
        when {
            entry == null -> null
            clockSec() - entry.fetchedAtSec < DETAIL_CACHE_TTL_SEC -> entry.related
            else -> {
                relatedCache.remove(bvid)
                null
            }
        }
    }

    suspend fun detail(bvid: String, forceRefresh: Boolean = false): AppResult<VideoDetail> {
        if (bvid.isBlank()) {
            return AppResult.Failure(app.bilume.core.data.support.unsupportedEndpoint("bvid 不能为空"))
        }
        if (!forceRefresh) {
            cachedDetail(bvid)?.let { return AppResult.Success(it) }
        }
        val generation = synchronized(detailCache) { memoryGeneration }
        return withContext(dispatcherProvider.io) {
            runCatchingApp {
                detailFlight.run(bvid) {
                    if (!forceRefresh) {
                        cachedDetail(bvid)?.let { return@run it }
                    }
                    fetchAndCache(bvid, generation)
                }
            }
        }
    }

    private suspend fun fetchAndCache(bvid: String, generation: Long): VideoDetail {
        val result = api.videoView(bvid)
        val raw = when (result) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> throw app.bilume.core.common.AppException(result.error)
        }
        val currentBvid = raw.bvid.ifBlank { bvid }
        val detail = raw.copy(
            related = cachedRelated(currentBvid) ?: sanitizeRelated(raw.related, currentBvid),
        )
        putMemory(detail, generation)
        persistBestEffort(detail)
        return detail
    }

    /**
     * 独立拉取相关推荐，不请求 `videoView`、不等待详情；成功后回写详情缓存（含连播队列数据）。
     * 失败不改动已缓存列表，由调用方静默保留旧值或提示刷新失败。
     */
    suspend fun related(bvid: String, forceRefresh: Boolean = false): AppResult<List<VideoSummary>> {
        val normalizedBvid = bvid.trim()
        if (normalizedBvid.isEmpty()) {
            return AppResult.Failure(app.bilume.core.data.support.unsupportedEndpoint("bvid 不能为空"))
        }
        if (!forceRefresh) {
            cachedRelated(normalizedBvid)?.let { return AppResult.Success(it) }
        }
        val generation = synchronized(detailCache) { memoryGeneration }
        return withContext(dispatcherProvider.io) {
            runCatchingApp {
                relatedFlight.run(normalizedBvid) {
                    if (!forceRefresh) {
                        cachedRelated(normalizedBvid)?.let { return@run it }
                    }
                    fetchRelatedAndCache(normalizedBvid, generation)
                }
            }
        }
    }

    private suspend fun fetchRelatedAndCache(bvid: String, generation: Long): List<VideoSummary> {
        val result = api.videoRelated(bvid)
        val raw = when (result) {
            is AppResult.Success -> result.value
            is AppResult.Failure -> throw app.bilume.core.common.AppException(result.error)
        }
        val related = sanitizeRelated(raw, bvid)
        putRelated(bvid, related, generation)
        updateCachedDetailRelated(bvid, related, generation)
        return related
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
        synchronized(detailCache) {
            memoryGeneration++
            detailCache.clear()
            relatedCache.clear()
        }
        detailFlight.clear()
        relatedFlight.clear()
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

    private fun putMemory(detail: VideoDetail, generation: Long) {
        if (detail.bvid.isBlank()) return
        synchronized(detailCache) {
            if (generation != memoryGeneration) return
            detailCache[detail.bvid] = DetailCacheEntry(detail, clockSec())
        }
    }

    private fun putRelated(bvid: String, related: List<VideoSummary>, generation: Long) {
        if (bvid.isBlank()) return
        synchronized(detailCache) {
            if (generation != memoryGeneration) return
            relatedCache[bvid] = RelatedCacheEntry(related, clockSec())
        }
    }

    private suspend fun updateCachedDetailRelated(
        bvid: String,
        related: List<VideoSummary>,
        generation: Long,
    ) {
        val updated = synchronized(detailCache) {
            if (generation != memoryGeneration) return@synchronized null
            val entry = detailCache[bvid] ?: return@synchronized null
            val next = entry.detail.copy(related = related)
            detailCache[bvid] = entry.copy(detail = next)
            next
        }
        if (updated != null) {
            persistBestEffort(updated)
            return
        }
        persistRelatedToRoom(bvid, related, generation)
    }

    private suspend fun persistRelatedToRoom(
        bvid: String,
        related: List<VideoSummary>,
        generation: Long,
    ) {
        val dao = videoDetailDao ?: return
        try {
            val existing = dao.get(bvid) ?: return
            if (synchronized(detailCache) { generation != memoryGeneration }) return
            val decoded = app.bilume.core.data.support.parseJsonObject(existing.payload)?.let(VideoJsonCodec::decodeDetail)
                ?: return
            val payload = VideoJsonCodec.encodeDetail(decoded.copy(related = related)).toString()
            dao.upsert(VideoDetailEntity(bvid = bvid, payload = payload, updatedAtSec = clockSec()))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Room 缓存是可选加速层，写失败不影响相关推荐返回。
        }
    }

    private fun sanitizeRelated(items: List<VideoSummary>, currentBvid: String): List<VideoSummary> {
        val current = currentBvid.trim()
        val seen = HashSet<String>()
        return items.mapNotNull { item ->
            val bvid = item.bvid.trim()
            if (bvid.isEmpty() || bvid == current || !seen.add(bvid)) {
                null
            } else {
                if (bvid == item.bvid) item else item.copy(bvid = bvid)
            }
        }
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

        /**
         * 详情内存缓存 TTL：5 分钟。详情（标题、统计、分P）变化慢，
         * 5 分钟在减少重复请求与避免展示过期数据之间折中；到期后重新请求并刷新缓存。
         */
        const val DETAIL_CACHE_TTL_SEC: Long = 5 * 60L
    }
}

/**
 * 同 key 并发调用共享一次执行：首个调用执行 [block]，其余调用等待同一结果。
 * leader 被取消时等待者重新竞争执行，避免把取消扩散给无关调用方。
 * [clear] 只丢弃在途索引，已有等待者仍拿到原结果，新调用开启新的执行。
 */
private class SingleFlight<K, V> {
    private val lock = Any()
    private val inFlight = HashMap<K, CompletableDeferred<V>>()

    suspend fun run(key: K, block: suspend () -> V): V {
        while (true) {
            val deferred: CompletableDeferred<V>
            val isLeader: Boolean
            synchronized(lock) {
                val existing = inFlight[key]
                if (existing != null && !existing.isCancelled) {
                    deferred = existing
                    isLeader = false
                } else {
                    deferred = CompletableDeferred()
                    inFlight[key] = deferred
                    isLeader = true
                }
            }
            if (!isLeader) {
                try {
                    return deferred.await()
                } catch (cancellation: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            return try {
                val value = block()
                deferred.complete(value)
                value
            } catch (cancellation: CancellationException) {
                deferred.cancel()
                throw cancellation
            } catch (throwable: Throwable) {
                deferred.completeExceptionally(throwable)
                throw throwable
            } finally {
                synchronized(lock) {
                    if (inFlight[key] === deferred) inFlight.remove(key)
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) { inFlight.clear() }
    }
}
