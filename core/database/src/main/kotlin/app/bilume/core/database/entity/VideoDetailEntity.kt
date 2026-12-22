package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 视频详情缓存。
 *
 * [payload] 由数据层序列化与反序列化，数据库只负责按 bvid 存取与按时间清理。
 */
@Entity(
    tableName = "video_details",
    indices = [Index(value = ["updatedAtSec"])],
)
data class VideoDetailEntity(
    @PrimaryKey val bvid: String,
    val payload: String,
    val updatedAtSec: Long,
)
