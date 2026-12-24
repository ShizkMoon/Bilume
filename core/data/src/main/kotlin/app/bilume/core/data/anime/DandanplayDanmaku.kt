package app.bilume.core.data.anime

import app.bilume.core.common.AppResult
import app.bilume.core.common.DefaultDispatcherProvider
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.common.toAppError
import app.bilume.core.danmaku.Danmaku
import app.bilume.core.danmaku.DanmakuDisplayLimits
import app.bilume.core.danmaku.DanmakuMode
import app.bilume.core.danmaku.DanmakuProtocolConfig
import app.bilume.core.network.anime.DandanplayComment
import java.security.MessageDigest
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * 弹弹play 弹幕按 episodeId 的有界缓存。
 *
 * - 每个 episode 缓存整份已映射弹幕列表（按段分桶、排序规范化），最多 [maxEpisodes] 个，
 *   超限按 LRU 淘汰；过期条目在读写时清除，不占用新鲜条目的容量；
 * - 超过 [ttlMs]（默认 10 分钟）视为未命中并重新拉取，`<= 0` 不启用 TTL；
 * - 同一 episodeId 的并发请求合并为一个，失败不缓存；映射、分桶与排序在 IO 线程完成；
 * - 配置变更调用 [invalidate]，在途旧请求不会写回缓存。
 */
internal class DandanplayDanmakuCache(
    private val scope: CoroutineScope,
    private val dispatcherProvider: DispatcherProvider = DefaultDispatcherProvider(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxEpisodes: Int = DEFAULT_MAX_EPISODES,
) {
    private data class Entry(
        val items: List<Danmaku>,
        val fetchedAtMs: Long,
    )

    private val capacity = maxEpisodes.coerceAtLeast(1)
    private val cacheLock = Any()
    private val cache = LinkedHashMap<Long, Entry>(capacity + 1, 0.75f, true)
    private val inFlightLock = Any()
    private val inFlight = HashMap<Long, Deferred<AppResult<List<Danmaku>>>>()
    private var generation: Long = 0L

    fun cached(episodeId: Long): List<Danmaku>? = synchronized(cacheLock) {
        purgeExpiredLocked(clockMs())
        val entry = cache[episodeId] ?: return@synchronized null
        entry.items
    }

    suspend fun load(
        episodeId: Long,
        force: Boolean = false,
        loader: suspend () -> AppResult<List<Danmaku>>,
    ): AppResult<List<Danmaku>> {
        if (!force) {
            cached(episodeId)?.let { return AppResult.Success(it) }
        }
        val loadGeneration = synchronized(cacheLock) { generation }
        val deferred = synchronized(inFlightLock) {
            inFlight[episodeId] ?: createInFlight(episodeId, loadGeneration, loader)
        }
        return deferred.await()
    }

    fun invalidate() {
        synchronized(cacheLock) {
            cache.clear()
            generation += 1L
        }
        val pending = synchronized(inFlightLock) {
            val active = inFlight.values.toList()
            inFlight.clear()
            active
        }
        pending.forEach { it.cancel() }
    }

    private fun createInFlight(
        episodeId: Long,
        loadGeneration: Long,
        loader: suspend () -> AppResult<List<Danmaku>>,
    ): Deferred<AppResult<List<Danmaku>>> {
        val created = scope.async(dispatcherProvider.io) {
            val result = try {
                loader()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                AppResult.Failure(throwable.toAppError())
            }
            when (result) {
                is AppResult.Success -> {
                    val segmented = buildSegmentedList(result.value)
                    store(episodeId, segmented, loadGeneration)
                    AppResult.Success(segmented)
                }
                is AppResult.Failure -> result
            }
        }
        inFlight[episodeId] = created
        created.invokeOnCompletion {
            synchronized(inFlightLock) {
                if (inFlight[episodeId] === created) inFlight.remove(episodeId)
            }
        }
        return created
    }

    private fun store(episodeId: Long, items: List<Danmaku>, loadGeneration: Long) {
        synchronized(cacheLock) {
            if (loadGeneration != generation) return
            val now = clockMs()
            purgeExpiredLocked(now)
            cache[episodeId] = Entry(items = items, fetchedAtMs = now)
            while (cache.size > capacity) {
                val iterator = cache.entries.iterator()
                if (!iterator.hasNext()) break
                iterator.next()
                iterator.remove()
            }
        }
    }

    private fun purgeExpiredLocked(nowMs: Long) {
        if (ttlMs <= 0L) return
        val iterator = cache.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value.fetchedAtMs >= ttlMs) iterator.remove()
        }
    }

    private fun isExpired(entry: Entry, nowMs: Long): Boolean =
        ttlMs > 0L && nowMs - entry.fetchedAtMs >= ttlMs

    companion object {
        const val DEFAULT_TTL_MS: Long = 10L * 60L * 1000L
        const val DEFAULT_MAX_EPISODES: Int = 8
    }
}

/** 弹弹play 未提供权重；中性权重使最低权重过滤不会整源屏蔽。 */
internal const val DANDANPLAY_NEUTRAL_WEIGHT: Int = 5

/** 单集映射条目上限，防止超长剧集/异常响应占用过多内存。 */
internal const val DANDANPLAY_MAX_EPISODE_ITEMS: Int = 20_000

/** 单段条目上限，与 B 站协议解码上限一致。 */
internal const val DANDANPLAY_MAX_SEGMENT_ITEMS: Int = DanmakuProtocolConfig.MAX_SEGMENT_ENTRIES

