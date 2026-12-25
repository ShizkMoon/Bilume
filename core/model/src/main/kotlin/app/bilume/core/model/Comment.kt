package app.bilume.core.model

/**
 * 评论类型；无法识别的内容类型归入 [Unknown]，UI 以紧凑占位渲染。
 */
enum class CommentKind {
    Text,
    Unknown,
}

/**
 * 主评论（楼）。
 *
 * [replies] 为子回复预览（界面最多展示 3 条），[replyCount] 为子回复总数。
 * [isPinned] 为 true 时由数据层固定在列表首位；[kind] 为 [CommentKind.Unknown] 时
 * [content] 仅保存安全占位文本。
 */
data class Comment(
    val rpid: Long = 0,
    val oid: Long = 0,
    val rootId: Long = 0,
    val parentId: Long = 0,
    val author: UserSummary = UserSummary(),
    val content: String = "",
    val likeCount: Int = 0,
    val liked: Boolean = false,
    val replyCount: Int = 0,
    val replies: List<Reply> = emptyList(),
    val isPinned: Boolean = false,
    val createdAtSec: Long = 0,
    val kind: CommentKind = CommentKind.Text,
    val rawType: String? = null,
    val disliked: Boolean = false,
    val images: List<String> = emptyList(),
    val emotes: Map<String, String> = emptyMap(),
)

/**
 * 子回复。
 */
data class Reply(
    val rpid: Long = 0,
    val rootId: Long = 0,
    val parentId: Long = 0,
    val author: UserSummary = UserSummary(),
    val content: String = "",
    val likeCount: Int = 0,
    val liked: Boolean = false,
    val createdAtSec: Long = 0,
    val replyToName: String? = null,
    val disliked: Boolean = false,
    val images: List<String> = emptyList(),
    val emotes: Map<String, String> = emptyMap(),
)
