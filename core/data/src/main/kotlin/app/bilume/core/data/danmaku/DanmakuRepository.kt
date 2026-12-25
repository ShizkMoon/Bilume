package app.bilume.core.data.danmaku

import app.bilume.core.common.AppError
import app.bilume.core.common.AppException
import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuDecodeResult
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.danmaku.DanmakuSegmentDecoder
import app.bilume.core.network.BiliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap

/** 已解码并缓存的 6 分钟弹幕分段；[segmentIndex] 为从 0 开始的时间轴桶号。 */
data class DanmakuSegment(
    val cid: Long,
    val segmentIndex: Int,
    val items: List<Danmaku>,
    val fetchedAtMs: Long,
)

/**
 * 弹幕分段仓库（docs/danmaku-engine.md §3）。
 *
 * - [loadSegment] 的 `segmentIndex` 是从 0 开始的时间轴桶号（见 [DanmakuProtocolConfig.segmentIndexAt]）；
 *   调用接口时加上 [DanmakuProtocolConfig.SEGMENT_BASE]。该基准来自引擎常量，实际服务端是否从 1 起
 *   仍需 T26 真机抓包校验（docs/danmaku-engine.md §3.1 标注待实网验证）。
 * - 每个 cid 内存 LRU 最多保留 [maxSegmentsPerCid] 段（默认 [DanmakuProtocolConfig.SEGMENT_LRU_CAPACITY]）；
 * - 全局分段缓存最多保留 [maxTotalSegments] 段（默认 [DEFAULT_MAX_TOTAL_SEGMENTS]），
 *   同时受总条目数 [maxTotalItems] 与估算字节数 [maxTotalBytes] 约束，超出均按全局 LRU 淘汰；
 * - 缓存条目超过 [segmentTtlMs]（默认 [DEFAULT_SEGMENT_TTL_MS]）后读取视为未命中并触发重新拉取，`<= 0` 表示不启用 TTL；
 * - 同一 `(cid, segmentIndex)` 的并发请求合并为一个，调用方取消只取消自己的等待；
 * - 失败不写缓存，成功后通过 [updates] 通知订阅方，可直接交给 `DanmakuSession.loadSegment`。
 */
