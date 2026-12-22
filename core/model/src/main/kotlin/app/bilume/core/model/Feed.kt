package app.bilume.core.model

/**
 * 推荐/热门流条目。
 *
 * 非视频卡片或未知类型保留为 [Unknown]，由数据层过滤或由 UI 渲染占位。
 */
sealed interface FeedItem {
    val id: String

    data class Video(
        val video: VideoSummary,
        val reason: String? = null,
    ) : FeedItem {
        override val id: String get() = video.bvid
    }

    data class Unknown(
        val type: String = "",
        val rawId: String = "",
    ) : FeedItem {
        override val id: String get() = "unknown:$type:$rawId"
    }
}

/**
 * 推荐/热门流的一页结果。
 */
data class FeedPage(
    val items: List<FeedItem> = emptyList(),
    val nextKey: String? = null,
    val end: Boolean = false,
)
