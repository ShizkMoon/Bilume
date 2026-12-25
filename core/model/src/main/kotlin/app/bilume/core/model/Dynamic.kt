package app.bilume.core.model

/**
 * 动态互动计数与状态（乐观更新在数据层完成，失败回滚）。
 */
data class DynamicStats(
    val likeCount: Int = 0,
    val liked: Boolean = false,
    val forwardCount: Int = 0,
    val forwarded: Boolean = false,
    val commentCount: Int = 0,
)

/**
 * 关注动态流条目，按类型分派渲染；未知类型保留占位。
 */
/** 评论目标：评论接口的 `oid` 与 `type`。 */
data class CommentTarget(
    val oid: Long,
    val type: Int,
)

sealed interface DynamicItem {
    val id: String
    val author: UserSummary
    val publishedAtSec: Long
    val stats: DynamicStats
    /** 评论目标；来自动态 `basic.comment_id_str/comment_type`，缺失时由类型回退推导。 */
    val commentTarget: CommentTarget? get() = null

    data class Video(
        override val id: String = "",
        override val author: UserSummary = UserSummary(),
        override val publishedAtSec: Long = 0,
        override val stats: DynamicStats = DynamicStats(),
        val content: String = "",
        val video: VideoSummary = VideoSummary(),
        override val commentTarget: CommentTarget? = null,
    ) : DynamicItem

    data class ImageText(
        override val id: String = "",
        override val author: UserSummary = UserSummary(),
        override val publishedAtSec: Long = 0,
        override val stats: DynamicStats = DynamicStats(),
        val content: String = "",
        val images: List<String> = emptyList(),
        val title: String? = null,
        override val commentTarget: CommentTarget? = null,
    ) : DynamicItem

    data class Text(
        override val id: String = "",
        override val author: UserSummary = UserSummary(),
        override val publishedAtSec: Long = 0,
        override val stats: DynamicStats = DynamicStats(),
        val content: String = "",
        override val commentTarget: CommentTarget? = null,
    ) : DynamicItem

    data class Forward(
        override val id: String = "",
        override val author: UserSummary = UserSummary(),
        override val publishedAtSec: Long = 0,
        override val stats: DynamicStats = DynamicStats(),
        val content: String = "",
        val original: DynamicItem? = null,
        val originalUnavailable: Boolean = false,
        override val commentTarget: CommentTarget? = null,
    ) : DynamicItem

    data class Article(
        override val id: String = "",
        override val author: UserSummary = UserSummary(),
        override val publishedAtSec: Long = 0,
        override val stats: DynamicStats = DynamicStats(),
        val title: String = "",
        val summary: String = "",
        val coverUrl: String? = null,
        val url: String? = null,
        override val commentTarget: CommentTarget? = null,
    ) : DynamicItem

    /**
     * 未识别类型占位；[rawType] 仅供诊断，不在 UI 直接展示未净化内容。
     */
    data class Unknown(
        override val id: String = "",
        override val author: UserSummary = UserSummary(),
        override val publishedAtSec: Long = 0,
        override val stats: DynamicStats = DynamicStats(),
        val rawType: String = "",
        override val commentTarget: CommentTarget? = null,
    ) : DynamicItem
}
