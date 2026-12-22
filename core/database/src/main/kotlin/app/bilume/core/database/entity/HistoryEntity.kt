package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 观看历史条目，字段与 core:model 的 `HistoryItem` 对齐。
 *
 * 同时记录视频、分P与番剧剧集标识；同一 bvid 只保留最近一次观看记录。
 */
@Entity(
    tableName = "history",
    indices = [Index(value = ["updatedAtSec"])],
)
data class HistoryEntity(
    @PrimaryKey val bvid: String,
    val cid: Long = 0L,
    val page: Int = 1,
    val epId: Long = 0L,
    val title: String = "",
    val coverUrl: String = "",
    val upName: String = "",
    val progressMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtSec: Long,
)
