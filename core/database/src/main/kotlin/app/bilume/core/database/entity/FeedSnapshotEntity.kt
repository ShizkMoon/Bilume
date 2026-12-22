package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 首页推荐/热门第一页快照。
 *
 * [payload] 由数据层序列化与反序列化，数据库只负责按 tab 存取与按时间清理。
 */
@Entity(
    tableName = "feed_snapshots",
    indices = [Index(value = ["savedAtSec"])],
)
data class FeedSnapshotEntity(
    @PrimaryKey val tab: String,
    val payload: String,
    val nextKey: String? = null,
    val end: Boolean = false,
    val savedAtSec: Long,
)