class DanmakuRepository(
    private val api: BiliApi,
    private val scope: CoroutineScope,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val maxSegmentsPerCid: Int = DanmakuProtocolConfig.SEGMENT_LRU_CAPACITY,
    private val maxTotalSegments: Int = DEFAULT_MAX_TOTAL_SEGMENTS,
    private val segmentTtlMs: Long = DEFAULT_SEGMENT_TTL_MS,
    private val maxTotalItems: Int = DEFAULT_MAX_TOTAL_ITEMS,
    private val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
) {
    private data class CacheKey(
        val cid: Long,
        val segmentIndex: Int,
    )

    private data class CachedSegment(
        val segment: DanmakuSegment,
        val estimatedBytes: Long,
    )

    private val cacheLock = Any()
    private val cache = LinkedHashMap<CacheKey, CachedSegment>(64, 0.75f, true)
    /** 按 cid 索引的缓存视图；桶内保持访问顺序，供按 cid 的 O(k) 快照与淘汰使用。 */
    private val cacheByCid = HashMap<Long, LinkedHashMap<Int, CachedSegment>>()
    private var totalItems: Int = 0
    private var totalBytes: Long = 0L
    private val inFlightLock = Any()
    private val inFlight = HashMap<Pair<Long, Int>, Deferred<AppResult<DanmakuSegment>>>()
    private val requestPermits = Semaphore(DanmakuProtocolConfig.MAX_CONCURRENT_REQUESTS)

    private val _updates = MutableSharedFlow<DanmakuSegment>(extraBufferCapacity = 32)
    val updates: SharedFlow<DanmakuSegment> = _updates.asSharedFlow()

    fun cached(cid: Long, segmentIndex: Int): DanmakuSegment? = synchronized(cacheLock) {
        val key = CacheKey(cid, segmentIndex)
        val entry = cache[key] ?: return@synchronized null
        touchCidLocked(cid, segmentIndex)
        val segment = entry.segment
        if (isExpired(segment, clockMs())) {
            removeLocked(key)
            return@synchronized null
        }
        segment
    }

    fun cachedSegments(cid: Long): Map<Int, List<Danmaku>> = synchronized(cacheLock) {
        val entries = cacheByCid[cid] ?: return@synchronized emptyMap<Int, List<Danmaku>>()
        val result = LinkedHashMap<Int, List<Danmaku>>(entries.size)
        val now = clockMs()
        var expired: ArrayList<Int>? = null
        for ((segmentIndex, entry) in entries) {
            if (isExpired(entry.segment, now)) {
                if (expired == null) expired = ArrayList<Int>()
                expired.add(segmentIndex)
            } else {
                result[segmentIndex] = entry.segment.items
            }
        }
        if (expired != null) {
            for (segmentIndex in expired) removeLocked(CacheKey(cid, segmentIndex))
        }
        result
    }

    fun cachedItemCount(cid: Long): Int = synchronized(cacheLock) {
        val entries = cacheByCid[cid] ?: return@synchronized 0
        var count = 0
        val now = clockMs()
        var expired: ArrayList<Int>? = null
        for ((segmentIndex, entry) in entries) {
            if (isExpired(entry.segment, now)) {
                if (expired == null) expired = ArrayList<Int>()
                expired.add(segmentIndex)
            } else {
                count += entry.segment.items.size
            }
        }
        if (expired != null) {
            for (segmentIndex in expired) removeLocked(CacheKey(cid, segmentIndex))
        }
        count
    }

    /** 可消费流：订阅时先发当前缓存，之后每次分段加载成功推送该 cid 的缓存快照。 */
    fun cachedFlow(cid: Long): Flow<Map<Int, List<Danmaku>>> = updates
        .filter { it.cid == cid }
        .map { cachedSegments(cid) }
        .onStart { emit(cachedSegments(cid)) }
        .distinctUntilChanged()
        .flowOn(dispatcherProvider.io)

    suspend fun loadSegment(
        cid: Long,
        segmentIndex: Int,
        durationMs: Long = 0L,
        force: Boolean = false,
    ): AppResult<DanmakuSegment> {
        if (segmentIndex < 0) {
            return AppResult.Failure(AppError.Parse("danmaku.segmentIndex", "negative segment index"))
        }
        if (!force) {
            cached(cid, segmentIndex)?.let { return AppResult.Success(it) }
        }
        val deferred = synchronized(inFlightLock) {
            val key = cid to segmentIndex
            inFlight[key]?.let { return@synchronized it }
            var created: Deferred<AppResult<DanmakuSegment>>? = null
            created = scope.async(dispatcherProvider.io) {
                fetchAndDecode(cid, segmentIndex, durationMs)
            }
            val deferredRef = created
            inFlight[key] = deferredRef
            deferredRef.invokeOnCompletion {
                synchronized(inFlightLock) {
                    if (inFlight[key] === deferredRef) inFlight.remove(key)
                }
            }
            deferredRef
        }
        return deferred.await()
    }

    suspend fun loadSegmentAt(
        cid: Long,
        positionMs: Long,
        durationMs: Long = 0L,
        force: Boolean = false,
    ): AppResult<DanmakuSegment> = loadSegment(
        cid = cid,
        segmentIndex = DanmakuProtocolConfig.segmentIndexAt(positionMs),
        durationMs = durationMs,
        force = force,
    )

    /**
     * 预取当前分段与下一分段：距当前段结束不足 [DanmakuProtocolConfig.PREFETCH_NEXT_REMAINING_MS]
     * （倍速 ≥ [DanmakuProtocolConfig.FAST_PLAYBACK_SPEED] 时为 [DanmakuProtocolConfig.PREFETCH_SECOND_REMAINING_MS]）时拉取下一段。
     */
    suspend fun prefetch(
        cid: Long,
        positionMs: Long,
        durationMs: Long,
        speed: Float = 1f,
    ): List<AppResult<DanmakuSegment>> {
        val safePosition = positionMs.coerceAtLeast(0L)
        val currentIndex = DanmakuProtocolConfig.segmentIndexAt(safePosition)
        val results = ArrayList<AppResult<DanmakuSegment>>(2)
        results.add(loadSegment(cid, currentIndex, durationMs))
        val totalSegments = if (durationMs > 0L) DanmakuProtocolConfig.segmentCount(durationMs) else currentIndex + 2
        val nextIndex = currentIndex + 1
        if (nextIndex < totalSegments) {
            val segmentEndMs = (currentIndex + 1).toLong() * DanmakuProtocolConfig.SEGMENT_DURATION_MS
            val remaining = segmentEndMs - safePosition
            val threshold = if (speed >= DanmakuProtocolConfig.FAST_PLAYBACK_SPEED) {
                DanmakuProtocolConfig.PREFETCH_SECOND_REMAINING_MS
            } else {
                DanmakuProtocolConfig.PREFETCH_NEXT_REMAINING_MS
            }
            if (remaining <= threshold) {
                results.add(loadSegment(cid, nextIndex, durationMs))
            }
        }
        return results
    }

    /** 已缓存分段中模式 1–6 的弹幕时间点，供时间轴本地密度兜底使用。 */
    fun loadedProgressMs(cid: Long): List<Long> = synchronized(cacheLock) {
        val entries = cacheByCid[cid] ?: return@synchronized emptyList<Long>()
        val progress = ArrayList<Long>()
        val now = clockMs()
        var expired: ArrayList<Int>? = null
        for ((segmentIndex, entry) in entries) {
            if (isExpired(entry.segment, now)) {
                if (expired == null) expired = ArrayList<Int>()
                expired.add(segmentIndex)
                continue
            }
            for (item in entry.segment.items) {
                if (item.mode == DanmakuMode.Scroll ||
                    item.mode == DanmakuMode.Bottom ||
                    item.mode == DanmakuMode.Top ||
                    item.mode == DanmakuMode.Reverse
                ) {
                    progress += item.progressMs.toLong()
                }
            }
        }
        if (expired != null) {
            for (segmentIndex in expired) removeLocked(CacheKey(cid, segmentIndex))
        }
        progress
    }

    fun clear(cid: Long) {
        synchronized(cacheLock) {
            val entries = cacheByCid[cid] ?: return@synchronized
            val segmentIndexes = ArrayList(entries.keys)
            for (segmentIndex in segmentIndexes) {
                removeLocked(CacheKey(cid, segmentIndex))
            }
        }
        cancelInFlight { it.first == cid }
    }

    fun clearAll() {
        synchronized(cacheLock) {
            cache.clear()
            cacheByCid.clear()
            totalItems = 0
            totalBytes = 0L
        }
        cancelInFlight { true }
    }

    private suspend fun fetchAndDecode(
        cid: Long,
        segmentIndex: Int,
        durationMs: Long,
    ): AppResult<DanmakuSegment> {
        val apiIndex = segmentIndex + DanmakuProtocolConfig.SEGMENT_BASE
        val bytesResult = requestPermits.withPermit {
            try {
                api.danmakuSegment(cid = cid, segIndex = apiIndex, wbi = false)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                return AppResult.Failure(app.bilume.core.common.AppError.Unknown(throwable))
            }
        }
        val bytes = when (bytesResult) {
            is AppResult.Success -> bytesResult.value
            is AppResult.Failure -> return bytesResult
        }
        val decoded = withContext(dispatcherProvider.default) {
            DanmakuSegmentDecoder.decode(bytes, durationMs)
        }
        val segment = when (decoded) {
            is DanmakuDecodeResult.Success -> DanmakuSegment(
                cid = cid,
                segmentIndex = segmentIndex,
                items = decoded.items,
                fetchedAtMs = clockMs(),
            )
            is DanmakuDecodeResult.Failure -> {
                return AppResult.Failure(
                    AppError.Parse(
                        path = "danmaku.segment[$cid:$segmentIndex]",
                        cause = decoded.error.name,
                    ),
                )
            }
        }
        putCache(segment)
        _updates.tryEmit(segment)
        return AppResult.Success(segment)
    }

    private fun putCache(segment: DanmakuSegment) {
        synchronized(cacheLock) {
            val key = CacheKey(segment.cid, segment.segmentIndex)
            removeLocked(key)
            val entry = CachedSegment(segment, estimateBytes(segment.items))
            cache[key] = entry
            cacheByCid.getOrPut(segment.cid) { LinkedHashMap(8, 0.75f, true) }[segment.segmentIndex] = entry
            totalItems += segment.items.size
            totalBytes += entry.estimatedBytes
            evictLocked()
        }
    }

    private fun isExpired(segment: DanmakuSegment, nowMs: Long): Boolean =
        segmentTtlMs > 0L && nowMs - segment.fetchedAtMs >= segmentTtlMs

    private fun touchCidLocked(cid: Long, segmentIndex: Int) {
        cacheByCid[cid]?.get(segmentIndex)
    }

    private fun removeLocked(key: CacheKey): CachedSegment? {
        val removed = cache.remove(key) ?: return null
        unlinkLocked(key, removed)
        return removed
    }

    /** 同步移除按 cid 索引与全局计数；调用方负责先从 [cache] 删除。 */
    private fun unlinkLocked(key: CacheKey, entry: CachedSegment) {
        val entries = cacheByCid[key.cid]
        if (entries != null) {
            entries.remove(key.segmentIndex)
            if (entries.isEmpty()) cacheByCid.remove(key.cid)
        }
        totalItems -= entry.segment.items.size
        totalBytes -= entry.estimatedBytes
        if (totalItems < 0) totalItems = 0
        if (totalBytes < 0L) totalBytes = 0L
    }

    private fun evictLocked() {
        val perCidLimit = maxSegmentsPerCid.coerceAtLeast(1)
        if (cacheByCid.isNotEmpty()) {
            val overLimit = ArrayList<Long>()
            for ((cid, entries) in cacheByCid) {
                if (entries.size > perCidLimit) overLimit.add(cid)
            }
            for (cid in overLimit) {
                val entries = cacheByCid[cid] ?: continue
                while (entries.size > perCidLimit) {
                    val oldestIndex = entries.keys.firstOrNull() ?: break
                    removeLocked(CacheKey(cid, oldestIndex))
                }
            }
        }
        val totalLimit = maxTotalSegments.coerceAtLeast(1)
        val itemLimit = maxTotalItems.coerceAtLeast(0)
        val byteLimit = maxTotalBytes.coerceAtLeast(0L)
        val totalIterator = cache.entries.iterator()
        while (totalIterator.hasNext() &&
            (cache.size > totalLimit || totalItems > itemLimit || totalBytes > byteLimit)
        ) {
            val entry = totalIterator.next()
            totalIterator.remove()
            unlinkLocked(entry.key, entry.value)
        }
    }

    private fun estimateBytes(items: List<Danmaku>): Long {
        var bytes = SEGMENT_OVERHEAD_BYTES
        for (index in items.indices) {
            val item = items[index]
            bytes += ENTRY_OVERHEAD_BYTES +
                (item.content.length + item.midHash.length + item.action.length +
                    item.idStr.length + (item.animationJson?.length ?: 0)) * 2L
        }
        return bytes
    }

    private fun cancelInFlight(predicate: (Pair<Long, Int>) -> Boolean) {
        val toCancel = synchronized(inFlightLock) {
            inFlight.entries.filter { predicate(it.key) }.map { it.value to it.key }
        }
        toCancel.forEach { (deferred, key) ->
            deferred.cancel()
            synchronized(inFlightLock) {
                if (inFlight[key] === deferred) inFlight.remove(key)
            }
        }
    }

    companion object {
        /** 单测与调用方可引用的 API 分段基准说明。 */
        const val API_SEGMENT_INDEX_BASE: Int = DanmakuProtocolConfig.SEGMENT_BASE

        /**
         * 全局分段缓存上限：6 个 cid × 每 cid 8 段，可覆盖约 4.8 小时连续播放；
         * 单个条目按协议上限 6000 条计，避免长期播放/切集在内存里堆积分段。
         */
        const val DEFAULT_MAX_TOTAL_SEGMENTS: Int = 48

        /** 缓存分段有效期 10 分钟；过期后重新拉取，避免长时间停留拿到陈旧弹幕池。 */
        const val DEFAULT_SEGMENT_TTL_MS: Long = 10 * 60 * 1000L

        /** 全局缓存条目上限：默认 48 段 × 500 条的平均占用。 */
        const val DEFAULT_MAX_TOTAL_ITEMS: Int = 24_000

        /** 全局缓存估算字节上限（8MB）：按对象头与字符串内容估算。 */
        const val DEFAULT_MAX_TOTAL_BYTES: Long = 8L * 1024 * 1024

        private const val SEGMENT_OVERHEAD_BYTES: Long = 128L
        private const val ENTRY_OVERHEAD_BYTES: Long = 160L
    }
}
