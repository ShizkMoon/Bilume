package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * 本地播放进度，按 (bvid, cid) 记录，支持分P与番剧剧集续播。
 */
@Entity(
    tableName = "playback_progress",
    primaryKeys = ["bvid", "cid"],
    indices = [Index(value = ["updatedAtSec"])],
)
data class PlaybackProgressEntity(
    val bvid: String,
    val cid: Long,
    val page: Int = 1,
    val epId: Long = 0L,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtSec: Long,
)
