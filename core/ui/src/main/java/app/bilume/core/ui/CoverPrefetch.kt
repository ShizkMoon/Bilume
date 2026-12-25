package app.bilume.core.ui

import android.content.Context
import androidx.compose.runtime.Immutable
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade

/**
 * 一张待预取的封面：所属列表项下标、去重键、已带尺寸后缀的地址和解码尺寸。
 *
 * 解码尺寸与 [VideoCover]/动态封面实际请求使用同一尺寸桶，保证 Coil 内存缓存键一致。
 */
@Immutable
data class CoverPrefetchEntry(
    val itemIndex: Int,
    val key: String,
    val url: String,
    val widthPx: Int,
    val heightPx: Int,
)

/**
 * 生成封面预取条目；原图地址非法或为空时返回 null。
 *
 * 尺寸桶与 [BiliImageUrl.cover] 一致，解码尺寸取桶宽和 16:10 桶高，避免解码原图。
 */
fun coverPrefetchEntry(itemIndex: Int, rawUrl: String?, targetWidthPx: Int): CoverPrefetchEntry? {
    val bucketWidth = BiliImageUrl.coverBucket(targetWidthPx)
    val sizedUrl = BiliImageUrl.cover(rawUrl, targetWidthPx) ?: return null
    val bucketHeight = BiliImageUrl.coverHeight(bucketWidth)
    return CoverPrefetchEntry(
        itemIndex = itemIndex,
        key = "${bucketWidth}x${bucketHeight}:$sizedUrl",
        url = sizedUrl,
        widthPx = bucketWidth,
        heightPx = bucketHeight,
    )
}

/**
 * 计算滚动接近末尾时应预取的一批封面（最多 [batchSize] 张）。
 *
 * 触发条件与分页器的预取阈值一致：最后一个可见项 index ≥
 * itemCount - [prefetchDistance] - 1（即末尾剩余 [prefetchDistance] 项以内），或列表刚追加
 * 新一页且上一个列表末尾仍在预取阈值内。触发后只从可见范围之后选择尚未请求的封面（最多
 * [batchSize] 张）；新追加的下一页从 [previousItemCount] 开始选择，因此不会整页预取或
 * 重复请求。不修改或调用分页器，分页触发仍由调用方的 `onVisibleIndexChanged` 负责。
 *
 * @param entries 按列表顺序排列的封面条目，可含同一项的多张封面。
 * @param itemCount 当前列表项数量（不是封面条目数）。
 * @param lastVisibleIndex 最后一个可见项的 index；负值表示尚无可见项。
 * @param previousItemCount 上一次观察到的列表项数量；负值表示首次观察。
 * @param requestedKeys 已被预取或排队的封面键。
 */
fun planCoverPrefetch(
    entries: List<CoverPrefetchEntry>,
    itemCount: Int,
    lastVisibleIndex: Int,
    previousItemCount: Int,
    requestedKeys: Set<String>,
    prefetchDistance: Int = DEFAULT_COVER_PREFETCH_DISTANCE,
    batchSize: Int = DEFAULT_COVER_PREFETCH_BATCH,
): List<CoverPrefetchEntry> {
    if (itemCount <= 0 || entries.isEmpty() || lastVisibleIndex < 0 || batchSize <= 0) return emptyList()
    val distance = prefetchDistance.coerceAtLeast(0)
    val triggerIndex = itemCount - distance - 1
    val nearEnd = lastVisibleIndex >= triggerIndex
    val appended = previousItemCount in 1..itemCount && itemCount > previousItemCount
    val appendedNearEnd = appended && lastVisibleIndex >= previousItemCount - distance - 1
    if (!nearEnd && !appendedNearEnd) return emptyList()
    val firstCandidateIndex = if (appendedNearEnd) previousItemCount else lastVisibleIndex + 1
    val selected = ArrayList<CoverPrefetchEntry>(batchSize)
    for (entry in entries) {
        if (selected.size >= batchSize) break
        if (entry.itemIndex < firstCandidateIndex) continue
        if (entry.key in requestedKeys) continue
        selected += entry
    }
    return selected
}

/** 使用全局 Coil ImageLoader 异步入队预取请求；不取消已在进行的解码。 */
fun enqueueCoverPrefetch(context: Context, entries: List<CoverPrefetchEntry>) {
    if (entries.isEmpty()) return
    val imageLoader = SingletonImageLoader.get(context)
    entries.forEach { entry ->
        val request = ImageRequest.Builder(context)
            .data(entry.url)
            .size(entry.widthPx, entry.heightPx)
            .crossfade(false)
            .allowHardware(true)
            .build()
        imageLoader.enqueue(request)
    }
}

/** 首页/动态列表预取阈值：距末尾 8 项内触发。 */
const val DEFAULT_COVER_PREFETCH_DISTANCE: Int = 8

/** 每次触发最多预取的封面数量。 */
const val DEFAULT_COVER_PREFETCH_BATCH: Int = 8
