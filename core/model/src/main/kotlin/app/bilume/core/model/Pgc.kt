package app.bilume.core.model

/**
 * 番剧播放权限（字段与设计文档 §5.10 对齐，缺失时使用保守默认值）。
 */
data class PgcRights(
    val allowDemand: Boolean = false,
    val allowDm: Boolean = false,
    val allowDownload: Boolean = false,
    val areaLimit: Int = 0,
    val isPreview: Boolean = false,
)

/**
 * 番剧剧集；[status] 保留接口数值，缺失时为 0。
 */
data class PgcEpisode(
    val epId: Long = 0,
    val cid: Long = 0,
    val aid: Long = 0,
    val bvid: String? = null,
    val title: String = "",
    val longTitle: String = "",
    val pubTime: Long = 0,
    val status: Int = 0,
    val badge: String? = null,
    val badgeType: Int? = null,
    val badgeInfo: String? = null,
)

/**
 * 剧集分组（正片/PV/OP&ED 等）；[type] 为接口分组类型数值。
 */
data class PgcSection(
    val type: Int = 0,
    val title: String = "",
    val episodes: List<PgcEpisode> = emptyList(),
)

/**
 * 番剧详情。
 */
data class PgcSeason(
    val seasonId: Long = 0,
    val title: String = "",
    val cover: String = "",
    val rating: Double? = null,
    val summary: String = "",
    val total: Int = 0,
    val isFinish: Boolean = false,
    val episodes: List<PgcEpisode> = emptyList(),
    val rights: PgcRights = PgcRights(),
    val sections: List<PgcSection> = emptyList(),
)
