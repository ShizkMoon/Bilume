package app.bilume.core.model

/** 番剧条目的数据来源。新增来源时追加枚举项，不改动既有项。 */
enum class AnimeSource {
    BANGUMI,
    BILIBILI,
    EMBY,
}

/** 统一详情页可选择的播放来源；固定顺序为 Kazumi、B 站、Emby。 */
enum class AnimePlaySource {
    KAZUMI,
    BILIBILI,
    EMBY,
}

/**
 * 番剧条目摘要，用于番剧搜索、日历与详情页头部。
 *
 * [source] 及之后的字段均带默认值，既有 Bangumi 构造与持久化保持兼容。
 */
data class AnimeSubject(
    val id: Long,
    val name: String,
    val nameCn: String,
    val summary: String = "",
    val coverUrl: String = "",
    val rating: Double? = null,
    val rank: Int? = null,
    val tags: List<String> = emptyList(),
    val totalEpisodes: Int? = null,
    val airDate: String = "",
    val airWeekday: Int? = null,
    val source: AnimeSource = AnimeSource.BANGUMI,
    val subtitle: String = "",
    val indexShow: String = "",
    val badge: String = "",
    val areas: List<String> = emptyList(),
    /** 外源条目的服务端 ID（如 Emby itemId）；旧来源为空。 */
    val externalId: String = "",
)

/**
 * 剧集条目；[sort] 保留接口中的排序值（可为小数）。
 *
 * B 站来源的剧集通过 [bvid] 与 [cid] 交给现有视频播放器；
 * 缺失或非正时调用方应视为不可播放。
 */
data class AnimeEpisode(
    val id: Long,
    val subjectId: Long,
    val sort: Double,
    val title: String,
    val titleCn: String = "",
    val airDate: String = "",
    val duration: String = "",
    val description: String = "",
    val bvid: String = "",
    val cid: Long = 0L,
    val badge: String = "",
    val pubTimeSec: Long = 0L,
    /** 外源剧集的服务端 ID（如 Emby episode itemId）；旧来源为空。 */
    val externalId: String = "",
    /** 外源剧集的容器或扩展名（如 Emby 的 m3u8），用于判断播放类型。 */
    val container: String = "",
) {
    val playable: Boolean
        get() = (bvid.isNotBlank() && cid > 0L) || externalId.isNotBlank()
}

/**
 * 条目详情与剧集列表。
 */
data class AnimeSubjectDetail(
    val subject: AnimeSubject,
    val episodes: List<AnimeEpisode>,
)

/**
 * 番剧列表的一页结果；[page] 从 1 开始，[hasNext] 表示是否还有下一页。
 */
data class AnimeSubjectPage(
    val items: List<AnimeSubject>,
    val page: Int = 1,
    val hasNext: Boolean = false,
)

/**
 * 放送日历的一天；[weekday] 取值 1..7。
 */
data class AnimeCalendarDay(
    val weekday: Int,
    val label: String,
    val subjects: List<AnimeSubject>,
)

/**
 * Kazumi 规则搜索得到的一条结果。
 */
data class RuleSearchItem(
    val title: String,
    val url: String,
)

/**
 * Kazumi 规则解析得到的一集剧集。
 */
data class RuleChapter(
    val title: String,
    val url: String,
)

/**
 * 一条播放线路及其剧集。
 */
data class RuleChapterRoad(
    val name: String,
    val chapters: List<RuleChapter>,
)

/**
 * 跨来源合并后的番剧卡片。
 *
 * [key] 带来源前缀（`bgm:`、`bili:`、`emby:`）以保证列表 key 稳定且不冲突；
 * 各来源 ID 缺失时为 null，不代表空字符串。
 */
data class UnifiedAnimeCard(
    val key: String,
    val subject: AnimeSubject,
    val bgmId: Long? = null,
    val biliSeasonId: Long? = null,
    val embySeriesId: String? = null,
    val sources: List<AnimeSource> = emptyList(),
    val year: Int? = null,
)

/** 统一详情页的来源选项及其不可用原因。 */
data class PlaySourceOption(
    val source: AnimePlaySource,
    val label: String,
    val available: Boolean,
    val reason: String? = null,
)
