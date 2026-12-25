package app.bilume.core.network

import app.bilume.core.model.Comment
import app.bilume.core.model.DynamicItem
import app.bilume.core.model.FavoriteFolder
import app.bilume.core.model.FavoriteItem
import app.bilume.core.model.HistoryItem
import app.bilume.core.model.Reply

enum class CommentSort(val mode: String) {
    Hot("3"),
    Time("2"),
}

/**
 * 主评论一页：置顶评论（isPinned=true）排在普通评论之前，游标取 `cursor.next`。
 */
data class CommentPage(
    val comments: List<Comment> = emptyList(),
    val nextCursor: String? = null,
    val end: Boolean = false,
)

/**
 * 子回复一页；`nextCursor` 为下一页页码字符串。
 */
data class ReplyPage(
    val replies: List<Reply> = emptyList(),
    val nextCursor: String? = null,
    val end: Boolean = false,
    val total: Int = 0,
)

data class DynamicPage(
    val items: List<DynamicItem> = emptyList(),
    val offset: String? = null,
    val hasMore: Boolean = false,
)

data class FavoriteItemsPage(
    val items: List<FavoriteItem> = emptyList(),
    val hasMore: Boolean = false,
)

data class FavoriteFoldersPage(
    val folders: List<FavoriteFolder> = emptyList(),
)

data class HistoryPage(
    val items: List<HistoryItem> = emptyList(),
    val nextCursor: String? = null,
    val end: Boolean = false,
)
