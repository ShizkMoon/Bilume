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
 * - 每个 cid 内存 LRU 最多保留 [DanmakuProtocolConfig.SEGMENT_LRU_CAPACITY] 段；
 * - 同一 `(cid, segmentIndex)` 的并发请求合并为一个，调用方取消只取消自己的等待；
 * - 失败不写缓存，成功后通过 [updates] 通知订阅方，可直接交给 `DanmakuSession.loadSegment`。
 */
class DanmakuRepository(
    private val api: BiliApi,
    private val scope: CoroutineScope,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val cacheLock = Any()
    private val cache = HashMap<Long, LinkedHashMap<Int, DanmakuSegment>>()
    private val inFlightLock = Any()
    private val inFlight = HashMap<Pair<Long, Int>, Deferred<AppResult<DanmakuSegment>>>()
    private val requestPermits = Semaphore(DanmakuProtocolConfig.MAX_CONCURRENT_REQUESTS)

    private val _updates = MutableSharedFlow<DanmakuSegment>(extraBufferCapacity = 32)
    val updates: SharedFlow<DanmakuSegment> = _updates.asSharedFlow()

    fun cached(cid: Long, segmentIndex: Int): DanmakuSegment? = synchronized(cacheLock) {
        cache[cid]?.get(segmentIndex)
    }

    fun cachedSegments(cid: Long): Map<Int, List<Danmaku>> = synchronized(cacheLock) {
        val lru = cache[cid] ?: return emptyMap()
        lru.entries.associate { (index, segment) -> index to segment.items }
    }

    fun cachedItemCount(cid: Long): Int = synchronized(cacheLock) {
        cache[cid]?.values?.sumOf { it.items.size } ?: 0
    }

    /** 可消费流：订阅时先发当前缓存，之后每次分段加载成功推送该 cid 的缓存快照。 */
    fun cachedFlow(cid: Long): Flow<Map<Int, List<Danmaku>>> = updates
        .filter { it.cid == cid }
        .map { cachedSegments(cid) }
        .onStart { emit(cachedSegments(cid)) }
        .distinctUntilChanged()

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
        val lru = cache[cid] ?: return emptyList()
        lru.values.flatMap { segment ->
            segment.items.asSequence()
                .filter { it.mode == DanmakuMode.Scroll || it.mode == DanmakuMode.Bottom || it.mode == DanmakuMode.Top || it.mode == DanmakuMode.Reverse }
                .map { it.progressMs.toLong() }
                .toList()
        }
    }

    fun clear(cid: Long) {
        synchronized(cacheLock) { cache.remove(cid) }
        cancelInFlight { it.first == cid }
    }

    fun clearAll() {
        synchronized(cacheLock) { cache.clear() }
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
            val lru = cache.getOrPut(segment.cid) {
                object : LinkedHashMap<Int, DanmakuSegment>(DanmakuProtocolConfig.SEGMENT_LRU_CAPACITY, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, DanmakuSegment>?): Boolean =
                        size > DanmakuProtocolConfig.SEGMENT_LRU_CAPACITY
                }
            }
            lru[segment.segmentIndex] = segment
        }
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
    }
}
