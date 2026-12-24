package app.bilume.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 已导入的 Kazumi 规则。
 *
 * [rawJson] 保存规则原文，供规则引擎执行搜索与剧集解析；[enabled] 控制是否参与聚合搜索。
 */
@Entity(tableName = "anime_rules")
data class AnimeRuleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val version: String = "",
    val author: String = "",
    val baseUrl: String = "",
    val enabled: Boolean = true,
    val rawJson: String = "",
    val updatedAtSec: Long = 0L,
)
