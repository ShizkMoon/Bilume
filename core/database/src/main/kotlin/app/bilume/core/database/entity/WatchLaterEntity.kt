package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 稍后再看条目，字段与 core:model 的 `WatchLaterItem` 对齐。
 */
@Entity(
    tableName = "watch_later",
    indices = [Index(value = ["addedAtSec"])],
)
data class WatchLaterEntity(
    @PrimaryKey val bvid: String,
    val title: String = "",
    val coverUrl: String = "",
    val upName: String = "",
    val progressMs: Long = 0L,
    val durationMs: Long = 0L,
    val addedAtSec: Long,
)