/** 按时间桶索引的弹幕列表：切片 O(1) 取预分桶结果，不再每次全量过滤。 */
private class SegmentedDanmakuList(
    private val items: List<Danmaku>,
    private val buckets: Map<Int, List<Danmaku>>,
) : AbstractList<Danmaku>() {
    override val size: Int
        get() = items.size

    override fun get(index: Int): Danmaku = items[index]

    fun bucket(segmentIndex: Int): List<Danmaku> = buckets[segmentIndex] ?: emptyList()
}

/** 排序、按段分桶并应用单集/单段上限；只在 IO 线程调用一次。 */
private fun buildSegmentedList(items: List<Danmaku>): List<Danmaku> {
    if (items.isEmpty()) return items
    val sorted = items.sortedWith(DANMAKU_ORDER)
    val buckets = LinkedHashMap<Int, MutableList<Danmaku>>()
    var total = 0
    for (index in sorted.indices) {
        if (total >= DANDANPLAY_MAX_EPISODE_ITEMS) break
        val item = sorted[index]
        val segmentIndex = (item.progressMs.toLong() / DanmakuProtocolConfig.SEGMENT_DURATION_MS).toInt()
        val bucket = buckets.getOrPut(segmentIndex) { ArrayList() }
        if (bucket.size >= DANDANPLAY_MAX_SEGMENT_ITEMS) continue
        bucket.add(item)
        total++
    }
    if (total == 0) return emptyList()
    val flat = ArrayList<Danmaku>(total)
    val frozen = HashMap<Int, List<Danmaku>>(buckets.size * 2)
    for ((segmentIndex, bucket) in buckets) {
        flat.addAll(bucket)
        frozen[segmentIndex] = bucket
    }
    return SegmentedDanmakuList(flat, frozen)
}

internal fun mapDandanplayComments(
    episodeId: Long,
    comments: List<DandanplayComment>,
    maxItems: Int = DANDANPLAY_MAX_EPISODE_ITEMS,
): List<Danmaku> {
    val limit = maxItems.coerceAtLeast(0)
    if (limit == 0) return emptyList()
    val usedIds = HashSet<Long>(minOf(comments.size, limit) * 2)
    val result = ArrayList<Danmaku>(minOf(comments.size, limit))
    comments.forEachIndexed { index, comment ->
        if (result.size >= limit) return@forEachIndexed
        val content = comment.text
        if (content.isBlank()) return@forEachIndexed
        val timeSec = comment.timeSec
        if (!timeSec.isFinite() || timeSec < 0.0 || timeSec > Int.MAX_VALUE / 1000.0) {
            return@forEachIndexed
        }
        val progressLong = (timeSec * 1000.0).roundToLong()
        if (progressLong < 0L || progressLong > Int.MAX_VALUE.toLong()) return@forEachIndexed
        val mode = mapDandanplayMode(comment.mode) ?: return@forEachIndexed
        val id = resolveDanmakuId(comment, episodeId, index, usedIds)
        result += Danmaku(
            id = id,
            progressMs = progressLong.toInt(),
            mode = mode,
            content = DanmakuDisplayLimits.truncate(content),
            colorRgb = comment.color and 0xFFFFFF,
            weight = DANDANPLAY_NEUTRAL_WEIGHT,
        )
    }
    return result
}

internal fun sliceDanmakuSegment(
    items: List<Danmaku>,
    segmentIndex: Int,
    durationMs: Long = 0L,
): List<Danmaku> {
    if (items is SegmentedDanmakuList) {
        return clipToDuration(items.bucket(segmentIndex), durationMs)
    }
    val startMs = segmentIndex.toLong() * DanmakuProtocolConfig.SEGMENT_DURATION_MS
    val endMs = startMs + DanmakuProtocolConfig.SEGMENT_DURATION_MS
    return items.filter { item ->
        val progressMs = item.progressMs.toLong()
        progressMs >= startMs &&
            progressMs < endMs &&
            (durationMs <= 0L || progressMs <= durationMs)
    }
}

private fun clipToDuration(items: List<Danmaku>, durationMs: Long): List<Danmaku> {
    if (durationMs <= 0L || items.isEmpty()) return items
    if (items[items.size - 1].progressMs.toLong() <= durationMs) return items
    return items.filter { it.progressMs.toLong() <= durationMs }
}

private val DANMAKU_ORDER: Comparator<Danmaku> =
    compareBy<Danmaku> { it.progressMs }.thenBy { it.id }

private fun mapDandanplayMode(mode: Int): DanmakuMode? = when (mode) {
    in 1..3 -> DanmakuMode.Scroll
    4 -> DanmakuMode.Bottom
    5 -> DanmakuMode.Top
    6 -> DanmakuMode.Reverse
    7 -> DanmakuMode.Advanced
    8 -> DanmakuMode.Code
    9 -> DanmakuMode.Bas
    else -> null
}

private fun resolveDanmakuId(
    comment: DandanplayComment,
    episodeId: Long,
    index: Int,
    usedIds: MutableSet<Long>,
): Long {
    if (comment.cid > 0L && usedIds.add(comment.cid)) return comment.cid
    val text = "$episodeId:$index:${comment.timeSec}:${comment.mode}:${comment.color}:${comment.text}"
    var candidate = stableHash64(text)
    if (candidate == 0L) candidate = 1L
    while (!usedIds.add(candidate)) {
        candidate = if (candidate == Long.MAX_VALUE) 1L else candidate + 1L
    }
    return candidate
}

private fun stableHash64(text: String): Long {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    var value = 0L
    for (index in 0 until 8) {
        value = (value shl 8) or (digest[index].toLong() and 0xFFL)
    }
    return value and Long.MAX_VALUE
}
