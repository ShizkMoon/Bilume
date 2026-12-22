package app.bilume.core.model

/**
 * 视频互动统计，计数由展示层通过 core:common 的 formatCount 格式化。
 */
data class VideoStat(
    val viewCount: Long = 0,
    val danmakuCount: Long = 0,
    val likeCount: Long = 0,
    val coinCount: Long = 0,
    val favoriteCount: Long = 0,
    val shareCount: Long = 0,
    val replyCount: Long = 0,
)

/**
 * 视频摘要，覆盖推荐流、热门、相关推荐、搜索、用户空间等列表卡片。
 */
data class VideoSummary(
    val bvid: String = "",
    val aid: Long = 0,
    val cid: Long = 0,
    val title: String = "",
    val coverUrl: String = "",
    val durationSec: Long = 0,
    val up: UserSummary = UserSummary(),
    val stat: VideoStat = VideoStat(),
    val publishedAtSec: Long = 0,
    val description: String = "",
    val progressMs: Long = 0,
)

/**
 * 首页/动态等卡片使用的视频模型别名，与设计文档中的 `VideoCard` 对应。
 */
typealias VideoCard = VideoSummary

/**
 * 视频分P。
 */
data class VideoPage(
    val cid: Long = 0,
    val page: Int = 1,
    val title: String = "",
    val durationSec: Long = 0,
)

/**
 * 视频详情，包含分P与相关推荐。
 */
data class VideoDetail(
    val bvid: String = "",
    val aid: Long = 0,
    val cid: Long = 0,
    val title: String = "",
    val coverUrl: String = "",
    val description: String = "",
    val durationSec: Long = 0,
    val publishedAtSec: Long = 0,
    val up: UserSummary = UserSummary(),
    val stat: VideoStat = VideoStat(),
    val pages: List<VideoPage> = emptyList(),
    val related: List<VideoSummary> = emptyList(),
    val categoryName: String = "",
)
