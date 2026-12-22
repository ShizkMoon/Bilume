package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * 合并后的时间轴标记缓存。
 *
 * [kind] 与 [source] 存 core:player 枚举名（如 `Chapter`、`SponsorBlock`），
 * 数据库模块不直接依赖 core:player。
 */
@Entity(
    tableName = "timeline_marks",
    primaryKeys = ["bvid", "startMs", "endMs", "kind", "source"],
    indices = [Index(value = ["fetchedAtSec"])],
)
data class TimelineMarkEntity(
    val bvid: String,
    val startMs: Long,
    val endMs: Long,
    val kind: String,
    val label: String = "",
    val source: String,
    val fetchedAtSec: Long,
)
