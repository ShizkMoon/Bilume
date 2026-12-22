package app.bilume.core.model

/**
 * 观看历史条目，字段与 Room `history` 表对齐。
 */
data class HistoryItem(
    val bvid: String = "",
    val cid: Long = 0L,
    val title: String = "",
    val coverUrl: String = "",
    val upName: String = "",
    val progressMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtSec: Long = 0L,
) {
    /**
     * 观看进度比例，限制在 0..1；时长未知时为 0。
     */
    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (progressMs.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
}

/**
 * 收藏夹摘要。
 */
data class FavoriteFolder(
    val mediaId: String = "",
    val title: String = "",
    val count: Int = 0,
    val updatedAtSec: Long = 0L,
)

/**
 * 收藏夹内条目，字段与 Room `fav_items` 表对齐。
 */
data class FavoriteItem(
    val mediaId: String = "",
    val bvid: String = "",
    val title: String = "",
    val coverUrl: String = "",
    val upName: String = "",
    val addedAtSec: Long = 0L,
)

/**
 * 稍后再看条目。
 */
data class WatchLaterItem(
    val bvid: String = "",
    val title: String = "",
    val coverUrl: String = "",
    val upName: String = "",
    val progressMs: Long = 0L,
    val durationMs: Long = 0L,
    val addedAtSec: Long = 0L,
)
